package com.powermaxv2.ytdownloader.ui

import android.app.Activity
import android.content.res.AssetManager
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Language
import androidx.compose.material3.Icon
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.style.TextAlign
import com.powermaxv2.ytdownloader.core.AppIcon
import com.powermaxv2.ytdownloader.core.Edition
import com.powermaxv2.ytdownloader.core.Look
import com.powermaxv2.ytdownloader.core.Settings
import com.powermaxv2.ytdownloader.core.Skin
import com.powermaxv2.ytdownloader.core.i18n.Language
import com.powermaxv2.ytdownloader.core.i18n.LanguageSwitch
import com.powermaxv2.ytdownloader.core.i18n.tr
import com.powermaxv2.ytdownloader.ui.brand.GulpMarkStatic
import com.powermaxv2.ytdownloader.ui.brand.GulpMark
import com.powermaxv2.ytdownloader.ui.brand.gulpStyleOf
import com.powermaxv2.ytdownloader.ui.simple.SimpleSetup
import com.powermaxv2.ytdownloader.ui.skin.LocalTokens
import com.powermaxv2.ytdownloader.ui.skin.tokensFor
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.SystemUpdate
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.powermaxv2.ytdownloader.BuildConfig
import com.powermaxv2.ytdownloader.core.AudioFormat
import com.powermaxv2.ytdownloader.core.Fmt
import com.powermaxv2.ytdownloader.core.MediaExporter
import com.powermaxv2.ytdownloader.core.VideoContainer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Composable
fun SettingsScreen(vm: MainViewModel, contentPadding: PaddingValues) {
    val settings by vm.prefs.settings.collectAsStateWithLifecycle()
    LaunchedEffect(Unit) { vm.refreshCacheSize() }

    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(contentPadding)
            .padding(horizontal = 18.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 4.dp, bottom = 4.dp)) {
            ScreenTitle(tr("Réglages"), null, Modifier.weight(1f))
            IconCircleButton(Icons.Rounded.Close, contentDescription = tr("Fermer"), onClick = vm::closeSettings)
        }
        UpdateBanner(vm)

        val context = LocalContext.current
        SettingsInterfaceSection(settings) { next ->
            vm.prefs.update { next }
            AppIcon.apply(context, next)
        }

        val activity = context as? Activity
        SettingsLanguageSection(remember { LanguageSwitch.chosen(context) }) { language ->
            when {
                activity == null -> Unit
                // The process stops: the downloads would too.
                !Edition.STORE && vm.downloads.jobs.value.any { it.isActive } -> vm.toast(tr("Un téléchargement est en cours : change de langue quand il sera fini."), success = false)
                else -> LanguageSwitch.choose(activity, language)
            }
        }

        if (!Edition.STORE) DownloadSettings(vm, settings)

        GroupTitle(tr("Application"), 3)
        ListCard(3) {
            if (!Edition.STORE) {
                SwitchRow(tr("Notification à la fin"), null, settings.notify) { v -> vm.prefs.update { it.copy(notify = v) } }
                RowDivider()
            }
            SwitchRow(tr("Vibrations"), tr("Petit retour quand vous touchez un bouton"), settings.haptics) { v -> vm.prefs.update { it.copy(haptics = v) } }
            RowDivider()
            SwitchRow(tr("Animation au lancement"), tr("Logo Gulp à l'ouverture (touchez l'écran pour la passer)"), settings.launchIntro) { v ->
                vm.prefs.update { it.copy(launchIntro = v) }
            }
        }

        if (!Edition.STORE) UpdateSettings(vm, settings)

        GroupTitle(tr("Où sont les fichiers"), 6)
        ListCard(6) {
            ValueRow(tr("Vidéos"), tr("Films › {0}", MediaExporter.FOLDER), Icons.Rounded.Movie)
            RowDivider()
            ValueRow(tr("Musique"), tr("Musique › {0}", MediaExporter.FOLDER), Icons.Rounded.MusicNote)
            RowDivider()
            ValueRow(tr("Photos"), tr("Images › {0}", MediaExporter.FOLDER), Icons.Rounded.Image)
            RowDivider()
            ValueRow("Documents & ZIP", tr("Téléchargements › {0}", MediaExporter.FOLDER), Icons.Rounded.Description)
            RowDivider()
            val cacheLabel = when (val b = vm.cacheBytes) {
                null -> "…"
                0L -> tr("Vide")
                else -> Fmt.bytes(b.toDouble())
            }
            ValueRow(tr("Cache temporaire"), cacheLabel)
            RowDivider()
            ActionArea(
                button = {
                    TonalButton(
                        tr("Vider le cache temporaire"),
                        Icons.Rounded.DeleteOutline,
                        Modifier.fillMaxWidth(),
                        enabled = (vm.cacheBytes ?: 0L) > 0L,
                        loading = vm.clearingCache,
                    ) { vm.clearCache() }
                },
                message = null,
                hint = tr("Supprime les fichiers de travail et miniatures temporaires ; le Coffre-fort, vos mémos et vos réglages ne sont jamais touchés."),
            )
        }

        if (Edition.STORE) StoreAbout() else FullAbout()
        Spacer(Modifier.height(8.dp))
    }
}

