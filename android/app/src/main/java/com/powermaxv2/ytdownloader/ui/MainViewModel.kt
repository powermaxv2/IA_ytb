package com.powermaxv2.ytdownloader.ui

import android.app.Application
import android.net.Uri
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import coil.imageLoader
import com.powermaxv2.ytdownloader.App
import com.powermaxv2.ytdownloader.core.AudioFormat
import com.powermaxv2.ytdownloader.core.DirectItem
import com.powermaxv2.ytdownloader.core.DownloadError
import com.powermaxv2.ytdownloader.core.DownloadRequest
import com.powermaxv2.ytdownloader.core.Edition
import com.powermaxv2.ytdownloader.core.Errors
import com.powermaxv2.ytdownloader.core.Instagram
import com.powermaxv2.ytdownloader.core.InstagramPost
import com.powermaxv2.ytdownloader.core.JobEvent
import com.powermaxv2.ytdownloader.core.JobSpec
import com.powermaxv2.ytdownloader.core.Links
import com.powermaxv2.ytdownloader.core.MediaInfo
import com.powermaxv2.ytdownloader.core.MediaMode
import com.powermaxv2.ytdownloader.core.Notifications
import com.powermaxv2.ytdownloader.core.Platform
import com.powermaxv2.ytdownloader.core.PlaylistEntry
import com.powermaxv2.ytdownloader.core.PlaylistInfo
import com.powermaxv2.ytdownloader.core.PlaylistQuality
import com.powermaxv2.ytdownloader.core.QualityOption
import com.powermaxv2.ytdownloader.core.UpdateCheckJob
import com.powermaxv2.ytdownloader.core.UpdateResult
import com.powermaxv2.ytdownloader.core.VideoContainer
import com.powermaxv2.ytdownloader.core.VideoInfo
import com.powermaxv2.ytdownloader.core.commonArguments
import com.powermaxv2.ytdownloader.core.entry.SelectedText
import com.powermaxv2.ytdownloader.core.files.CacheCleaner
import com.powermaxv2.ytdownloader.core.files.DocType
import com.powermaxv2.ytdownloader.core.files.ImportedFile
import com.powermaxv2.ytdownloader.core.i18n.tr
import com.powermaxv2.ytdownloader.core.samples.Samples
import com.powermaxv2.ytdownloader.core.speed.SpeedController
import com.powermaxv2.ytdownloader.core.str
import com.powermaxv2.ytdownloader.ui.hub.Favorites
import com.powermaxv2.ytdownloader.ui.hub.ToolRegistry
import com.powermaxv2.ytdownloader.ui.hub.WeeklyTool
import com.powermaxv2.ytdownloader.ui.hub.Wish
import com.powermaxv2.ytdownloader.ui.hub.WishSetup
import com.yausername.youtubedl_android.YoutubeDLException
import java.util.Locale
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject

/** Settings is not in the bottom bar: it opens from the gear in each screen header. */
enum class Tab { YOUTUBE, INSTAGRAM, OTHER, DOWNLOADS, SETTINGS }

/** Where the hub is: the home screen (list of tools), a tool, or the settings opened from the home screen. */
enum class Place { HOME, TOOL, SETTINGS }

sealed interface Phase {
    data object Idle : Phase
    data class Loading(val platform: Platform) : Phase
    data class Failed(val message: String) : Phase
    data class Ready(val media: MediaInfo) : Phase
}

/** Link field and analysis result of one link tab (YouTube, Instagram, or Autres for every other site). */
class LinkPane(val platform: Platform, val tab: Tab, val name: String) {
    var urlText by mutableStateOf("")
    var phase by mutableStateOf<Phase>(Phase.Idle)
    internal var job: Job? = null
}

data class Toast(val message: String, val success: Boolean = true, val id: Long = System.nanoTime())

class MainViewModel(application: Application) : AndroidViewModel(application) {
    private val app = application as App
    val engine = app.engine

    /** Not in the Google Play edition ([Edition]), like [updater]. */
    val downloads get() = app.downloads
    val prefs = app.prefs
    val updater get() = app.updater

    /** Result of "Rechercher une mise à jour" in the settings. */
    var appUpdateMessage by mutableStateOf<String?>(null)
        private set

