package com.powermaxv2.ytdownloader.ui.hub

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ReceiptLong
import androidx.compose.material.icons.rounded.AccountCircle
import androidx.compose.material.icons.rounded.AutoAwesomeMosaic
import androidx.compose.material.icons.rounded.BlurOn
import androidx.compose.material.icons.rounded.BrandingWatermark
import androidx.compose.material.icons.rounded.CameraRoll
import androidx.compose.material.icons.rounded.CleaningServices
import androidx.compose.material.icons.rounded.Collections
import androidx.compose.material.icons.rounded.Colorize
import androidx.compose.material.icons.rounded.Compress
import androidx.compose.material.icons.rounded.ContentCut
import androidx.compose.material.icons.rounded.Dialpad
import androidx.compose.material.icons.rounded.DocumentScanner
import androidx.compose.material.icons.rounded.DonutLarge
import androidx.compose.material.icons.rounded.DoneAll
import androidx.compose.material.icons.rounded.Draw
import androidx.compose.material.icons.rounded.FormatSize
import androidx.compose.material.icons.rounded.Forum
import androidx.compose.material.icons.rounded.Gif
import androidx.compose.material.icons.rounded.Headphones
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.Password
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material.icons.rounded.PictureAsPdf
import androidx.compose.material.icons.rounded.Preview
import androidx.compose.material.icons.rounded.QrCode2
import androidx.compose.material.icons.rounded.QrCodeScanner
import androidx.compose.material.icons.rounded.Quickreply
import androidx.compose.material.icons.rounded.RecordVoiceOver
import androidx.compose.material.icons.rounded.RingVolume
import androidx.compose.material.icons.rounded.School
import androidx.compose.material.icons.rounded.Storefront
import androidx.compose.material.icons.rounded.Slideshow
import androidx.compose.material.icons.rounded.SmartDisplay
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.SwapHoriz
import androidx.compose.material.icons.rounded.TextFormat
import androidx.compose.material.icons.rounded.Timer
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.FolderCopy
import androidx.compose.material.icons.rounded.Quiz
import androidx.compose.material.icons.rounded.Receipt
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Blender
import androidx.compose.material.icons.rounded.Casino
import androidx.compose.material.icons.rounded.Castle
import androidx.compose.material.icons.rounded.Spellcheck
import androidx.compose.material.icons.rounded.TrackChanges
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.vector.ImageVector
import com.powermaxv2.ytdownloader.core.Edition
import com.powermaxv2.ytdownloader.core.Platform
import com.powermaxv2.ytdownloader.core.i18n.tr
import com.powermaxv2.ytdownloader.ui.MainViewModel
import com.powermaxv2.ytdownloader.ui.tools.readaloud.ReadAloudTool
import com.powermaxv2.ytdownloader.ui.tools.bill.BillTool
import com.powermaxv2.ytdownloader.ui.tools.blur.BlurTool
import com.powermaxv2.ytdownloader.ui.tools.capture.CaptureTool
import com.powermaxv2.ytdownloader.ui.tools.chat.ChatStatsTool
import com.powermaxv2.ytdownloader.ui.tools.chess.ChessTool
import com.powermaxv2.ytdownloader.ui.tools.cleaner.CleanerTool
import com.powermaxv2.ytdownloader.ui.tools.collage.CollageTool
import com.powermaxv2.ytdownloader.ui.tools.colors.ColorPickerTool
import com.powermaxv2.ytdownloader.ui.tools.compress.CompressorTool
import com.powermaxv2.ytdownloader.ui.tools.convert.ConverterTool
import com.powermaxv2.ytdownloader.ui.tools.course.CourseTool
import com.powermaxv2.ytdownloader.ui.tools.darts.DartsTool
import com.powermaxv2.ytdownloader.ui.tools.shop.ShopTool
import com.powermaxv2.ytdownloader.ui.tools.direct.DirectTool
import com.powermaxv2.ytdownloader.ui.tools.gif.GifTool
import com.powermaxv2.ytdownloader.ui.tools.level.LevelIcon
import com.powermaxv2.ytdownloader.ui.tools.level.LevelTool
import com.powermaxv2.ytdownloader.ui.tools.password.PasswordTool
import com.powermaxv2.ytdownloader.ui.tools.pdfimages.PdfImagesTool
import com.powermaxv2.ytdownloader.ui.tools.pdfjoin.PdfJoinTool
import com.powermaxv2.ytdownloader.ui.tools.photodup.PhotoDupTool
import com.powermaxv2.ytdownloader.ui.tools.preview.PreviewTool
import com.powermaxv2.ytdownloader.ui.tools.profilefit.ProfileFitTool
import com.powermaxv2.ytdownloader.ui.tools.mylink.MyLinkTool
import com.powermaxv2.ytdownloader.ui.tools.qr.QrTool
import com.powermaxv2.ytdownloader.ui.tools.quickreply.QuickReplyTool
import com.powermaxv2.ytdownloader.ui.tools.reader.ReaderTool
import com.powermaxv2.ytdownloader.ui.tools.recorder.RecorderTool
import com.powermaxv2.ytdownloader.ui.tools.rename.RenameIcon
import com.powermaxv2.ytdownloader.ui.tools.rename.RenameTool
import com.powermaxv2.ytdownloader.ui.tools.resize.ResizeIcon
import com.powermaxv2.ytdownloader.ui.tools.resize.ResizeTool
import com.powermaxv2.ytdownloader.ui.tools.rewind.RewindTool
import com.powermaxv2.ytdownloader.ui.tools.ringtone.RingtoneTool
import com.powermaxv2.ytdownloader.ui.tools.scan.ScannerTool
import com.powermaxv2.ytdownloader.ui.tools.signpdf.SignPdfTool
import com.powermaxv2.ytdownloader.ui.tools.slideshow.SlideshowTool
import com.powermaxv2.ytdownloader.ui.tools.speed.SpeedTool
import com.powermaxv2.ytdownloader.ui.tools.sticker.StickerIcon
import com.powermaxv2.ytdownloader.ui.tools.sticker.StickerTool
import com.powermaxv2.ytdownloader.ui.tools.split.SplitTool
import com.powermaxv2.ytdownloader.ui.tools.status.StatusIcon
import com.powermaxv2.ytdownloader.ui.tools.status.StatusTool
import com.powermaxv2.ytdownloader.ui.tools.styled.StyledTextTool
import com.powermaxv2.ytdownloader.ui.tools.textcount.TextCountTool
import com.powermaxv2.ytdownloader.ui.tools.timer.TimerTool
import com.powermaxv2.ytdownloader.ui.tools.trim.TrimTool
import com.powermaxv2.ytdownloader.ui.tools.units.UnitsIcon
import com.powermaxv2.ytdownloader.ui.tools.units.UnitsTool
import com.powermaxv2.ytdownloader.ui.tools.vault.VaultTool
import com.powermaxv2.ytdownloader.ui.tools.voice.VoiceTool
import com.powermaxv2.ytdownloader.ui.tools.watermark.WatermarkTool
import com.powermaxv2.ytdownloader.ui.tools.wipe.EraserIcon
import com.powermaxv2.ytdownloader.ui.tools.wipe.WipeTool
import com.powermaxv2.ytdownloader.ui.tools.ytplayer.YouTubePlayerTool
import com.powermaxv2.ytdownloader.ui.tools.dossier.DossierTool
import com.powermaxv2.ytdownloader.ui.tools.quiz.QuizTool
import com.powermaxv2.ytdownloader.ui.tools.warranty.WarrantyTool
import com.powermaxv2.ytdownloader.ui.tools.history.HistoryTool
import com.powermaxv2.ytdownloader.ui.tools.recipes.RecipeTool
import com.powermaxv2.ytdownloader.ui.tools.scores.ScoresTool
import com.powermaxv2.ytdownloader.ui.tools.words.WordsTool