/** What the downloader writes, and how. */
@Composable
private fun DownloadSettings(vm: MainViewModel, settings: Settings) {
    GroupTitle(tr("Formats par défaut"), 1)
    ListCard(1) {
        ChoiceRow(Icons.Rounded.Movie, tr("Vidéo"), settings.container.subtitle) {
            ChoiceChips(VideoContainer.entries, settings.container, { it.title }, { c -> vm.prefs.update { it.copy(container = c) } })
        }
        RowDivider()
        ChoiceRow(Icons.Rounded.MusicNote, tr("Audio"), settings.audioFormat.subtitle) {
            ChoiceChips(AudioFormat.entries, settings.audioFormat, { it.title }, { f -> vm.prefs.update { it.copy(audioFormat = f) } })
        }
    }

    GroupTitle(tr("Fichiers téléchargés"), 2)
    ListCard(2) {
        SwitchRow(tr("Miniature dans le fichier"), tr("Pochette visible dans la Galerie et les lecteurs"), settings.embedThumbnail) { v ->
            vm.prefs.update { it.copy(embedThumbnail = v) }
        }
        RowDivider()
        SwitchRow(tr("Titre, artiste et date"), tr("Lus par les apps de musique et de vidéo"), settings.embedMetadata) { v ->
            vm.prefs.update { it.copy(embedMetadata = v) }
        }
        RowDivider()
        SwitchRow(tr("Chapitres YouTube"), null, settings.embedChapters) { v -> vm.prefs.update { it.copy(embedChapters = v) } }
        RowDivider()
        SwitchRow(tr("Sous-titres intégrés"), tr("Quand la vidéo en propose"), settings.subtitles) { v -> vm.prefs.update { it.copy(subtitles = v) } }
        AnimatedVisibility(
            visible = settings.subtitles,
            enter = expandVertically() + fadeIn(),
            exit = shrinkVertically() + fadeOut(),
        ) {
            Row(
                Modifier
                    .padding(start = 16.dp, end = 16.dp, bottom = 14.dp)
                    .fillMaxWidth()
                    .panel(RoundedCornerShape(14.dp), Palette.Surface2)
                    .padding(horizontal = 14.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(tr("Langues"), color = Palette.TextSecondary, fontSize = 14.sp)
                Spacer(Modifier.width(12.dp))
                BasicTextField(
                    value = settings.subtitleLangs,
                    onValueChange = { v -> vm.prefs.update { it.copy(subtitleLangs = v.take(40)) } },
                    singleLine = true,
                    textStyle = TextStyle(color = Palette.TextPrimary, fontSize = 15.sp, fontFamily = LocalTokens.current.body),
                    cursorBrush = SolidColor(LocalAccent.current.start),
                    modifier = Modifier.weight(1f),
                )
            }
        }
    }
}

/** The updates of yt-dlp, and of Gulp itself. */
@Composable
private fun UpdateSettings(vm: MainViewModel, settings: Settings) {
    val version by vm.engine.version.collectAsStateWithLifecycle()
    val updating by vm.engine.updating.collectAsStateWithLifecycle()
    val checking by vm.updater.checking.collectAsStateWithLifecycle()
    GroupTitle(tr("Moteur yt-dlp"), 4)
    ListCard(4) {
        ValueRow(tr("Version installée"), version ?: "…")
        RowDivider()
        SwitchRow(tr("Mise à jour automatique"), tr("Toutes les 12 h, fichier vérifié avant l'installation"), settings.autoUpdateYtDlp) { v ->
            vm.prefs.update { it.copy(autoUpdateYtDlp = v) }
        }
        RowDivider()
        ActionArea(
            button = { TonalButton(tr("Mettre à jour yt-dlp"), Icons.Rounded.SystemUpdate, Modifier.fillMaxWidth(), loading = updating) { vm.updateYtDlp() } },
            message = vm.updateMessage,
            hint = tr("En cas d'erreur soudaine (403, « not a bot »…), mettez yt-dlp à jour : les sites changent souvent."),
        )
    }

    GroupTitle(tr("Mises à jour de l'app"), 5)
    ListCard(5) {
        ValueRow(tr("Version installée"), BuildConfig.VERSION_NAME)
        RowDivider()
        SwitchRow(tr("Chercher les nouvelles versions"), tr("Une notification quand une version sort"), settings.autoCheckAppUpdates, vm::setAutoCheckAppUpdates)
        RowDivider()
        ActionArea(
            button = { TonalButton(tr("Rechercher une mise à jour"), Icons.Rounded.Refresh, Modifier.fillMaxWidth(), loading = checking) { vm.checkAppUpdate() } },
            message = vm.appUpdateMessage,
            hint = tr("Les versions viennent du projet GitHub de l'app ; chaque fichier est vérifié (empreinte et signature) avant l'installation."),
        )
    }
}

@Composable
private fun FullAbout() {
    GroupTitle(tr("Sécurité"), 7)
    ListCard(7) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            listOf(
                tr("Aucune connexion à un compte (Instagram ou autre) : l'app ne lit que les contenus publics."),
                tr("yt-dlp vient de sa page GitHub officielle et doit correspondre à l'empreinte SHA-256 publiée."),
                tr("Contrôle à chaque lancement : un yt-dlp modifié est supprimé et remplacé par l'original."),
                tr("yt-dlp isolé : aucun fichier de configuration ni plugin externe."),
                tr("Seuls les liens https:// sont acceptés ; rien n'est envoyé ailleurs qu'au site du lien."),
                tr("Une mise à jour de l'app est refusée si son empreinte ou sa signature ne correspond pas."),
            ).forEach { Bullet(it) }
        }
    }

    GroupTitle(tr("À propos"), 8)
    ListCard(8) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(tr("Gulp {0} pour Android", BuildConfig.VERSION_NAME), color = Palette.TextPrimary, fontSize = 15.sp)
            Text(
                tr("Téléchargez uniquement des contenus dont vous détenez les droits ou dont le téléchargement est autorisé, " +
                    "et respectez les conditions d'utilisation de YouTube, d'Instagram et des autres sites."),
                color = Palette.TextTertiary,
                fontSize = 12.5.sp,
                lineHeight = 17.sp,
            )
        }
    }
}