    /** Version whose banner was closed with ✕ (shown again on the next launch). */
    var dismissedUpdate by mutableStateOf<String?>(null)
        private set

    val youtube = LinkPane(Platform.YOUTUBE, Tab.YOUTUBE, "YouTube")
    val insta = LinkPane(Platform.INSTAGRAM, Tab.INSTAGRAM, "Instagram")
    val other = LinkPane(Platform.OTHER, Tab.OTHER, tr("Autres"))

    /** Every launch starts on the home screen. */
    var place by mutableStateOf(Place.HOME)
        private set

    /** Tool shown when [place] is [Place.TOOL]. */
    var toolId by mutableStateOf(ToolRegistry.DOWNLOADER)
        private set

    /** Last tool opened, remembered across launches: the home screen shows it big ([ToolRegistry.featured]). */
    var lastToolId by mutableStateOf(prefs.lastToolId)
        private set

    /** Tools starred on the home screen, in the order they were starred; they open the home screen. */
    var favorites by mutableStateOf(Favorites.decode(prefs.favoriteTools))
        private set

    var tab by mutableStateOf(Tab.YOUTUBE)
        private set

    /** Platform whose colours the app wears: the current link tab, or the last one on Files / Settings. */
    var accentPlatform by mutableStateOf(Platform.YOUTUBE)
        private set

    private var tabBeforeSettings = Tab.YOUTUBE
    var updateMessage by mutableStateOf<String?>(null)
        private set

    /** Incremented each time something is queued: drives the "drop into downloads" animation. */
    var queuedPulse by mutableStateOf(0)
        private set

    /** Size in bytes of Gulp's temporary cache; null until measured by SettingsScreen. */
    var cacheBytes by mutableStateOf<Long?>(null)
        private set

    var clearingCache by mutableStateOf(false)
        private set

    private val _toasts = MutableSharedFlow<Toast>(extraBufferCapacity = 8)
    val toasts: SharedFlow<Toast> = _toasts.asSharedFlow()

    init {
        if (!Edition.STORE) viewModelScope.launch {
            downloads.events.collect { event ->
                when (event) {
                    is JobEvent.Finished -> toast(tr("Terminé : {0}", event.job.title))
                    is JobEvent.Failed -> toast(tr("Échec : {0}", event.job.title), success = false)
                }
            }
        }
    }

    fun selectTab(value: Tab) {
        tab = value
        when (value) {
            Tab.YOUTUBE -> accentPlatform = Platform.YOUTUBE
            Tab.INSTAGRAM -> accentPlatform = Platform.INSTAGRAM
            Tab.OTHER -> accentPlatform = Platform.OTHER
            else -> Unit
        }
    }

    /** Opens a tool of the hub; ignored for an unknown tool or one that is not out yet. */
    fun openTool(id: String) {
        if (ToolRegistry.find(id) == null) return
        toolId = id
        place = Place.TOOL
        if (lastToolId != id) {
            lastToolId = id
            prefs.lastToolId = id
        }
    }

    /** Opens the tool of [wish], set the way the sentence said. A tool at work keeps its own settings. */
    fun openWish(wish: Wish) {
        when (val setup = wish.setup) {
            is WishSetup.Compress -> App.instance.compressor.let { it.setSettings(it.state.value.settings.copy(level = setup.level, goal = setup.goal)) }
            is WishSetup.Speed -> SpeedController.shared.setSpeed(setup.speed)
            is WishSetup.Timer -> return openToolWithText(wish.toolId, tr("{0} secondes", setup.durationMs / 1000))
            null -> Unit
        }
        openTool(wish.toolId)
    }

    private var exampleJob: Job? = null

    /** Opens the tool of the week on its example, painted on the spot. */
    fun tryExample(weekly: WeeklyTool) {
        if (weekly.photos == 0) return openToolWithText(weekly.toolId, weekly.text)
        if (exampleJob?.isActive == true) return
        exampleJob = viewModelScope.launch {
            val photos = withContext(Dispatchers.IO) { runCatching { Samples.photos(getApplication(), weekly.photos) }.getOrDefault(emptyList()) }
            // Gone elsewhere meanwhile: stay there.
            if (place != Place.HOME) return@launch
            if (photos.isEmpty()) toast(tr("L'exemple n'a pas pu être préparé."), success = false) else openToolWithFiles(weekly.toolId, photos)
        }
    }

