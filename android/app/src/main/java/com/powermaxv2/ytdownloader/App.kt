package com.powermaxv2.ytdownloader

import android.app.Application
import android.content.Context
import com.powermaxv2.ytdownloader.core.AppUpdater
import com.powermaxv2.ytdownloader.core.DownloadManager
import com.powermaxv2.ytdownloader.core.Edition
import com.powermaxv2.ytdownloader.core.Engine
import com.powermaxv2.ytdownloader.core.Instagram
import com.powermaxv2.ytdownloader.core.MediaExporter
import com.powermaxv2.ytdownloader.core.Notifications
import com.powermaxv2.ytdownloader.core.Prefs
import com.powermaxv2.ytdownloader.core.UpdateCheckJob
import com.powermaxv2.ytdownloader.core.cleaner.CleanerController
import com.powermaxv2.ytdownloader.core.compress.CompressorController
import com.powermaxv2.ytdownloader.core.convert.ConverterController
import com.powermaxv2.ytdownloader.core.course.CourseController
import com.powermaxv2.ytdownloader.core.files.LaunchSweep
import com.powermaxv2.ytdownloader.core.dossier.DossierController
import com.powermaxv2.ytdownloader.core.files.WorkDir
import com.powermaxv2.ytdownloader.core.history.History
import com.powermaxv2.ytdownloader.core.history.Savings
import com.powermaxv2.ytdownloader.core.i18n.Lang
import com.powermaxv2.ytdownloader.core.i18n.LanguageSwitch
import com.powermaxv2.ytdownloader.core.pdfjoin.JoinController
import com.powermaxv2.ytdownloader.core.rename.RenameController
import com.powermaxv2.ytdownloader.core.photodup.PhotoDupController
import com.powermaxv2.ytdownloader.core.scan.ScanController
import com.powermaxv2.ytdownloader.core.scan.ScanTextController
import com.powermaxv2.ytdownloader.core.signpdf.SignController
import com.powermaxv2.ytdownloader.core.slideshow.SlideController
import com.powermaxv2.ytdownloader.core.split.SplitController
import com.powermaxv2.ytdownloader.core.sticker.StickerController
import com.powermaxv2.ytdownloader.core.status.StatusController
import com.powermaxv2.ytdownloader.core.trim.TrimController
import com.powermaxv2.ytdownloader.core.vault.CapsuleReminders
import com.powermaxv2.ytdownloader.core.voice.VoiceController
import com.powermaxv2.ytdownloader.core.warranty.WarrantyController
import com.powermaxv2.ytdownloader.core.wipe.WipeController
import com.powermaxv2.ytdownloader.core.ytplayer.YouTubePlayerController
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import java.io.File

class App : Application() {
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    lateinit var prefs: Prefs
        private set
    lateinit var engine: Engine
        private set

    /** Not in the Google Play edition ([Edition]), like [updater] and [ytPlayer]. */
    lateinit var downloads: DownloadManager
        private set
    lateinit var updater: AppUpdater
        private set

    /** The Convertisseur's state: lives as long as the app, so a conversion survives leaving its screen. */
    val converter: ConverterController by lazy { ConverterController(this, scope, engine) }

    /** The Compresseur's state, kept the same way (a compression survives leaving its screen). */
    val compressor: CompressorController by lazy { CompressorController(this, scope, engine) }

    /** The Scanner's pages, kept the same way (they stay when the user leaves the tool; gone at the next launch). */
    val scanner: ScanController by lazy { ScanController(this, scope) }

    /** The words read in the scans and "Mes scans", kept the same way (a reading survives leaving the screen). */
    val scanText: ScanTextController by lazy { ScanTextController(this, scope, scanner) }

    /** The Découpeur's state, kept the same way (a cut survives leaving its screen). */
    val trimmer: TrimController by lazy { TrimController(this, scope, engine) }

    /** The Découpe statut's state, kept the same way (a series of statuses keeps being cut off its screen). */
    val statusSplit: SplitController by lazy { SplitController(this, scope, engine) }

    /** The Assembleur PDF's pages and work, kept the same way. */
    val pdfJoin: JoinController by lazy { JoinController(this, scope) }

    /** The Gomme's state, kept the same way (a cleaning survives leaving its screen). */
    val wiper: WipeController by lazy { WipeController(this, scope) }