/** Google Play edition: what leaves the phone, the version, and the licences of the parts made by others. */
@Composable
internal fun StoreAbout() {
    GroupTitle(tr("Vie privée"), 7)
    ListCard(7) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            listOf(
                tr("Tes fichiers sont traités sur ton téléphone : ils ne sont envoyés nulle part."),
                tr("Pas de compte, pas de publicité, pas de mesure d'audience."),
                tr("Une seule chose se télécharge, si tu la demandes : le modèle qui écrit les vocaux et les cours."),
            ).forEach { Bullet(it) }
        }
    }

    GroupTitle(tr("À propos"), 8)
    ListCard(8) {
        val context = LocalContext.current
        var open by rememberSaveable { mutableStateOf(false) }
        ValueRow(tr("Version installée"), BuildConfig.VERSION_NAME)
        RowDivider()
        ActionArea(
            button = {
                TonalButton(if (open) tr("Cacher les licences") else tr("Licences des composants"), Icons.Rounded.Description, Modifier.fillMaxWidth()) { open = !open }
            },
            message = null,
            hint = tr("Gulp utilise des logiciels libres, dont FFmpeg sous licence LGPL."),
        )
        AnimatedVisibility(visible = open, enter = expandVertically() + fadeIn(), exit = shrinkVertically() + fadeOut()) {
            val notices by produceState(emptyList<String>()) {
                value = withContext(Dispatchers.IO) { runCatching { StoreNotices.read(context.assets) }.getOrDefault(emptyList()) }
            }
            // The full texts are long: a list of its own, that only draws the paragraphs on screen.
            LazyColumn(
                Modifier
                    .padding(horizontal = 16.dp)
                    .padding(bottom = 16.dp)
                    .fillMaxWidth()
                    .heightIn(max = 420.dp)
                    .panel(RoundedCornerShape(14.dp), Palette.Surface2),
                contentPadding = PaddingValues(14.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                items(notices) { Text(it, color = Palette.TextSecondary, fontSize = 12.sp, lineHeight = 16.sp) }
            }
        }
    }
}