    /** Stars or unstars a tool of the home screen. */
    fun toggleFavorite(id: String) {
        val starring = id !in favorites
        favorites = Favorites.toggle(favorites, id)
        prefs.favoriteTools = Favorites.encode(favorites)
        // The tool leaves its category for the top of the screen: say where it went.
        if (starring) ToolRegistry.find(id)?.let { toast(tr("{0} épinglé dans les favoris", it.name)) }
    }

    fun goHome() {
        place = Place.HOME
    }

    /** Files waiting for the screen of the tool [tool]. */
    private data class PendingFiles(val tool: String, val uris: List<Uri>)

    /**
     * Files handed to a tool from outside (Ouvrir avec), by the home screen, or by
     * another tool ("Envoyer vers"), waiting for that tool's screen to take them with [consumePendingFiles]. They are
     * addressed: the tool being left is still on screen during the transition and must not take them. Never persisted.
     */
    private var pending by mutableStateOf<PendingFiles?>(null)

    /** First waiting file: the key of the tools' effects. */
    val pendingFile: Uri? get() = pending?.uris?.firstOrNull()

    /** Opens the tool [id] with [uri] (a content:// URI) waiting for it. */
    fun openToolWithFile(id: String, uri: Uri) = openToolWithFiles(id, listOf(uri))

    /** Opens the tool [id] with [uris] (content:// URIs) waiting for it. */
    fun openToolWithFiles(id: String, uris: List<Uri>) {
        if (uris.isEmpty() || ToolRegistry.find(id) == null) return
        pending = PendingFiles(id, uris)
        openTool(id)
    }

    /** The files waiting for the tool [id], once: its screen calls it when it appears (and on each new [pendingFile]). */
    fun consumePendingFiles(id: String): List<Uri> {
        val waiting = pending?.takeIf { it.tool == id } ?: return emptyList()
        pending = null
        return waiting.uris
    }

    /** [consumePendingFiles] for a tool that takes one file at a time. */
    fun consumePendingFile(id: String): Uri? = consumePendingFiles(id).firstOrNull()

    /** A text waiting for the screen of the tool [tool]. */
    private data class PendingText(val tool: String, val text: String)

    /**
     * A text selected in another app ("Lire / Compter / QR code avec Gulp"), waiting for its tool like [pending] does
     * for files: addressed, taken once, at most [SelectedText.MAX_CHARS] characters, never persisted.
     */
    private var waitingText by mutableStateOf<PendingText?>(null)

    /** The waiting text: the key of the tools' effects. */
    val pendingText: String? get() = waitingText?.text

    /** Opens the tool [id] with [text] waiting for it; a blank text only opens the tool. */
    fun openToolWithText(id: String, text: String?) {
        if (ToolRegistry.find(id) == null) return
        waitingText = SelectedText.of(text)?.let { PendingText(id, it) }
        openTool(id)
    }

    /** The text waiting for the tool [id], once (see [consumePendingFiles]). */
    fun consumePendingText(id: String): String? {
        val waiting = waitingText?.takeIf { it.tool == id } ?: return null
        waitingText = null
        return waiting.text
    }

    /** File imported on the home screen: while there is one, the home screen shows the tools for it. Never persisted. */
    var imported by mutableStateOf<ImportedFile?>(null)
        private set

    /** The file being read before it shows. */
    var importing by mutableStateOf(false)
        private set

    /** File just removed from the home screen, until "Annuler" goes away. */
    var removedFile by mutableStateOf<ImportedFile?>(null)
        private set

    private var importJob: Job? = null

    /** Files shared to Gulp: the home screen shows what can be done with them. */
    fun receiveFiles(uris: List<Uri>) {
        goHome()
        importFiles(uris, shared = true)
    }

    fun importFile(uri: Uri) = importFiles(listOf(uri))

