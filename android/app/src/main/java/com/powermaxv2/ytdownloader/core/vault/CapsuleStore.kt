package com.powermaxv2.ytdownloader.core.vault

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.io.InputStream

/**
 * The capsules on disk, beside the files of the [vault] and sealed with the same master key and the same [VaultCrypto]:
 *   capsules.bin        titles, dates, texts and lists of files, sealed
 *   capsules/<id>.bin   each file, sealed in chunks
 *   capsules/<id>.jpg   its small picture, sealed
 * index.bin and items/ are left alone: a vault made before the capsules opens as is, and an older Gulp still reads this one.
 */
class CapsuleStore(private val vault: VaultStore) {
    private val listFile = File(vault.dir, "capsules.bin")
    private val filesDir = File(vault.dir, "capsules")

    fun list(key: VaultKey): List<Capsule> = read(key.bytes)

    /** Seals one file of a capsule about to close; nothing lists it until [add]. */
    fun seal(
        key: VaultKey,
        name: String,
        mime: String,
        input: InputStream,
        thumb: ByteArray? = null,
        now: Long = System.currentTimeMillis(),
        onProgress: (Long) -> Unit = {},
    ): VaultItem = vault.sealFile(key, filesDir, name, mime, input, thumb, now, onProgress)

    /** Closes [capsule] over the files [seal] made. */
    @Synchronized
    fun add(key: VaultKey, capsule: Capsule) = change(key) { it + capsule }

    @Synchronized
    fun markOpened(key: VaultKey, id: String) = change(key) { list -> list.map { if (it.id == id) it.copy(opened = true) else it } }

    /** Deletes the capsule and what it holds (list first, then the files). */
    @Synchronized
    fun remove(key: VaultKey, id: String) {
        val files = read(key.bytes).firstOrNull { it.id == id }?.files.orEmpty()
        change(key) { list -> list.filterNot { it.id == id } }
        dropFiles(files)
    }

    /** Deletes files sealed for a capsule that never closed. */
    fun dropFiles(files: List<VaultItem>) = files.forEach { item ->
        File(filesDir, "${VaultStore.checkId(item.id)}.bin").delete()
        File(filesDir, "${VaultStore.checkId(item.id)}.jpg").delete()
    }

    fun open(key: VaultKey, item: VaultItem): InputStream = vault.openFile(key, filesDir, item)

    fun readAll(key: VaultKey, item: VaultItem, limit: Long): ByteArray = vault.readFile(key, filesDir, item, limit)

    fun thumb(key: VaultKey, item: VaultItem): ByteArray? = vault.readThumb(key, filesDir, item)

    /** Deletes the files of a capsule whose closing was cut off. Fails, deleting nothing, when the list does not open. */
    @Synchronized
    fun cleanOrphans(key: VaultKey): Int {
        val known = read(key.bytes).flatMap { it.files }.map { it.id }.toSet()
        return filesDir.listFiles().orEmpty().count { it.nameWithoutExtension !in known && it.delete() }
    }

    private fun change(key: VaultKey, block: (List<Capsule>) -> List<Capsule>) {
        // A copy: the vault may lock (and wipe the key) half way, and nothing may be written with a wiped key.
        val bytes = key.bytes.copyOf()
        try {
            vault.checkKey(bytes)
            write(bytes, block(read(bytes)))
        } finally {
            bytes.fill(0)
        }
    }

    private fun read(key: ByteArray): List<Capsule> {
        if (!listFile.isFile) return emptyList()
        val input = DataInputStream(ByteArrayInputStream(VaultCrypto.open(key, listFile.readBytes(), AAD)))
        if (input.readInt() != VERSION) throw VaultCorruptException("unknown capsules version")
        return List(input.readInt()) {
            Capsule(
                id = VaultStore.checkId(input.readUTF()),
                title = input.readUTF(),
                note = input.readUTF(),
                openAt = input.readLong(),
                createdAt = input.readLong(),
                opened = input.readBoolean(),
                remind = input.readBoolean(),
                files = List(input.readInt()) { VaultStore.readItem(input) },
            )
        }
    }

    private fun write(key: ByteArray, capsules: List<Capsule>) {
        val bytes = ByteArrayOutputStream()
        DataOutputStream(bytes).use { out ->
            out.writeInt(VERSION)
            out.writeInt(capsules.size)
            capsules.forEach { c ->
                out.writeUTF(c.id)
                out.writeUTF(c.title)
                out.writeUTF(c.note)
                out.writeLong(c.openAt)
                out.writeLong(c.createdAt)
                out.writeBoolean(c.opened)
                out.writeBoolean(c.remind)
                out.writeInt(c.files.size)
                c.files.forEach { VaultStore.writeItem(out, it) }
            }
        }
        vault.atomicWrite(listFile, VaultCrypto.seal(key, bytes.toByteArray(), AAD))
    }

    private companion object {
        val AAD = "gulp-vault-capsules".toByteArray(Charsets.US_ASCII)
        const val VERSION = 1
    }
}