/** The licences shown in the Google Play edition (src/play/assets/licences). */
internal object StoreNotices {
    private const val FOLDER = "licences"

    /** The notice first, then the full text of each licence, cut in paragraphs. */
    fun read(assets: AssetManager): List<String> = assets.list(FOLDER).orEmpty().sorted()
        .flatMap { name -> assets.open("$FOLDER/$name").bufferedReader().use { it.readText() }.split(Regex("\n\\s*\n")) }
        .map { paragraph -> paragraph.lines().joinToString("\n") { it.trim() }.trim() }
        .filter { it.isNotEmpty() }
}

@Composable
private fun GroupTitle(text: String, index: Int) {
    Text(
        text,
        color = Palette.TextSecondary,
        fontSize = 13.sp,
        fontWeight = FontWeight.Medium,
        modifier = Modifier
            .padding(start = 6.dp, top = 8.dp)
            .staggeredEntrance(index),
    )
}

@Composable
private fun ListCard(index: Int, content: @Composable ColumnScope.() -> Unit) {
    Column(
        Modifier
            .fillMaxWidth()
            .staggeredEntrance(index)
            .panel(RoundedCornerShape(22.dp)),
        content = content,
    )
}

@Composable
private fun RowDivider() {
    Box(
        Modifier
            .padding(start = 16.dp)
            .fillMaxWidth()
            .height(1.dp)
            .background(Palette.Stroke),
    )
}

@Composable
private fun SwitchRow(title: String, subtitle: String?, checked: Boolean, onChange: (Boolean) -> Unit) {
    val accent = LocalAccent.current
    Row(
        Modifier
            .fillMaxWidth()
            .clickable { onChange(!checked) }
            .padding(horizontal = 16.dp, vertical = 13.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, color = Palette.TextPrimary, fontSize = 15.sp)
            subtitle?.let { Text(it, color = Palette.TextTertiary, fontSize = 12.5.sp, lineHeight = 16.sp) }
        }
        Spacer(Modifier.width(12.dp))
        Switch(
            checked = checked,
            onCheckedChange = onChange,
            colors = SwitchDefaults.colors(
                checkedThumbColor = Palette.OnAccent,
                checkedTrackColor = accent.start,
                checkedBorderColor = accent.start,
                uncheckedThumbColor = Palette.TextSecondary,
                uncheckedTrackColor = Palette.TextPrimary.copy(alpha = 0.06f),
                uncheckedBorderColor = Palette.TextPrimary.copy(alpha = 0.18f),
            ),
        )
    }
}

@Composable
private fun ValueRow(title: String, value: String, icon: ImageVector? = null) {
    Row(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = if (icon != null) 11.dp else 15.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        icon?.let {
            IconBadge(it, size = 34.dp)
            Spacer(Modifier.width(12.dp))
        }
        Text(title, color = Palette.TextPrimary, fontSize = 15.sp, modifier = Modifier.weight(1f))
        Spacer(Modifier.width(12.dp))
        Text(value, color = Palette.TextSecondary, fontSize = 14.sp, maxLines = 1)
    }
}