    /** Looks at [uris] (content:// URIs), then shows their tools on the home screen; they replace the previous files. */
    fun importFiles(uris: List<Uri>, shared: Boolean = false) {
        val wanted = uris.distinct()
        if (wanted.isEmpty()) return
        importJob?.cancel()
        importing = true
        importJob = viewModelScope.launch {
            val read = readFiles(wanted.take(ImportedFile.MAX_FILES))
            val lost = read.count { it == null }
            // WhatsApp may send a chat along with all its photos: it is the chat that is shared.
            val files = read.filterNotNull().let { all -> all.singleOrNull { it.type == DocType.WHATSAPP }?.takeIf { shared }?.let(::listOf) ?: all }
            if (files.isNotEmpty()) {
                imported = files.first().copy(more = files.drop(1))
                removedFile = null
            }
            when {
                wanted.size == 1 && lost == 1 -> toast(tr("Ce fichier ne peut pas être lu."), success = false)
                files.isEmpty() -> toast(tr("Ces fichiers ne peuvent pas être lus."), success = false)
                lost > 0 -> toast(if (lost > 1) tr("{0} fichiers illisibles, laissés de côté.", lost) else tr("1 fichier illisible, laissé de côté."), success = false)
                wanted.size > ImportedFile.MAX_FILES -> toast(tr("{0} fichiers au plus à la fois.", ImportedFile.MAX_FILES), success = false)
            }
            importing = false
        }
    }

    /** What each file is, in the same order; null for one that Android refuses or that is gone. */
    @OptIn(ExperimentalCoroutinesApi::class)
    private suspend fun readFiles(uris: List<Uri>): List<ImportedFile?> = coroutineScope {
        // A few at a time: each one asks its provider, sometimes a slow one.
        val io = Dispatchers.IO.limitedParallelism(4)
        uris.map { uri -> async(io) { runCatching { ImportedFile.read(app, uri) }.getOrNull() } }.awaitAll()
    }

    /** Back to the whole home screen; [undoRemoveFile] brings the file back. */
    fun removeFile() {
        removedFile = imported ?: return
        imported = null
    }

    fun undoRemoveFile() {
        imported = removedFile ?: return
        removedFile = null
    }

    fun forgetRemovedFile() {
        removedFile = null
    }

    /** From the home screen: settings over the home screen; inside the downloader: its Réglages tab. */
    fun openSettings() {
        if (place != Place.TOOL) {
            place = Place.SETTINGS
            return
        }
        if (tab != Tab.SETTINGS) tabBeforeSettings = tab
        tab = Tab.SETTINGS
    }

    fun closeSettings() {
        if (place == Place.SETTINGS) {
            place = Place.HOME
            return
        }
        selectTab(tabBeforeSettings)
    }

    /** Opens the downloader on [value] (notification "Fichiers", shared link). */
    fun showInDownloader(value: Tab) {
        openTool(ToolRegistry.DOWNLOADER)
        selectTab(value)
    }

    /** Sends a URL from another tool (e.g. Lecteur YouTube) straight into the downloader and analyzes it. */
    fun openInDownloader(url: String) {
        val pane = Links.normalize(url)?.let(::paneFor) ?: youtube
        pane.urlText = url
        show(pane)
        analyze(pane)
    }

    /** Opens Lecteur YouTube directly on a YouTube video (e.g. from the Téléchargeur vidéo card). */
    fun openInYouTubePlayer(url: String, titleHint: String? = null) {
        openTool(ToolRegistry.YT_PLAYER)
        app.ytPlayer.openVideo(url, titleHint = titleHint)
    }

    /** Back to the last link tab (from the empty Files screen). */
    fun openLinkTab() {
        selectTab(
            when (accentPlatform) {
                Platform.INSTAGRAM -> Tab.INSTAGRAM
                Platform.OTHER -> Tab.OTHER
                else -> Tab.YOUTUBE
            },
        )
    }

    fun toast(message: String, success: Boolean = true) {
        _toasts.tryEmit(Toast(message, success))
    }

    // MARK: - Links

    /** YouTube and Instagram links go to their own tab; X, TikTok, Facebook, Snapchat, BeReal and any other site to Autres. */
    private fun paneFor(url: String): LinkPane = when (Links.platform(url)) {
        Platform.YOUTUBE -> youtube
        Platform.INSTAGRAM -> insta
        else -> other
    }

    private fun show(pane: LinkPane) {
        showInDownloader(pane.tab)
    }