// Gulp is a hub: the home screen lists the tools, each tool is a full screen of its own.
// Adding a tool = one entry in ToolRegistry.tools and one composable for its screen.

/** One tool of the hub, as the home screen shows it. */
@Immutable
class GulpTool(
    /** Stable identifier (saved state, intents): never rename it once released. */
    val id: String,
    val name: String,
    val tagline: String,
    /** Platforms whose logos float on the card; empty for a tool that is not about a website. */
    val platforms: List<Platform> = emptyList(),
    /** Short words shown as chips on the card. */
    val tags: List<String> = emptyList(),
    /** Symbol of the tool, drawn on its home card when it has no [platforms]. */
    val icon: ImageVector? = null,
    /** The tool's screen, drawn full screen over the skin background; null = "À venir" card, not openable. */
    val screen: (@Composable (MainViewModel) -> Unit)? = null,
) {
    val available: Boolean get() = screen != null
}

object ToolRegistry {
    const val DOWNLOADER = "downloader"

    /** File converter (images, audio, video, documents). */
    const val CONVERTER = "converter"

    /** File preview (images, PDF, text, ZIP contents, media info). Also "Ouvrir avec → Gulp". */
    const val PREVIEW = "preview"

    /** "Vu, répondu": who answers fastest in a WhatsApp discussion export. Also reached by sharing the export to Gulp. */
    const val CHAT_STATS = "chat-stats"

    /** File compressor (photos, videos, sounds, PDF, or several files in one ZIP). */
    const val COMPRESSOR = "compressor"

    /** QR codes: read one (camera or picture), or create one for a link, a text, a Wi-Fi network or a contact. */
    const val QR_CODE = "qr-code"

    /** Document scanner: photos of pages, cropped, straightened and cleaned, into one PDF. */
    const val SCANNER = "scanner"

    /** Découpeur: keeps a passage of a video or a sound (video, sound only, ringtone or GIF). */
    const val TRIMMER = "trimmer"

    /** Gomme: erases what photos tell (place, phone, author, date) into clean copies. */
    const val WIPER = "wiper"

    /** Assembleur PDF: several PDF and photos in one, pages moved, turned or removed, or a PDF cut in several. */
    const val PDF_JOIN = "pdf-join"

    /** Vocaux en texte: writes down a voice note (WhatsApp, memo), offline. */
    const val VOICE_TEXT = "voice-text"

    /** Nettoyeur WhatsApp: finds WhatsApp's duplicates and big media in its folder, and deletes what the user checks. */
    const val CLEANER = "whatsapp-cleaner"

    /** Stickers: photos, a video or a GIF into a WhatsApp sticker pack, added to WhatsApp directly. */
    const val STICKERS = "stickers"

    /** Statuts: keeps the photos and videos of WhatsApp statuses before they vanish (24 h). */
    const val STATUSES = "statuses"

    /** Texte stylé: a text in WhatsApp's styles (*gras*, _italique_, ~barré~…) and in Unicode fonts, ready to paste. */
    const val STYLED_TEXT = "styled-text"

