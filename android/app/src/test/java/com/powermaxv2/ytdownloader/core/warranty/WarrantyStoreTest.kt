package com.powermaxv2.ytdownloader.core.warranty

import android.Manifest
import android.app.AlarmManager
import android.app.Application
import android.app.NotificationManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.util.zip.ZipFile

/** The cards on disk, the alarm and the notification, and the controller that ties them. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], application = Application::class)
class WarrantyStoreTest {
    @get:Rule
    val folder = TemporaryFolder()

    private val app: Application = ApplicationProvider.getApplicationContext()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val paris = ZoneId.of("Europe/Paris")
    private val id = "0a1b2c3d-0000-4000-8000-000000000001"
    private val card = Warranty(
        id = id, name = "Lave-linge « A+ »", store = "Darty", purchase = LocalDate.parse("2024-12-31"), priceCents = 49_990,
        note = "é\n\"x\"", photos = listOf("0a1b2c3d-1.jpg"), reminders = ReminderChoice.WEEK, archived = true,
    )

    @After fun stop() = scope.cancel()

    // MARK: - File

    @Test fun jsonRoundTrip() {
        val items = listOf(card, card.copy(id = "0a1b2c3d-2", priceCents = null, photos = emptyList(), archived = false))
        assertEquals(Decoded(items, false), WarrantyJson.decode(WarrantyJson.encode(items)))
        val draft = WarrantyDraft(id, "n", "s", card.purchase, null, "18", "4,5", "note", card.photos, ReminderChoice.NONE)
        assertEquals(draft, WarrantyJson.decodeDraft(WarrantyJson.encodeDraft(draft)))
        assertNull(WarrantyJson.decodeDraft("{"))
    }

    @Test fun oneBadCardDoesNotHideTheOthers() {
        val text = WarrantyJson.encode(listOf(card, card.copy(id = "0a1b2c3d-2"))).replaceFirst("2024-12-31", "2024-13-45")
        val read = WarrantyJson.decode(text)
        assertEquals(listOf("0a1b2c3d-2"), read.items.map { it.id })
        assertTrue(read.damaged)
    }

    @Test fun photoNamesCannotLeaveTheirFolder() {
        val text = WarrantyJson.encode(listOf(card)).replace("0a1b2c3d-1.jpg", "../../databases/x.jpg")
        assertTrue(WarrantyJson.decode(text).items.single().photos.isEmpty())
        assertFalse(WarrantyStore.isId("../x"))
        assertTrue(WarrantyStore.isId(id))
    }

    @Test fun aDamagedFileIsKeptAsideAndThePreviousVersionTakesOver() {
        val store = WarrantyStore(folder.root)
        assertFalse(store.hasData)
        assertEquals(Decoded(emptyList(), false), store.load())
        store.save(listOf(card))
        store.save(listOf(card, card.copy(id = "0a1b2c3d-2")))
        val main = File(folder.root, WarrantyStore.FILE)
        main.writeText(main.readText().dropLast(20))
        val read = store.load()
        assertEquals(listOf(card), read.items)
        assertTrue(read.damaged)
        assertTrue(File(folder.root, "damaged-1.json").length() > 0)
        // Its pictures may only be named in the file set aside.
        store.photosDir.mkdirs()
        val picture = store.photo("0a1b2c3d-9.jpg").apply { writeText("x") }
        store.sweepPhotos(emptySet())
        assertTrue(picture.exists())
        store.save(read.items)
        assertEquals(Decoded(listOf(card), false), store.load())
    }

    @Test fun orphanPicturesGo() {
        val store = WarrantyStore(folder.root)
        store.photosDir.mkdirs()
        val used = store.photo("0a1b2c3d-1.jpg").apply { writeText("x") }
        val orphan = store.photo("0a1b2c3d-2.jpg").apply { writeText("x") }
        store.sweepPhotos(setOf(used.name))
        assertTrue(used.exists())
        assertFalse(orphan.exists())
    }

    // MARK: - Alarm and notification

    private fun at(text: String) = LocalDateTime.parse(text).atZone(paris).toInstant()
    private val alarms get() = shadowOf(app.getSystemService(AlarmManager::class.java))
    private val notifications get() = shadowOf(app.getSystemService(NotificationManager::class.java))

    @Test fun oneAlarmForTheNextReminderThenOneNotification() {
        shadowOf(app).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        val w = card.copy(archived = false)
        WarrantyReminders.sync(app, listOf(w), at("2026-06-01T12:00"), paris)
        assertEquals(at("2026-12-24T10:00").toEpochMilli(), alarms.scheduledAlarms.single().triggerAtTime)
        assertEquals(0, notifications.size())

        WarrantyReminders.sync(app, listOf(w), at("2026-12-24T10:03"), paris)
        assertEquals(1, notifications.size())
        assertTrue(alarms.scheduledAlarms.isEmpty())
        val shown = notifications.allNotifications.single()
        val intent = shadowOf(shown.contentIntent).savedIntent
        assertEquals("com.powermaxv2.ytdownloader.WarrantyEntry", intent.component!!.className)
        assertEquals(id, intent.data!!.schemeSpecificPart)

        notifications.setNotificationsEnabled(true)
        WarrantyReminders.cancel(app, id)
        assertEquals(0, notifications.size())
        WarrantyReminders.sync(app, listOf(w), at("2026-12-25T10:03"), paris)
        assertEquals("never twice", 0, notifications.size())
    }

    @Test fun aRefusedNotificationWaitsForThePermission() {
        shadowOf(app).denyPermissions(Manifest.permission.POST_NOTIFICATIONS)
        val w = card.copy(archived = false)
        assertFalse(WarrantyReminders.allowed(app))
        WarrantyReminders.sync(app, listOf(w), at("2026-12-24T10:03"), paris)
        assertEquals(0, notifications.size())
        shadowOf(app).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        WarrantyReminders.sync(app, listOf(w), at("2026-12-26T09:00"), paris)
        assertEquals(1, notifications.size())
    }

    @Test fun theManifestKeepsItsDoorsClosed() {
        val pm = app.packageManager
        val receiver = pm.getReceiverInfo(android.content.ComponentName(app, WarrantyReceiver::class.java), 0)
        assertFalse(receiver.exported)
        val entry = pm.getActivityInfo(android.content.ComponentName(app, "com.powermaxv2.ytdownloader.WarrantyEntry"), 0)
        assertFalse(entry.exported)
    }

    // MARK: - Controller

    private fun waitFor(what: String, test: () -> Boolean) {
        val end = System.currentTimeMillis() + 10_000
        while (!test()) {
            check(System.currentTimeMillis() < end) { "Timeout: $what" }
            Thread.sleep(10)
        }
    }

    @Test fun fromThePhotoToTheListAndBack() {
        val c = WarrantyController(app, scope)
        waitFor("load") { c.state.value.loaded }
        c.startNew()
        val shot = c.newShotFile()
        val big = Bitmap.createBitmap(3000, 1500, Bitmap.Config.ARGB_8888)
        shot.outputStream().use { big.compress(Bitmap.CompressFormat.JPEG, 90, it) }
        c.adoptShots()
        waitFor("photo") { c.state.value.draft?.photos?.size == 1 && c.state.value.importing == 0 }
        val photo = c.photo(c.state.value.draft!!.photos.single())
        assertEquals(2000, BitmapFactory.decodeFile(photo.path).width)
        waitFor("shot gone") { !shot.exists() }

        // Gulp is killed here: the card being written comes back with its photo.
        waitFor("draft on disk") { WarrantyStore(photo.parentFile!!.parentFile!!).loadDraft()?.photos?.size == 1 }
        val again = WarrantyController(app, scope)
        waitFor("draft") { again.state.value.draft?.photos == listOf(photo.name) }

        again.setDraft { it.copy(name = "Four") }
        again.save()
        waitFor("saved") { again.state.value.items.size == 1 }
        val saved = again.state.value.items.single()
        waitFor("no draft left") { again.state.value.draft == null && WarrantyStore(photo.parentFile!!.parentFile!!).loadDraft() == null }
        assertEquals(WarrantyScreen.Card(saved.id, justSaved = true), again.state.value.screen)

        again.delete(saved.id)
        waitFor("deleted") { again.state.value.undo != null }
        assertTrue(again.state.value.items.isEmpty())
        assertTrue("kept until the undo is over", photo.exists())
        again.undoDelete()
        waitFor("back") { again.state.value.items == listOf(saved) && again.state.value.undo == null }

        // A photo removed in the editor only goes once the card is saved.
        again.edit(saved.id)
        again.removePhoto(photo.name)
        Thread.sleep(200)
        assertTrue(photo.exists())
        again.save()
        waitFor("photo gone") { !photo.exists() }
    }

    @Test fun aSecondDeletionEndsTheFirst() {
        val dir = File(app.filesDir, WarrantyStore.FOLDER)
        val a = card.copy(photos = emptyList(), archived = false)
        val b = a.copy(id = "0a1b2c3d-2", photos = listOf("0a1b2c3d-7.jpg"))
        WarrantyStore(dir).run {
            save(listOf(a, b))
            photosDir.mkdirs()
            photo("0a1b2c3d-7.jpg").writeText("x")
        }
        val c = WarrantyController(app, scope)
        waitFor("load") { c.state.value.items.size == 2 }
        c.delete(b.id)
        waitFor("first") { c.state.value.undo == b }
        c.delete(a.id)
        waitFor("second") { c.state.value.undo == a }
        waitFor("photo gone") { !c.photo("0a1b2c3d-7.jpg").exists() }
        c.open("ffffffff-unknown")
        assertEquals(WarrantyScreen.List, c.state.value.screen)
    }

    // MARK: - Export

    @Test fun pdfPictureAndArchive() {
        val dir = folder.root
        val photo = File(dir, "p.jpg")
        photo.outputStream().use { Bitmap.createBitmap(900, 1200, Bitmap.Config.ARGB_8888).compress(Bitmap.CompressFormat.JPEG, 80, it) }
        val pdf = WarrantyExport.pdf(card, listOf(photo), dir) {}
        val text = pdf.readBytes().toString(Charsets.ISO_8859_1)
        assertTrue(text.startsWith("%PDF-") && text.contains("/Count 2"))
        assertNotNull(BitmapFactory.decodeFile(WarrantyExport.picture(card, photo, dir).path))

        val zip = File(dir, "all.zip")
        val evil = card.copy(id = "0a1b2c3d-3", name = "../../etc/passwd", photos = listOf("x", "gone"))
        WarrantyExport.zip(listOf(card, evil), { if (it == "gone") File(dir, "none") else photo }, zip) {}
        ZipFile(zip).use { z ->
            val names = z.entries().toList().map { it.name }
            assertEquals("garanties.csv", names.first())
            assertEquals("csv and the two pictures that exist", 3, names.size)
            assertTrue(names.drop(1).all { it.startsWith("photos/") && it.count { c -> c == '/' } == 1 })
            assertTrue(z.getInputStream(z.getEntry(names[1])).readBytes().contentEquals(photo.readBytes()))
        }
    }
}