    fun onSharedText(text: String) {
        val found = Links.extract(text)
        if (Edition.STORE) {
            // No downloader there: a link becomes a QR code, any other text is counted.
            if (found != null) openToolWithText(ToolRegistry.QR_CODE, found) else openToolWithText(ToolRegistry.TEXT_COUNTER, text)
            return
        }
        val link = found ?: text.trim()
        val pane = Links.normalize(link)?.let(::paneFor) ?: youtube
        pane.urlText = link
        show(pane)
        analyze(pane)
    }

    fun paste(pane: LinkPane, text: String?) {
        if (text.isNullOrBlank()) {
            toast(tr("Le presse-papiers est vide"), success = false)
            return
        }
        pane.urlText = Links.extract(text) ?: text.trim()
        analyze(pane)
    }

    fun reset(pane: LinkPane) {
        pane.job?.cancel()
        pane.urlText = ""
        pane.phase = Phase.Idle
    }

    fun analyze(pane: LinkPane) {
        val url = Links.normalize(pane.urlText)
        if (url == null) {
            pane.phase = Phase.Failed(
                when (pane.platform) {
                    Platform.INSTAGRAM -> tr("Collez un lien Instagram valide (https://www.instagram.com/…).")
                    Platform.OTHER -> tr("Collez un lien https:// valide (X, TikTok, Facebook, Snapchat ou un site de vidéos).")
                    else -> tr("Collez un lien https:// valide (YouTube…).")
                },
            )
            return
        }
        val platform = Links.platform(url)
        // A link pasted in the wrong tab moves to the right tab.
        val target = paneFor(url)
        if (target !== pane) {
            reset(pane)
            target.urlText = url
            show(target)
            val what = if (platform == Platform.OTHER) tr("Lien") else tr("Lien {0}", platform.label)
            toast(tr("{0} : ouvert dans l'onglet {1}", what, target.name))
            analyze(target)
            return
        }
        pane.urlText = url
        pane.job?.cancel()
        if (platform == Platform.BEREAL) {
            pane.phase = Phase.Failed(BEREAL_NO_LINKS)
            return
        }
        pane.phase = Phase.Loading(platform)
        pane.job = viewModelScope.launch {
            pane.phase = try {
                Phase.Ready(if (platform == Platform.INSTAGRAM) fetchInstagram(pane, url) else mediaInfo(ytdlpJson(url), url))
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                Phase.Failed(e.message?.takeIf { it.isNotBlank() } ?: tr("Erreur inconnue."))
            }
        }
    }

    /** Public posts only, read without any account: the app no longer logs in to Instagram. */
    private suspend fun fetchInstagram(pane: LinkPane, link: String): MediaInfo {
        val url = Instagram.resolveLink(link)
        if (url != link) pane.urlText = url
        if (Instagram.isStory(url)) throw DownloadError(STORY_NO_ACCOUNT)
        // Photos have no video format: yt-dlp must describe them instead of stopping with an error.
        val json = ytdlpJson(url, listOf("--ignore-no-formats-error"))
        Instagram.photoPost(json, url)?.let { return MediaInfo.Photos(it) }
        return mediaInfo(json, url)
    }

    private suspend fun ytdlpJson(url: String, extraArgs: List<String> = emptyList()): JSONObject = withContext(Dispatchers.IO) {
        val args = commonArguments + listOf("-J", "--no-playlist", "--flat-playlist", "--no-warnings") + extraArgs + listOf("--", url)
        val response = try {
            engine.execute(args)
        } catch (e: YoutubeDLException) {
            throw DownloadError(Errors.friendly((e.message ?: "").lines()))
        }
        runCatching { JSONObject(response.out.trim()) }.getOrElse {
            // Keep yt-dlp's own explanation when it gave one instead of blaming an out-of-date yt-dlp.
            val reason = response.err.lines().map { it.trim().take(300) }.filter { it.isNotEmpty() }
            throw DownloadError(if (reason.isEmpty()) UNREADABLE else Errors.friendly(reason.takeLast(5)))
        }
    }