    /** Vocaux en texte's state, kept the same way (a transcription survives leaving its screen). */
    val voice: VoiceController by lazy { VoiceController(this, scope, engine) }

    /** The Nettoyeur WhatsApp's scan and selection, kept the same way (a deletion survives leaving its screen). */
    val cleaner: CleanerController by lazy { CleanerController(this, scope) }

    /** The Stickers tool's pictures and work, kept the same way (a pack being made survives leaving its screen). */
    val stickers: StickerController by lazy { StickerController(this, scope, engine) }
    /** The Statuts tool's state, kept the same way (a copy survives leaving its screen). */
    val statuses: StatusController by lazy { StatusController(this, scope) }

    /** The Renommeur's files and rule, kept the same way (a renaming survives leaving its screen). */
    val renamer: RenameController by lazy { RenameController(this, scope) }

    /** Signature PDF's open PDF and placed signature, kept the same way (a signing survives leaving its screen). */
    val signPdf: SignController by lazy { SignController(this, scope) }

    /** Doublons photos' scan and selection, kept the same way (a scan of the gallery survives leaving its screen). */
    val photoDuplicates: PhotoDupController by lazy { PhotoDupController(this, scope) }

    /** The Diaporama's photos and work, kept the same way (a video being made survives leaving its screen). */
    val slideshow: SlideController by lazy { SlideController(this, scope, engine) }

    /** The Lecteur YouTube's search results, resolved streams and watch history, kept across screens. */
    val ytPlayer: YouTubePlayerController by lazy {
        if (Edition.STORE) error("Not in this edition") else YouTubePlayerController(this, scope, engine)
    }

    /** Mon dossier's draft and work, kept the same way (the draft itself is also on disk). */
    val dossier: DossierController by lazy { DossierController(this, scope) }

    /** Tickets et garanties' cards and the one being written, kept the same way; also read by its reminders. */
    val warranties: WarrantyController by lazy { WarrantyController(this, scope) }

    /** Mes cours en texte's library, recording and writing, kept the same way. */
    val courses: CourseController by lazy { CourseController(this, scope, engine) { voice.busy } }

    /** "Le ventre de Gulp": what every tool saved, fed by [MediaExporter.onExported]. */
    val history: History by lazy { History(this, scope) }

    /** "Mégaoctets avalés": the weight won by the compressing and cleaning tools. */
    val savings: Savings by lazy { Savings(this) }

    /** True while the main screen is visible (Android only lets a visible app open the install confirmation). */
    @Volatile
    var inForeground = false

    /** The language first: the texts of the enums and tables are read once, some of them by the content providers. */
    override fun attachBaseContext(base: Context) {
        LanguageSwitch.start(base)
        super.attachBaseContext(Lang.wrap(base))
    }

    override fun onCreate() {
        super.onCreate()
        instance = this
        // Leftovers of downloads interrupted by a crash or a force-stop, and copies of the files given to the tools
        // (Convertisseur, Aperçu), which never outlive a launch: set aside now, deleted without delaying the launch.
        val trash = LaunchSweep.detach(cacheDir, listOf("jobs", "analyze", WorkDir.ROOT))
        scope.launch(Dispatchers.IO) {
            LaunchSweep.delete(trash)
            // The Instagram login is gone (1.4.0): the session it stored on the phone is deleted.
            if (!Edition.STORE) Instagram.purgeAccountData(this@App)
        }

        prefs = Prefs(this)
        MediaExporter.onExported = { saved, tool -> history.record(saved, tool) }
        engine = Engine(this, prefs, scope)
        if (!Edition.STORE) {
            downloads = DownloadManager(this, scope, engine, prefs)
            updater = AppUpdater(this, prefs, scope)
            Notifications.createChannels(this)
            UpdateCheckJob.schedule(this, prefs.settings.value.autoCheckAppUpdates)
            engine.start()
        }
        // Android forgets the alarms of an app that was force-stopped.
        scope.launch(Dispatchers.IO) { refreshWarrantyReminders() }
        scope.launch(Dispatchers.IO) { CapsuleReminders.sync(this@App) }
    }

    /** Puts the end-of-warranty reminders back in order; nothing is opened when there is no card. */
    suspend fun refreshWarrantyReminders() {
        if (WarrantyController.hasData(this)) warranties.refreshReminders()
    }

    companion object {
        lateinit var instance: App
            private set
    }
}