@Composable
private fun ChoiceRow(icon: ImageVector, title: String, subtitle: String, content: @Composable () -> Unit) {
    Column(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconBadge(icon, size = 34.dp)
            Spacer(Modifier.width(12.dp))
            Column {
                Text(title, color = Palette.TextPrimary, fontSize = 15.sp)
                Text(subtitle, color = Palette.TextTertiary, fontSize = 12.5.sp, lineHeight = 16.sp)
            }
        }
        content()
    }
}

/** Button of a list card, with the result of the action under it and a short explanation. */
@Composable
private fun ActionArea(button: @Composable () -> Unit, message: String?, hint: String) {
    Column(
        Modifier
            .fillMaxWidth()
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        button()
        AnimatedVisibility(visible = message != null, enter = expandVertically() + fadeIn(), exit = shrinkVertically() + fadeOut()) {
            Text(message ?: "", color = Palette.TextPrimary, fontSize = 13.sp, lineHeight = 18.sp)
        }
        Text(hint, color = Palette.TextTertiary, fontSize = 12.5.sp, lineHeight = 17.sp)
    }
}

@Composable
private fun Bullet(text: String) {
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Box(
            Modifier
                .padding(top = 7.dp)
                .size(6.dp)
                .clip(CircleShape)
                .background(LocalAccent.current.start),
        )
        Text(text, color = Palette.TextSecondary, fontSize = 13.sp, lineHeight = 18.sp, modifier = Modifier.weight(1f))
    }
}

// MARK: - Interface (skins)

/** "Interface" group of the settings: the looks, the matching icon and the big buttons (stateless, also used by the screenshot tests). */
@Composable
internal fun SettingsInterfaceSection(settings: Settings, onChange: (Settings) -> Unit) {
    GroupTitle(tr("Interface"), 0)
    LookPicker(settings.look) { onChange(settings.copy(look = it)) }
    if (settings.look.hasIcon || settings.matchIcon) {
        ListCard(0) {
            SwitchRow(tr("Icône assortie"), tr("Sur l'écran d'accueil du téléphone, en quelques secondes. Un raccourci déjà posé peut être à remettre."), settings.matchIcon) { onChange(settings.copy(matchIcon = it)) }
        }
    }
    if (settings.look == Look.SIMPLE) SimpleSetup(settings, onChange)
}

/** "Langue": the phone's by default (stateless, also used by the screenshot tests). */
@Composable
internal fun SettingsLanguageSection(chosen: Language?, onChoose: (Language?) -> Unit) {
    GroupTitle(tr("Langue"), 1)
    ListCard(1) {
        ChoiceRow(Icons.Rounded.Language, tr("Langue de Gulp"), tr("Gulp redémarre pour changer de langue. Tes fichiers et tes réglages restent là.")) {
            ChoiceChips(listOf(null) + Language.entries, chosen, { it?.label ?: tr("Celle du téléphone") }, onChoose)
        }
    }
}

/** The looks three by three, each drawn as a miniature of itself. */
@Composable
private fun LookPicker(current: Look, onSelect: (Look) -> Unit) {
    Column(Modifier.fillMaxWidth().staggeredEntrance(0), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Look.entries.chunked(3).forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                row.forEach { look -> LookOption(look, look == current, Modifier.weight(1f)) { onSelect(look) } }
                repeat(3 - row.size) { Spacer(Modifier.weight(1f)) }
            }
        }
    }
}