    /** Découpe statut: a long video cut into parts of 30 s or 1 min, to post one after the other as WhatsApp statuses. */
    const val STATUS_SPLIT = "status-split"

    /** Message direct: opens a WhatsApp chat with a number that is not in the contacts (WhatsApp's wa.me link). */
    const val DIRECT_CHAT = "whatsapp-direct"

    /** Lecteur de discussion: a WhatsApp export read back in bubbles, searched, and printed to PDF. */
    const val CHAT_READER = "chat-reader"

    /** Réponses rapides: ready-made messages with {variables}, copied or sent to WhatsApp in one touch. */
    const val QUICK_REPLIES = "quick-replies"

    /** Photo de profil entière: a whole photo shrunk into WhatsApp's round profile picture, on a blurred or plain backdrop. */
    const val PROFILE_FIT = "profile-fit"

    /** Signature PDF: a signature drawn once with the finger, placed on a page of a PDF, saved as a signed copy. */
    const val SIGN_PDF = "sign-pdf"

    /** Filigrane: a see-through text ("Copie pour location – date") across a photo or every page of a PDF, saved as a copy. */
    const val WATERMARK = "watermark"

    /** Redimensionneur: several photos made smaller (side, percentage or weight), cut to a shape, as JPG / PNG / WebP copies. */
    const val IMAGE_RESIZER = "image-resizer"

    /** Doublons photos: the photos of the gallery that are the same or look the same, the best one kept, the others deleted. */
    const val PHOTO_DUPLICATES = "photo-duplicates"

    /** Diaporama: photos into a short MP4 (durations, transitions, Ken Burns zoom, music), made on the phone. */
    const val SLIDESHOW = "slideshow"

    /** Mon lien WhatsApp: the user's own wa.me link and its QR code, with a message ready for whoever opens it. */
    const val MY_LINK = "whatsapp-link"

    /** Renommeur: renames many files at once from pieces (text, number, date, old name, replace), with a live preview. */
    const val RENAMER = "file-renamer"

    /** Coffre-fort: photos and files sealed (AES-256-GCM) in Gulp's private folder, opened with a code or the fingerprint. */
    const val VAULT = "vault"

    /** Enregistreur vocal: voice memos recorded, played back (speed, seek), renamed, shared or copied to Music/Gulp. */
    const val VOICE_RECORDER = "voice-recorder"

    /** Partage d'addition: a restaurant bill split between friends (tip, different parts, own orders), to the cent. */
    const val BILL_SPLIT = "bill-split"

    /** Convertisseur d'unités: lengths, weights, temperatures, speeds, cooking… from one unit to another, offline. Not the file Convertisseur. */
    const val UNIT_CONVERTER = "unit-converter"

    /** Niveau à bulle: the phone's tilt sensor as a spirit level, lying flat (round vial) or on an edge (tube). */
    const val LEVEL = "bubble-level"

    /** Compteur de texte: words, characters, reading time, SMS / X / Instagram limits, and the case changed in one touch. */
    const val TEXT_COUNTER = "text-counter"

    /** Mots de passe: strong random passwords, passphrases of French words or PIN codes (SecureRandom), with a strength gauge. */
    const val PASSWORDS = "password-generator"

    /** Vitesse vidéo: a video slowed down (×0.25…) or sped up (…×8), its sound following, warped like a tape, or removed. */
    const val VIDEO_SPEED = "video-speed"

    /** Sonneries: the best passage of a song cut into a ringtone, a notification or an alarm, set as the phone's default. */
    const val RINGTONES = "ringtones"

    /** Minuteur et chrono: named countdowns that ring like an alarm clock, screen off, and a stopwatch with laps. */
    const val TIMER = "timer"

    /** Capture d'image: the perfect moment of a video, found image by image (or the sharpest one), saved as a full-size photo. */
    const val FRAME_GRAB = "frame-grab"

    /** Flouter une photo: faces, plates or numbers hidden (blur, pixels or black) with the finger, saved as a copy. */
    const val PHOTO_BLUR = "photo-blur"

    /** Pipette: a colour read by touching a photo (HEX, RVB, TSL, CMJN), and the photo's palette. */
    const val COLOR_PICKER = "color-picker"

    /** Créateur de GIF: a passage of a video or a few photos into a light looping GIF (boomerang, speed, caption). */
    const val GIF_MAKER = "gif-maker"

    /** PDF en images: each chosen page of a PDF as a JPG / PNG picture, or the pictures it holds taken out. */
    const val PDF_IMAGES = "pdf-images"
    const val COLLAGE = "photo-collage"

    /** Lecture à voix haute: a text (typed, pasted or from a file) read by the phone's voice, and saved as audio. */
    const val READ_ALOUD = "read-aloud"

    /** Lecteur YouTube: search and watch YouTube videos directly inside Gulp (quality, speed, fullscreen, chapters). */
    const val YT_PLAYER = "yt-player"

    /** Gulp Rewind: Le bilan animé de ton groupe : podium, heures folles et refrains, en story à partager. */
    const val REWIND = "rewind"

    /** Mon dossier: Photographie, masque, marque et assemble tes papiers en un seul PDF prêt à envoyer. */
    val DOSSIER = tr("dossier")

    /** Qui a écrit ça ?: Un quiz tiré de vos vrais messages : devine qui a écrit quoi, en se passant le téléphone. */
    const val CHAT_QUIZ = "chat-quiz"