    private fun mediaInfo(json: JSONObject, url: String): MediaInfo =
        if (json.str("_type") == "playlist") {
            val playlist = PlaylistInfo.from(json, url)
            if (playlist.entries.isEmpty()) throw DownloadError(NO_MEDIA)
            MediaInfo.Playlist(playlist)
        } else {
            val info = VideoInfo.from(json)
            if (info.formats.isEmpty()) throw DownloadError(NO_MEDIA)
            MediaInfo.Video(info, url)
        }

    // MARK: - Downloads

    private fun request(
        url: String,
        mode: MediaMode,
        height: Int?,
        qualityLabel: String,
        container: VideoContainer,
        audioFormat: AudioFormat,
        playlistItem: Int? = null,
    ): DownloadRequest {
        val s = prefs.settings.value
        return DownloadRequest(
            url = url,
            mode = mode,
            height = height,
            qualityLabel = qualityLabel,
            container = container,
            audioFormat = audioFormat,
            embedThumbnail = s.embedThumbnail,
            embedMetadata = s.embedMetadata,
            embedChapters = s.embedChapters,
            subtitles = s.subtitles,
            subtitleLangs = s.subtitleLangs,
            playlistItem = playlistItem,
        )
    }

    private fun rememberChoices(container: VideoContainer, audioFormat: AudioFormat) {
        prefs.update { it.copy(container = container, audioFormat = audioFormat) }
    }

    fun downloadVideo(
        info: VideoInfo,
        sourceUrl: String,
        mode: MediaMode,
        quality: QualityOption?,
        container: VideoContainer,
        audioFormat: AudioFormat,
    ) {
        rememberChoices(container, audioFormat)
        val req = request(sourceUrl, mode, quality?.height, quality?.label ?: tr("Max"), container, audioFormat)
        downloads.enqueue(info.title, info.thumbnail, req.summary, Links.platform(sourceUrl), JobSpec.YtDlp(req))
        queued(tr("Ajouté aux téléchargements"))
    }

    fun downloadPlaylist(
        playlist: PlaylistInfo,
        entries: List<PlaylistEntry>,
        mode: MediaMode,
        quality: PlaylistQuality,
        container: VideoContainer,
        audioFormat: AudioFormat,
    ) {
        if (entries.isEmpty()) return
        rememberChoices(container, audioFormat)
        val platform = Links.platform(playlist.sourceUrl)
        entries.forEach { entry ->
            val req = request(
                url = entry.url ?: playlist.sourceUrl,
                mode = mode,
                height = quality.height,
                qualityLabel = quality.summaryLabel,
                container = container,
                audioFormat = audioFormat,
                playlistItem = if (entry.url == null) entry.position else null,
            )
            downloads.enqueue(entry.title, entry.thumbnail, req.summary, platform, JobSpec.YtDlp(req))
        }
        val n = entries.size
        queued(
            when {
                mode == MediaMode.AUDIO -> if (n > 1) tr("{0} pistes audio ajoutées", n) else tr("1 piste audio ajoutée")
                n > 1 -> tr("{0} vidéos ajoutées", n)
                else -> tr("1 vidéo ajoutée")
            },
        )
    }

    fun downloadPhotos(post: InstagramPost, indexes: List<Int>) {
        val items = indexes.sorted().mapNotNull { post.items.getOrNull(it)?.let { media -> it to media } }
        if (items.isEmpty()) return
        val owner = (post.owner ?: "instagram").replace(Regex("[^A-Za-z0-9._-]"), "_")
        val direct = items.map { (index, media) ->
            val ext = Uri.parse(media.url).lastPathSegment
                ?.substringAfterLast('.', "")
                ?.lowercase(Locale.ROOT)
                ?.takeIf { it in setOf("jpg", "jpeg", "png", "webp", "heic", "mp4") }
                ?: if (media.isVideo) "mp4" else "jpg"
            DirectItem(media.url, "${owner}_${post.shortcode}_${index + 1}.$ext")
        }
        val photos = items.count { !it.second.isVideo }
        val videos = items.size - photos
        val summary = listOfNotNull(
            photos.takeIf { it > 0 }?.let { if (it > 1) tr("{0} photos", it) else tr("1 photo") },
            videos.takeIf { it > 0 }?.let { if (it > 1) tr("{0} vidéos", it) else tr("1 vidéo") },
        ).joinToString(" · ")
        downloads.enqueue(post.title, post.items.firstOrNull()?.thumbnail, summary, Platform.INSTAGRAM, JobSpec.Direct(direct))
        queued(tr("Ajouté aux téléchargements"))
    }