@Composable
private fun LookOption(look: Look, selected: Boolean, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val accent = LocalAccent.current
    val view = LocalView.current
    val haptics = LocalHaptics.current
    val scale by animateFloatAsState(if (selected) 1f else 0.95f, spring(dampingRatio = 0.5f, stiffness = 400f), label = "skinScale")
    val outline by animateColorAsState(if (selected) accent.start else Palette.Stroke, tween(250), label = "skinOutline")
    val outlineWidth by animateDpAsState(if (selected) 2.dp else 1.dp, tween(250), label = "skinOutlineWidth")
    val check by animateFloatAsState(if (selected) 1f else 0f, spring(dampingRatio = 0.5f, stiffness = 500f), label = "skinCheck")
    val shape = RoundedCornerShape(18.dp)
    Column(
        modifier.graphicsLayer {
            scaleX = scale
            scaleY = scale
        },
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            Modifier
                .fillMaxWidth()
                .height(110.dp)
                .clip(shape)
                .clickable {
                    view.tick(haptics)
                    onClick()
                }
                .border(outlineWidth, outline, shape),
        ) {
            LookPreview(look, selected, Modifier.fillMaxSize())
            Box(
                Modifier
                    .align(Alignment.TopEnd)
                    .padding(6.dp)
                    .size(20.dp)
                    .graphicsLayer {
                        scaleX = check
                        scaleY = check
                        alpha = check.coerceIn(0f, 1f)
                    }
                    .clip(CircleShape)
                    .background(accent.start),
                contentAlignment = Alignment.Center,
            ) {
                Icon(Icons.Rounded.Check, contentDescription = null, tint = Palette.OnAccent, modifier = Modifier.size(14.dp))
            }
        }
        Spacer(Modifier.height(8.dp))
        Text(
            look.title,
            color = if (selected) Palette.TextPrimary else Palette.TextSecondary,
            fontSize = 14.sp,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
            maxLines = 1,
        )
        Text(
            look.subtitle,
            color = Palette.TextTertiary,
            fontSize = 11.sp,
            lineHeight = 14.sp,
            textAlign = TextAlign.Center,
            maxLines = 2,
        )
    }
}

/**
 * Miniature of a look with its own colours and fonts: the Gulp mark as it draws it (swallowing its own way while
 * [playing]), a title, a card and a button in its YouTube accent.
 */
@Composable
private fun LookPreview(look: Look, playing: Boolean, modifier: Modifier = Modifier) {
    val tokens = tokensFor(look)
    val accent = tokens.youtubeAccent
    val cardShape = RoundedCornerShape(minOf(tokens.cardRadius, 10.dp))
    val markStyle = gulpStyleOf(look, accent.start)
    // One weight only in these fonts: asking for a bolder one would fake it.
    val single = look == Look.TERMINAL || look == Look.NOTEBOOK || look == Look.NEON
    val glow = accent.start.copy(alpha = 0.3f)
    Column(
        modifier
            .background(tokens.background)
            .drawBehind {
                // Gulp, Néon: the glow of their background.
                if (look.skin == Skin.CLASSIC) {
                    drawRect(Brush.radialGradient(listOf(glow, Color.Transparent), Offset(size.width * 0.3f, 0f), size.width))
                }
            }
            .padding(10.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
            if (playing) GulpMark(24.dp, style = markStyle) else GulpMarkStatic(24.dp, style = markStyle)
            Text(
                when (look) {
                    Look.TERMINAL -> "YT_"
                    Look.SIMPLE -> tr("Oui")
                    else -> "Aa"
                },
                color = tokens.textPrimary,
                fontSize = 18.sp,
                lineHeight = 20.sp,
                fontFamily = tokens.display,
                fontWeight = if (single) FontWeight.Normal else FontWeight.ExtraBold,
                maxLines = 1,
            )
        }
        Column(
            Modifier
                .fillMaxWidth()
                .height(34.dp)
                .clip(cardShape)
                .background(tokens.surface)
                .border(1.dp, tokens.stroke, cardShape)
                .padding(horizontal = 7.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(5.dp),
        ) {
            Box(
                Modifier
                    .fillMaxWidth(0.8f)
                    .height(5.dp)
                    .clip(RoundedCornerShape(minOf(tokens.chipRadius, 3.dp)))
                    .background(tokens.textPrimary.copy(alpha = 0.75f)),
            )
            Box(
                Modifier
                    .fillMaxWidth(0.5f)
                    .height(5.dp)
                    .clip(RoundedCornerShape(minOf(tokens.chipRadius, 3.dp)))
                    .background(tokens.textTertiary),
            )
        }
        Box(
            Modifier
                .fillMaxWidth()
                .height(16.dp)
                .clip(RoundedCornerShape(minOf(tokens.buttonRadius, 8.dp)))
                .background(accent.horizontal()),
        )
    }
}
