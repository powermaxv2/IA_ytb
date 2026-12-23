package com.powermaxv2.ytdownloader.core.vault

import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.nio.ByteBuffer
import java.nio.file.Files

class CapsuleStoreTest {
    private lateinit var root: File
    private lateinit var vault: VaultStore
    private lateinit var store: CapsuleStore

    @Before fun setUp() {
        root = Files.createTempDirectory("capsule-test").toFile()
        vault = VaultStore(File(root, "vault"))
        store = CapsuleStore(vault)
    }

    @After fun tearDown() {
        root.deleteRecursively()
    }

    private fun bytes(n: Int, seed: Int = 7) = ByteArray(n) { ((it * 31 + seed) % 251).toByte() }
    private fun seal(key: VaultKey, name: String, data: ByteArray, thumb: ByteArray? = null) =
        store.seal(key, name, "image/jpeg", ByteArrayInputStream(data), thumb, now = 5)

    @Test fun closedReopenedAndRead() {
        val key = vault.create("482916", 1_000)
        val photo = bytes(150_000)
        val item = seal(key, "mer.jpg", photo, bytes(300, 2))
        val capsule = Capsule(VaultStore.newId(), "Notre été 🌞", "À dans un an".repeat(100), 900, 100, listOf(item), remind = true)
        store.add(key, capsule)
        key.wipe()

        val again = VaultStore(vault.dir).unlock("482916")
        val back = CapsuleStore(VaultStore(vault.dir))
        assertEquals(listOf(capsule), back.list(again))
        assertArrayEquals(photo, back.readAll(again, item, 1_000_000))
        assertArrayEquals(photo, back.open(again, item).use { it.readBytes() })
        assertArrayEquals(bytes(300, 2), back.thumb(again, item))
        back.markOpened(again, capsule.id)
        assertTrue(back.list(again).single().opened)

        val disk = vault.dir.walkTopDown().filter { it.isFile }.joinToString { it.readBytes().toString(Charsets.UTF_8) }
        listOf("Notre été", "À dans un an", "mer.jpg", "image/jpeg").forEach { assertFalse(it, it in disk) }
    }

    @Test fun deletingTakesTheFilesAwayAndOrphansAreSwept() {
        val key = vault.create("482916", 1_000)
        val kept = Capsule(VaultStore.newId(), "a", "", 9, 1, listOf(seal(key, "a.jpg", bytes(10))))
        val gone = Capsule(VaultStore.newId(), "b", "", 9, 1, listOf(seal(key, "b.jpg", bytes(10), bytes(5))))
        store.add(key, kept)
        store.add(key, gone)
        seal(key, "never-closed.jpg", bytes(10))
        val folder = File(vault.dir, "capsules")
        assertEquals(4, folder.listFiles()!!.size)
        store.remove(key, gone.id)
        assertEquals(listOf(kept), store.list(key))
        assertEquals(1, store.cleanOrphans(key))
        assertEquals(listOf("${kept.files[0].id}.bin"), folder.list()!!.toList())
        // The vault's own sweep leaves the capsules alone.
        vault.cleanOrphans(key)
        assertEquals(1, folder.listFiles()!!.size)
    }

    @Test fun aVaultThatLockedHalfWayWritesNothing() {
        val key = vault.create("482916", 1_000)
        val first = Capsule(VaultStore.newId(), "a", "mot", 9, 1)
        // Even the very first capsule, when there is no list yet to check the key against.
        val wiped = VaultKey(ByteArray(32))
        expectFailure { store.add(wiped, first) }
        assertFalse(File(vault.dir, "capsules.bin").exists())
        store.add(key, first)
        expectFailure { store.add(wiped, first.copy(title = "b")) }
        assertEquals(listOf(first), store.list(key))
    }

    @Test fun aDamagedListIsNeverOverwrittenNorSwept() {
        val key = vault.create("482916", 1_000)
        store.add(key, Capsule(VaultStore.newId(), "a", "", 9, 1, listOf(seal(key, "a.jpg", bytes(10)))))
        val file = File(vault.dir, "capsules.bin")
        file.writeBytes(file.readBytes().also { it[20] = (it[20].toInt() xor 1).toByte() })
        val before = file.readBytes()
        expectFailure { store.list(key) }
        expectFailure { store.cleanOrphans(key) }
        expectFailure { store.add(key, Capsule(VaultStore.newId(), "b", "", 9, 1)) }
        assertArrayEquals(before, file.readBytes())
        assertEquals(1, File(vault.dir, "capsules").listFiles()!!.size)
        assertTrue(vault.items(key).isEmpty())
    }

    /** A vault written by Gulp before the capsules, byte by byte as its code did it. */
    @Test fun aVaultFromBeforeTheCapsulesOpensAsIs() {
        val dir = vault.dir
        File(dir, "items").mkdirs()
        val master = VaultCrypto.randomBytes(32)
        val salt = VaultCrypto.randomBytes(16)
        val header = ByteBuffer.allocate(24).put("GVK1".toByteArray()).putInt(1_000).put(salt).array()
        File(dir, "vault.key").writeBytes(header + VaultCrypto.seal(VaultCrypto.deriveKey("482916", salt, 1_000), master, header))
        val id = "0123456789abcdef0123456789abcdef"
        File(dir, "items/$id.bin").outputStream().use { VaultCrypto.encryptStream(master, id, ByteArrayInputStream(bytes(99)), it) }
        File(dir, "items/$id.jpg").writeBytes(VaultCrypto.seal(master, bytes(9), "thumb:$id".toByteArray()))
        val index = ByteArrayOutputStream()
        DataOutputStream(index).run {
            writeInt(1); writeInt(1)
            writeUTF(id); writeUTF("vieux.jpg"); writeUTF("image/jpeg"); writeLong(99); writeLong(42); writeBoolean(true)
        }
        File(dir, "index.bin").writeBytes(VaultCrypto.seal(master, index.toByteArray(), "gulp-vault-index".toByteArray()))

        val key = vault.unlock("482916")
        val item = VaultItem(id, "vieux.jpg", "image/jpeg", 99, 42, true)
        assertEquals(listOf(item), vault.items(key))
        assertArrayEquals(bytes(99), vault.readAll(key, item, 1_000))
        assertArrayEquals(bytes(9), vault.thumb(key, item))
        assertTrue(store.list(key).isEmpty())
        assertEquals(0, store.cleanOrphans(key))

        // And back: with a capsule and a new file in, the old layout of index.bin still holds (an older Gulp reads it).
        store.add(key, Capsule(VaultStore.newId(), "a", "", 9, 1))
        vault.add(key, "neuf.txt", "text/plain", ByteArrayInputStream(bytes(3)), now = 43)
        val input = DataInputStream(ByteArrayInputStream(VaultCrypto.open(master, File(dir, "index.bin").readBytes(), "gulp-vault-index".toByteArray())))
        assertEquals(1, input.readInt())
        assertEquals(2, input.readInt())
        assertEquals(listOf(id, "vieux.jpg", "image/jpeg"), List(3) { input.readUTF() })
        assertEquals(99L to 42L, input.readLong() to input.readLong())
        assertTrue(input.readBoolean())
        input.readUTF()
        assertEquals("neuf.txt", input.readUTF())
    }

    private fun expectFailure(block: () -> Unit) {
        try {
            block()
        } catch (_: Exception) {
            return
        }
        fail("should have failed")
    }
}