    private fun queued(message: String) {
        queuedPulse++
        toast(message)
    }

    // MARK: - App updates

    fun startAppUpdate() {
        dismissedUpdate = null
        Notifications.cancelUpdate(app)
        updater.startUpdate()
    }

    fun dismissAppUpdate(version: String) {
        dismissedUpdate = version
    }

    fun setAutoCheckAppUpdates(enabled: Boolean) {
        prefs.update { it.copy(autoCheckAppUpdates = enabled) }
        UpdateCheckJob.schedule(app, enabled)
    }

    fun checkAppUpdate() {
        if (updater.checking.value) return
        appUpdateMessage = null
        viewModelScope.launch {
            appUpdateMessage = try {
                val release = updater.check(force = true)
                if (release == null) {
                    tr("Gulp est à jour (version {0}).", updater.currentVersion)
                } else {
                    dismissedUpdate = null
                    tr("Version {0} disponible : touchez « Mettre à jour » en haut de l'écran.", release.version)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                when (e.message) {
                    "HTTP 403", "HTTP 429" -> tr("GitHub limite les vérifications pour le moment : réessayez dans une heure.")
                    else -> tr("Vérification impossible : {0}", e.message?.takeIf { it.isNotBlank() } ?: tr("pas de réseau"))
                }
            }
        }
    }

    // MARK: - yt-dlp updates

    fun updateYtDlp() {
        if (engine.updating.value) return
        updateMessage = null
        viewModelScope.launch {
            updateMessage = try {
                when (val result = engine.update()) {
                    is UpdateResult.Updated -> tr("yt-dlp mis à jour : {0} (empreinte vérifiée)", result.version)
                    is UpdateResult.UpToDate -> tr("yt-dlp est à jour ({0})", result.version)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                tr("Échec de la mise à jour : {0}", e.message ?: e.javaClass.simpleName)
            }
        }
    }

    // MARK: - Temporary cache

    fun refreshCacheSize() {
        viewModelScope.launch {
            cacheBytes = withContext(Dispatchers.IO) { CacheCleaner.measureBytes(app.cacheDir) }
        }
    }

    fun clearCache() {
        if (clearingCache) return
        clearingCache = true
        viewModelScope.launch {
            try {
                val freed = withContext(Dispatchers.IO) {
                    val before = CacheCleaner.measureBytes(app.cacheDir)
                    // The thumbnails' cache is open: emptied through its owner, which would otherwise lose track of its files.
                    app.imageLoader.diskCache?.clear()
                    CacheCleaner.clear(app.cacheDir)
                    (before - CacheCleaner.measureBytes(app.cacheDir)).coerceAtLeast(0L)
                }
                cacheBytes = withContext(Dispatchers.IO) { CacheCleaner.measureBytes(app.cacheDir) }
                if (freed > 0L) {
                    toast(tr("Cache vidé · {0} libérés", com.powermaxv2.ytdownloader.core.Fmt.bytes(freed.toDouble())))
                } else {
                    toast(tr("Le cache temporaire est déjà vide"))
                }
            } finally {
                clearingCache = false
            }
        }
    }

    companion object {
        private val NO_MEDIA get() = tr("Aucune vidéo téléchargeable trouvée à ce lien (les directs en cours ne sont pas pris en charge).")
        private val STORY_NO_ACCOUNT get() =
            tr("Les stories Instagram ne se voient qu'avec un compte connecté, et l'app ne se connecte plus à Instagram " +
                "(pour protéger votre compte) : elles ne peuvent pas être téléchargées.")
        private val BEREAL_NO_LINKS get() =
            tr("BeReal ne donne aucun lien vers une publication : les BeReal ne se voient que dans l'application, " +
                "et les liens bere.al ne mènent qu'à un profil. Il n'y a rien à télécharger depuis ce lien.")
        private val UNREADABLE get() =
            tr("yt-dlp n'a rien pu lire à ce lien. Vérifiez-le et réessayez ; si cela persiste, mettez yt-dlp à jour dans les réglages.")
    }
}