    /** Tickets et garanties: Garde tes tickets de caisse et sois prévenu avant la fin de chaque garantie. */
    const val WARRANTIES = "warranties"

    /** Le ventre de Gulp: Tout ce que Gulp a produit, tous outils confondus : retrouve un fichier et refais pareil. */
    const val HISTORY = "history"

    /** Recettes: Enregistre tes enchaînements d'outils et rejoue-les d'un geste sur tes fichiers. */
    const val RECIPES = "recipes"

    /** Mes cours en texte: Enregistre un cours, lis-le en texte découpé par moments et garde-le en PDF. */
    const val COURSE = "course-notes"

    /** Gulp Boutique: Affiche, menu, lien WhatsApp et réponses prêtes pour ta boutique, à ses couleurs. */
    const val SHOP = "shop"

    /** Échecs: a blitz clock for two over the whole screen, a memo (setting up, moves, special moves), draws and helpers. */
    const val CHESS = "chess"

    /** Fléchettes: 301, 501 or 701 counted by touching the board, with the way to finish. */
    const val DARTS = "darts"

    /** Jeux de lettres: is this word in the list, and what can these letters make? Offline, in three languages. */
    const val WORDS = "word-games"

    /** Scores et dés: the points of any game, dice, and who starts. */
    const val SCORES = "scores-dice"

    private fun comingSoon(slot: Int) = GulpTool(
        id = "soon-$slot",
        name = tr("Outil n°{0}", slot),
        tagline = tr("Un nouvel outil arrive ici."),
    )

    /** The Google Play edition ([Edition]) goes without the tools marked "null". */
    val tools: List<GulpTool> = listOfNotNull(
        if (Edition.STORE) null else GulpTool(
            id = DOWNLOADER,
            name = tr("Téléchargeur vidéo"),
            tagline = tr("YouTube, Instagram, TikTok, X… en vidéo ou en audio, enregistré dans la Galerie."),
            platforms = listOf(Platform.YOUTUBE, Platform.INSTAGRAM, Platform.TIKTOK, Platform.TWITTER),
            tags = listOf(tr("Jusqu'à 4K"), "MP4 · MP3", tr("Partager → Gulp")),
            screen = { vm -> DownloaderTool(vm) },
        ),
        GulpTool(
            id = CONVERTER,
            name = tr("Convertisseur"),
            tagline = tr("Change le format d'une photo, d'un son, d'une vidéo ou d'un document, sur le téléphone."),
            tags = listOf(tr("Photo · Son · Vidéo"), tr("Hors ligne"), tr("Partager → Gulp")),
            icon = Icons.Rounded.SwapHoriz,
            screen = { vm -> ConverterTool(vm) },
        ),
        GulpTool(
            id = PREVIEW,
            name = tr("Aperçu"),
            tagline = tr("Ouvre une image, un PDF, un texte ou une archive ZIP pour voir ce qu'il y a dedans."),
            tags = listOf(tr("Image · PDF · Texte"), "ZIP", tr("Ouvrir avec Gulp")),
            icon = Icons.Rounded.Preview,
            screen = { vm -> PreviewTool(vm) },
        ),
        GulpTool(
            id = CHAT_STATS,
            name = tr("Vu, répondu"),
            tagline = tr("Qui répond le plus vite dans un groupe WhatsApp ? Temps de réponse, podium, messages et refrains."),
            tags = listOf("WhatsApp", tr("Temps de réponse"), tr("Partager → Gulp")),
            icon = Icons.Rounded.DoneAll,
            screen = { vm -> ChatStatsTool(vm) },
        ),
        GulpTool(
            id = COMPRESSOR,
            name = tr("Compresseur"),
            tagline = tr("Rend une photo, une vidéo ou un PDF plus léger pour l'envoyer, ou range plusieurs fichiers dans un ZIP."),
            tags = listOf(tr("Photo · Vidéo · PDF"), "ZIP", tr("Avant / après")),
            icon = Icons.Rounded.Compress,
            screen = { vm -> CompressorTool(vm) },
        ),
        GulpTool(
            id = QR_CODE,
            name = tr("QR code"),
            tagline = tr("Scanne un QR code ou un code-barres, ou crée le tien : lien, texte, Wi-Fi ou contact."),
            tags = listOf(tr("Scanner"), tr("Créer"), tr("Wi-Fi · Lien")),
            icon = Icons.Rounded.QrCodeScanner,
            screen = { vm -> QrTool(vm) },
        ),
        GulpTool(
            id = SCANNER,
            name = tr("Scanner"),
            tagline = tr("Photographie des pages, Gulp les recadre, les redresse et les nettoie, puis en fait un seul PDF."),
            tags = listOf(tr("Photo → PDF"), tr("Recadrage auto"), tr("Hors ligne")),
            icon = Icons.Rounded.DocumentScanner,
            screen = { vm -> ScannerTool(vm) },
        ),
        GulpTool(
            id = TRIMMER,
            name = tr("Découpeur"),
            tagline = tr("Garde juste le bon moment d'une vidéo ou d'un son, ou tires-en le son, une sonnerie ou un GIF."),
            tags = listOf(tr("Vidéo · Son"), tr("Sonnerie · GIF"), tr("Sans réencodage")),
            icon = Icons.Rounded.ContentCut,
            screen = { vm -> TrimTool(vm) },
        ),
        GulpTool(
            id = WIPER,
            name = tr("Gomme"),
            tagline = tr("Efface ce que tes photos disent de toi (lieu, téléphone, nom) avant de les envoyer."),
            tags = listOf(tr("Lieu · Téléphone · Nom"), tr("Hors ligne"), tr("Image intacte")),
            icon = EraserIcon,
            screen = { vm -> WipeTool(vm) },
        ),
        GulpTool(
            id = PDF_JOIN,
            name = tr("Assembleur PDF"),
            tagline = tr("Colle plusieurs PDF et photos en un seul, change l'ordre, tourne ou retire des pages, ou sépare un PDF."),
            tags = listOf(tr("PDF · Photos"), tr("Ordre · Rotation"), tr("Séparer")),
            icon = Icons.Rounded.PictureAsPdf,
            screen = { vm -> PdfJoinTool(vm) },
        ),
        GulpTool(
            id = VOICE_TEXT,
            name = tr("Vocaux en texte"),
            tagline = tr("Lis un vocal WhatsApp au lieu de l'écouter : Gulp l'écrit mot à mot, sur le téléphone, sans rien envoyer."),
            tags = listOf("WhatsApp", tr("Hors ligne"), tr("Partager → Gulp")),
            icon = Icons.Rounded.RecordVoiceOver,
            screen = { vm -> VoiceTool(vm) },
        ),
        GulpTool(
            id = CLEANER,
            name = tr("Nettoyeur WhatsApp"),
            tagline = tr("Trouve les doublons et les gros médias de WhatsApp, et libère de la place en quelques touchers."),
            tags = listOf("WhatsApp", tr("Doublons"), tr("Hors ligne")),
            icon = Icons.Rounded.CleaningServices,
            screen = { vm -> CleanerTool(vm) },
        ),
        GulpTool(
            id = STICKERS,
            name = tr("Stickers"),
            tagline = tr("Transforme une photo, une vidéo ou un GIF en stickers WhatsApp et ajoute le pack direct dans WhatsApp."),
            tags = listOf("WhatsApp", tr("Photo · Vidéo · GIF"), tr("Fond effacé")),
            icon = StickerIcon,
            screen = { vm -> StickerTool(vm) },
        ),
        GulpTool(
            id = STYLED_TEXT,
            name = tr("Texte stylé"),
            tagline = tr("Écris une fois, colle-le en gras, barré, gothique ou en bulles dans WhatsApp."),
            tags = listOf("WhatsApp", tr("24 styles"), tr("Copier · Envoyer")),
            icon = Icons.Rounded.TextFormat,
            screen = { vm -> StyledTextTool(vm) },
        ),
        GulpTool(
            id = STATUSES,
            name = tr("Statuts"),
            tagline = tr("Garde les photos et vidéos des statuts WhatsApp de tes contacts avant qu'ils disparaissent."),
            tags = listOf("WhatsApp", tr("Photo · Vidéo"), tr("Hors ligne")),
            icon = StatusIcon,
            screen = { vm -> StatusTool(vm) },
        ),
        GulpTool(
            id = STATUS_SPLIT,
            name = tr("Découpe statut"),
            tagline = tr("Coupe une longue vidéo en morceaux d'une minute, prêts à poster à la suite en statut WhatsApp."),
            tags = listOf("WhatsApp", "30 s · 1 min", tr("Sans réencodage")),
            icon = Icons.Rounded.DonutLarge,
            screen = { vm -> SplitTool(vm) },
        ),
        GulpTool(
            id = DIRECT_CHAT,
            name = tr("Écrire sans enregistrer"),
            tagline = tr("Écris sur WhatsApp à un numéro sans l'ajouter à tes contacts : colle-le, la discussion s'ouvre."),
            tags = listOf("WhatsApp", tr("Message prêt"), tr("Sans contact")),
            icon = Icons.Rounded.Dialpad,
            screen = { vm -> DirectTool(vm) },
        ),
        GulpTool(
            id = CHAT_READER,
            name = tr("Lecteur de discussion"),
            tagline = tr("Relis une discussion WhatsApp exportée en bulles, comme dans l'appli, cherche dedans et garde-la en PDF."),
            tags = listOf("WhatsApp", tr("Recherche"), tr("Export PDF")),
            icon = Icons.Rounded.Forum,
            screen = { vm -> ReaderTool(vm) },
        ),
        GulpTool(
            id = QUICK_REPLIES,
            name = tr("Réponses rapides"),
            tagline = tr("Tes messages tout faits, avec l'heure ou un prénom glissés dedans, copiés ou envoyés dans WhatsApp en un geste."),
            tags = listOf("WhatsApp", tr("{heure} · {prénom}"), tr("Copier · Envoyer")),
            icon = Icons.Rounded.Quickreply,
            screen = { vm -> QuickReplyTool(vm) },
        ),
        GulpTool(
            id = PROFILE_FIT,
            name = tr("Photo de profil entière"),
            tagline = tr("Mets toute ta photo dans le rond WhatsApp, sans tête ni ami coupé, sur un fond flou ou de sa couleur."),
            tags = listOf("WhatsApp", tr("Fond flou"), tr("Hors ligne")),
            icon = Icons.Rounded.AccountCircle,
            screen = { vm -> ProfileFitTool(vm) },
        ),
        GulpTool(
            id = SIGN_PDF,
            name = tr("Signature PDF"),
            tagline = tr("Dessine ta signature une fois avec le doigt, pose-la sur n'importe quel PDF et enregistre-le signé."),
            tags = listOf("PDF", tr("Au doigt"), tr("Date · Initiales")),
            icon = Icons.Rounded.Draw,
            screen = { vm -> SignPdfTool(vm) },
        ),
        GulpTool(
            id = WATERMARK,
            name = tr("Filigrane"),
            tagline = tr("Écris « Copie pour location » en travers d'une image ou d'un PDF avant de l'envoyer, pour qu'il ne serve qu'à ça."),
            tags = listOf(tr("Image · PDF"), tr("Texte + date"), tr("Hors ligne")),
            icon = Icons.Rounded.BrandingWatermark,
            screen = { vm -> WatermarkTool(vm) },
        ),
        GulpTool(
            id = IMAGE_RESIZER,
            name = tr("Redimensionneur"),
            tagline = tr("Réduis ou recadre plusieurs photos d'un coup : taille en pixels, poids maximum, carré ou 16:9, JPG ou WebP."),
            tags = listOf(tr("Lot de photos"), tr("Poids cible"), "1:1 · 4:5 · 16:9"),
            icon = ResizeIcon,
            screen = { vm -> ResizeTool(vm) },
        ),
        if (Edition.STORE) null else GulpTool(
            id = PHOTO_DUPLICATES,
            name = tr("Doublons photos"),
            tagline = tr("Repère les photos en double ou presque pareilles dans la galerie, garde la meilleure et libère de la place."),
            tags = listOf(tr("Galerie"), tr("Identiques · Ressemblantes"), tr("Hors ligne")),
            icon = Icons.Rounded.PhotoLibrary,
            screen = { vm -> PhotoDupTool(vm) },
        ),
        GulpTool(
            id = SLIDESHOW,
            name = tr("Diaporama"),
            tagline = tr("Transforme quelques photos en petite vidéo, avec transitions, effet Ken Burns et ta musique."),
            tags = listOf(tr("Photos → vidéo"), tr("Fondu · Zoom"), tr("Musique")),
            icon = Icons.Rounded.Slideshow,
            screen = { vm -> SlideshowTool(vm) },
        ),
        GulpTool(
            id = MY_LINK,
            name = tr("Mon lien WhatsApp"),
            tagline = tr("Ton lien wa.me et son QR code, avec un message prêt : à copier, partager ou imprimer."),
            tags = listOf("WhatsApp", tr("QR code"), tr("Carte à imprimer")),
            icon = Icons.Rounded.QrCode2,
            screen = { vm -> MyLinkTool(vm) },
        ),
        GulpTool(
            id = RENAMER,
            name = tr("Renommeur"),
            tagline = tr("Renomme plein de fichiers d'un coup avec un compteur, une date ou un texte remplacé, et vois le résultat avant."),
            tags = listOf(tr("Plusieurs fichiers"), tr("Date · Compteur"), tr("Annulable")),
            icon = RenameIcon,
            screen = { vm -> RenameTool(vm) },
        ),
        GulpTool(
            id = VAULT,
            name = tr("Coffre-fort"),
            tagline = tr("Cache tes photos et fichiers dans un coffre chiffré, ouvert par ton code ou ton empreinte."),
            tags = listOf(tr("Chiffré AES-256"), tr("Code · Empreinte"), tr("Hors ligne")),
            icon = Icons.Rounded.Lock,
            screen = { vm -> VaultTool(vm) },
        ),
        GulpTool(
            id = VOICE_RECORDER,
            name = tr("Enregistreur vocal"),
            tagline = tr("Enregistre un mémo d'un toucher, réécoute-le plus vite ou au bon moment, donne-lui un nom et partage-le."),
            tags = listOf(tr("Mémo audio"), tr("Pause · Vitesse"), tr("Partager")),
            icon = Icons.Rounded.Mic,
            screen = { vm -> RecorderTool(vm) },
        ),
        GulpTool(
            id = BILL_SPLIT,
            name = tr("Partage d'addition"),
            tagline = tr("Divise la note du resto entre amis : pourboire, parts différentes, commandes perso, et qui doit combien à qui."),
            tags = listOf(tr("Pourboire · Arrondi"), tr("Parts au choix"), tr("Récap texte")),
            icon = Icons.AutoMirrored.Rounded.ReceiptLong,
            screen = { vm -> BillTool(vm) },
        ),
        GulpTool(
            id = UNIT_CONVERTER,
            name = tr("Convertisseur d'unités"),
            tagline = tr("Kilomètres en miles, °C en °F, tasse de farine en grammes : tape un nombre, tout se convertit en direct."),
            tags = listOf(tr("9 grandeurs"), tr("Cuisine"), tr("Hors ligne")),
            icon = UnitsIcon,
            screen = { vm -> UnitsTool(vm) },
        ),
        GulpTool(
            id = LEVEL,
            name = tr("Niveau à bulle"),
            tagline = tr("Pose le téléphone sur une étagère ou contre un cadre : la bulle te dit si c'est bien droit, en degrés et en mm par mètre."),
            tags = listOf(tr("À plat · Tranche"), tr("Calibrage"), tr("Écran allumé")),
            icon = LevelIcon,
            screen = { vm -> LevelTool(vm) },
        ),
        GulpTool(
            id = TEXT_COUNTER,
            name = tr("Compteur de texte"),
            tagline = tr("Compte les mots, les caractères et le temps de lecture d'un texte, et change sa casse d'un toucher."),
            tags = listOf(tr("Mots · Caractères"), "SMS · X · Insta", tr("MAJ · min")),
            icon = Icons.Rounded.FormatSize,
            screen = { vm -> TextCountTool(vm) },
        ),
        GulpTool(
            id = PASSWORDS,
            name = tr("Mots de passe"),
            tagline = tr("Crée un mot de passe solide ou facile à retenir, vois sa force sur la jauge, ou teste le tien."),
            tags = listOf(tr("Aléatoire sûr"), tr("Texte · Phrase · PIN"), tr("Hors ligne")),
            icon = Icons.Rounded.Password,
            screen = { vm -> PasswordTool(vm) },
        ),
        GulpTool(
            id = VIDEO_SPEED,
            name = tr("Vitesse vidéo"),
            tagline = tr("Passe une vidéo au ralenti ou en accéléré, de ×0,25 à ×8, avec ou sans le son."),
            tags = listOf(tr("Ralenti · Accéléré"), tr("Voix naturelle"), tr("Hors ligne")),
            icon = Icons.Rounded.Speed,
            screen = { vm -> SpeedTool(vm) },
        ),
        GulpTool(
            id = RINGTONES,
            name = tr("Sonneries"),
            tagline = tr("Coupe le refrain d'une musique et fais-en ta sonnerie, ta notification ou ton réveil, réglé en un geste."),
            tags = listOf(tr("Sonnerie · Réveil"), tr("Refrain repéré"), tr("Fondu")),
            icon = Icons.Rounded.RingVolume,
            screen = { vm -> RingtoneTool(vm) },
        ),
        GulpTool(
            id = FRAME_GRAB,
            name = tr("Capture d'image"),
            tagline = tr("Fige l'instant parfait d'une vidéo, image par image, et garde-le en photo nette, en pleine qualité."),
            tags = listOf(tr("Vidéo → photo"), tr("Image par image"), tr("La plus nette")),
            icon = Icons.Rounded.CameraRoll,
            screen = { vm -> CaptureTool(vm) },
        ),
        GulpTool(
            id = PHOTO_BLUR,
            name = tr("Flouter une photo"),
            tagline = tr("Floute ou pixelise un visage, une plaque ou une adresse au doigt avant d'envoyer la photo."),
            tags = listOf(tr("Flou · Pixels · Noir"), tr("Visages trouvés"), tr("Hors ligne")),
            icon = Icons.Rounded.BlurOn,
            screen = { vm -> BlurTool(vm) },
        ),
        GulpTool(
            id = COLOR_PICKER,
            name = tr("Pipette"),
            tagline = tr("Touche une photo pour récupérer une couleur et son code, et sors toute la palette de l'image."),
            tags = listOf(tr("HEX · RVB · TSL"), tr("Palette auto"), tr("Hors ligne")),
            icon = Icons.Rounded.Colorize,
            screen = { vm -> ColorPickerTool(vm) },
        ),
        GulpTool(
            id = GIF_MAKER,
            name = tr("Créateur de GIF"),
            tagline = tr("Transforme un bout de vidéo ou quelques photos en GIF animé léger, en boomerang, au ralenti ou avec une légende."),
            tags = listOf(tr("Vidéo · Photos"), tr("Boomerang · Légende"), tr("Poids estimé")),
            icon = Icons.Rounded.Gif,
            screen = { vm -> GifTool(vm) },
        ),
        GulpTool(
            id = PDF_IMAGES,
            name = tr("PDF en images"),
            tagline = tr("Sors chaque page d'un PDF en image JPG ou PNG, ou récupère les images qu'il contient."),
            tags = listOf("PDF → JPG · PNG", tr("Pages choisies"), tr("Images d'origine")),
            icon = Icons.Rounded.Collections,
            screen = { vm -> PdfImagesTool(vm) },
        ),
        GulpTool(
            id = COLLAGE,
            name = tr("Collage photos"),
            tagline = tr("Assemble plusieurs photos en une seule, en grille, une grande et des petites ou en pêle-mêle, prête à envoyer."),
            tags = listOf(tr("2 à 9 photos"), tr("Grille · Pêle-mêle"), tr("Carré · Story")),
            icon = Icons.Rounded.AutoAwesomeMosaic,
            screen = { vm -> CollageTool(vm) },
        ),
        GulpTool(
            id = READ_ALOUD,
            name = tr("Lecture à voix haute"),
            tagline = tr("Colle un texte ou ouvre un PDF, un Word ou un livre : ton téléphone te le lit et l'enregistre en MP3."),
            tags = listOf(tr("Texte · PDF · EPUB"), tr("Mot à mot"), tr("Export MP3")),
            icon = Icons.Rounded.Headphones,
            screen = { vm -> ReadAloudTool(vm) },
        ),
        GulpTool(
            id = TIMER,
            name = tr("Minuteur et chrono"),
            tagline = tr("Lance plusieurs minuteurs avec un nom et un chronomètre avec des tours, qui sonnent même écran éteint."),
            tags = listOf(tr("Plusieurs minuteurs"), tr("Tours"), tr("Écran éteint")),
            icon = Icons.Rounded.Timer,
            screen = { vm -> TimerTool(vm) },
        ),
        if (Edition.STORE) null else GulpTool(
            id = YT_PLAYER,
            name = tr("Lecteur YouTube"),
            tagline = tr("Cherche et regarde des vidéos YouTube directement dans Gulp : qualité au choix, vitesse, plein écran et chapitres."),
            tags = listOf("YouTube", tr("Sans compte"), tr("Plein écran")),
            icon = Icons.Rounded.SmartDisplay,
            screen = { vm -> YouTubePlayerTool(vm) },
        ),
        GulpTool(
            id = REWIND,
            name = "Gulp Rewind",
            tagline = tr("Ton année en stories à partager : WhatsApp, TikTok, Instagram, Spotify, YouTube, Snapchat et Discord."),
            tags = listOf(tr("7 applis"), tr("Image ou vidéo"), tr("Prénoms masquables")),
            icon = Icons.Rounded.AutoAwesome,
            screen = { vm -> RewindTool(vm) },
        ),
        GulpTool(
            id = DOSSIER,
            name = tr("Mon dossier"),
            tagline = tr("Photographie, masque, marque et assemble tes papiers en un seul PDF prêt à envoyer."),
            tags = listOf(tr("Location · École · Emploi"), tr("Pas à pas"), tr("Hors ligne")),
            icon = Icons.Rounded.FolderCopy,
            screen = { vm -> DossierTool(vm) },
        ),
        GulpTool(
            id = CHAT_QUIZ,
            name = tr("Qui a écrit ça ?"),
            tagline = tr("Un quiz tiré de vos vrais messages : devine qui a écrit quoi, en se passant le téléphone."),
            tags = listOf(tr("Jeu à plusieurs"), tr("Vos messages"), tr("Hors ligne")),
            icon = Icons.Rounded.Quiz,
            screen = { vm -> QuizTool(vm) },
        ),
        GulpTool(
            id = WARRANTIES,
            name = tr("Tickets et garanties"),
            tagline = tr("Garde tes tickets de caisse et sois prévenu avant la fin de chaque garantie."),
            tags = listOf(tr("Photo du ticket"), tr("Rappel"), tr("Hors ligne")),
            icon = Icons.Rounded.Receipt,
            screen = { vm -> WarrantyTool(vm) },
        ),
        GulpTool(
            id = HISTORY,
            name = tr("Le ventre de Gulp"),
            tagline = tr("Tout ce que Gulp a produit, tous outils confondus : retrouve un fichier et refais pareil."),
            tags = listOf(tr("Recherche"), tr("Tous les outils"), tr("Refaire pareil")),
            icon = Icons.Rounded.History,
            screen = { vm -> HistoryTool(vm) },
        ),
        GulpTool(
            id = RECIPES,
            name = tr("Recettes"),
            tagline = tr("Enregistre tes enchaînements d'outils et rejoue-les d'un geste sur tes fichiers."),
            tags = listOf(tr("En chaîne"), tr("Plusieurs fichiers"), tr("Hors ligne")),
            icon = Icons.Rounded.Blender,
            screen = { vm -> RecipeTool(vm) },
        ),
        GulpTool(
            id = COURSE,
            name = tr("Mes cours en texte"),
            tagline = tr("Enregistre un cours, lis-le en texte découpé par moments et garde-le en PDF."),
            tags = listOf(tr("Micro ou fichier"), tr("Moments"), "PDF"),
            icon = Icons.Rounded.School,
            screen = { vm -> CourseTool(vm) },
        ),
        GulpTool(
            id = SHOP,
            name = tr("Gulp Boutique"),
            tagline = tr("Affiche, menu, lien WhatsApp et réponses prêtes pour ta boutique, à ses couleurs."),
            tags = listOf(tr("Affiche"), tr("Menu"), tr("QR code")),
            icon = Icons.Rounded.Storefront,
            screen = { vm -> ShopTool(vm) },
        ),
        GulpTool(
            id = CHESS,
            name = tr("Échecs"),
            tagline = tr("Une pendule blitz pour deux, un mémo animé pour placer et bouger les pièces, et qui prend les blancs."),
            tags = listOf(tr("Pendule blitz"), tr("Mémo"), tr("Tirage au sort")),
            icon = Icons.Rounded.Castle,
            screen = { vm -> ChessTool(vm) },
        ),
        GulpTool(
            id = DARTS,
            name = tr("Fléchettes"),
            tagline = tr("Compte les points d'une partie de 301, 501 ou 701 : touche la cible, Gulp fait la soustraction."),
            tags = listOf("301 · 501 · 701", tr("1 à 6 joueurs"), tr("Aide pour finir")),
            icon = Icons.Rounded.TrackChanges,
            screen = { vm -> DartsTool(vm) },
        ),
        GulpTool(
            id = WORDS,
            name = tr("Jeux de lettres"),
            tagline = tr("Vérifie qu'un mot existe et trouve ceux que tes lettres peuvent faire, avec leurs points."),
            tags = listOf(tr("Vérifier un mot"), tr("Lettre blanche"), tr("Hors ligne")),
            icon = Icons.Rounded.Spellcheck,
            screen = { vm -> WordsTool(vm) },
        ),
        GulpTool(
            id = SCORES,
            name = tr("Scores et dés"),
            tagline = tr("Note les points de n'importe quel jeu, lance des dés et tire au sort celui qui commence."),
            tags = listOf(tr("2 à 8 joueurs"), tr("6 dés"), tr("Qui commence ?")),
            icon = Icons.Rounded.Casino,
            screen = { vm -> ScoresTool(vm) },
        ),
        comingSoon(58),
    )

    val available: List<GulpTool> get() = tools.filter { it.available }
    val upcoming: List<GulpTool> get() = tools.filterNot { it.available }

    /** The openable tool with this [id], or null (unknown id, or a tool that is not out yet). */
    fun find(id: String?): GulpTool? = tools.firstOrNull { it.id == id && it.available }
}
