package com.powermaxv2.ytdownloader.ui.tools.scan

import android.graphics.Bitmap
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.DeleteForever
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.OpenInNew
import androidx.compose.material.icons.rounded.PictureAsPdf
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.TextFields
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.powermaxv2.ytdownloader.core.Skin
import com.powermaxv2.ytdownloader.core.i18n.Lang
import com.powermaxv2.ytdownloader.core.i18n.tr
import com.powermaxv2.ytdownloader.core.scan.IndexedScan
import com.powermaxv2.ytdownloader.core.scan.OpenText
import com.powermaxv2.ytdownloader.core.scan.ReadPage
import com.powermaxv2.ytdownloader.core.scan.ReadResult
import com.powermaxv2.ytdownloader.core.scan.Reading
import com.powermaxv2.ytdownloader.core.scan.ScanHit
import com.powermaxv2.ytdownloader.core.scan.ScanLibrary
import com.powermaxv2.ytdownloader.core.scan.ScanSearch
import com.powermaxv2.ytdownloader.core.scan.ScanTextState
import com.powermaxv2.ytdownloader.core.scan.ScannerTab
import com.powermaxv2.ytdownloader.ui.LocalAccent
import com.powermaxv2.ytdownloader.ui.Palette
import com.powermaxv2.ytdownloader.ui.bounceClick
import com.powermaxv2.ytdownloader.ui.skin.LocalSkin
import com.powermaxv2.ytdownloader.ui.skin.LocalTokens
import com.powermaxv2.ytdownloader.ui.staggeredEntrance
import com.powermaxv2.ytdownloader.ui.tools.ToolErrorCard
import com.powermaxv2.ytdownloader.ui.tools.compress.Hint
import com.powermaxv2.ytdownloader.ui.tools.compress.SwitchRow
import com.powermaxv2.ytdownloader.ui.tools.convert.BlockLabel
import com.powermaxv2.ytdownloader.ui.tools.convert.MainButton
import com.powermaxv2.ytdownloader.ui.tools.convert.OptionChips
import com.powermaxv2.ytdownloader.ui.tools.convert.SideButton
import com.powermaxv2.ytdownloader.ui.tools.convert.toolCard
import com.powermaxv2.ytdownloader.ui.tools.dossier.LineField
import com.powermaxv2.ytdownloader.ui.tools.dossier.SquareButton
import java.text.DateFormat
import java.util.Date
import kotlinx.coroutines.delay

// "Scans qui se cherchent": the reading of a scan just saved, its text, and "Mes scans" with its search.

/** What the text side of the Scanner can ask for (nothing by default: screenshot tests). */
data class ScanTextActions(
    val onTab: (ScannerTab) -> Unit = {},
    val onAuto: (Boolean) -> Unit = {},
    val onRead: () -> Unit = {},
    val onStop: () -> Unit = {},
    val onShowResult: () -> Unit = {},
    val onOpenScan: (String, Int) -> Unit = { _, _ -> },
    val onPage: (Int) -> Unit = {},
    val onClose: () -> Unit = {},
    val onQuery: (String) -> Unit = {},
    val onOpenPdf: (IndexedScan) -> Unit = {},
    val onForget: (String) -> Unit = {},
    val onForgetAll: () -> Unit = {},
    val onCopy: (String) -> Unit = {},
    val onShareText: (String) -> Unit = {},
)

@Composable
internal fun ScanTabs(tab: ScannerTab, onTab: (ScannerTab) -> Unit) = OptionChips(ScannerTab.entries, tab, { it.label }, onTab)

// MARK: - Under the saved PDF

/** Offers to read the words, shows the reading, then what was found. */
@Composable
internal fun ReadCard(state: ScanTextState, thumbs: Map<Long, Bitmap>, actions: ScanTextActions) {
    val reading = state.reading
    val result = state.result
    state.error?.let { ToolErrorCard(it, title = tr("Texte non lu")) }
    Column(Modifier.fillMaxWidth().staggeredEntrance(1, baseDelay = 200).toolCard().padding(16.dp)) {
        when {
            reading != null -> ReadingView(reading, thumbs, actions.onStop)
            result != null -> ResultView(result, thumbs, actions)
            else -> {
                BlockLabel(tr("Retrouver ce scan par un mot"))
                Spacer(Modifier.height(6.dp))
                Text(
                    tr("Gulp lit les mots de la page : tu peux les copier, et chercher ce scan plus tard dans « Mes scans ». Tout reste sur le téléphone."),
                    color = Palette.TextSecondary,
                    fontSize = 13.5.sp,
                    lineHeight = 19.sp,
                )
                Spacer(Modifier.height(12.dp))
                SideButton(if (state.error == null) tr("Lire le texte") else tr("Réessayer"), Icons.Rounded.TextFields, Modifier.fillMaxWidth(), onClick = actions.onRead)
                Spacer(Modifier.height(10.dp))
                SwitchRow(tr("Lire chaque nouveau scan"), tr("Sans avoir à le demander"), state.auto, actions.onAuto)
            }
        }
    }
}

@Composable
private fun ReadingView(reading: Reading, thumbs: Map<Long, Bitmap>, onStop: () -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        ScannedPage(thumbs[reading.pageIds.getOrNull(reading.index)], last = null, beam = true, Modifier.width(92.dp))
        Spacer(Modifier.width(16.dp))
        Column(Modifier.weight(1f)) {
            val count = reading.pageIds.size
            Text(if (count > 1) tr("Lecture de la page {0} sur {1}", reading.index + 1, count) else tr("Lecture de la page"), color = Palette.TextPrimary, fontSize = 16.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(10.dp))
            ThinBar(reading.progress)
            // The words come out one page after the other.
            reading.last?.text?.text?.takeIf { it.isNotBlank() }?.let {
                Spacer(Modifier.height(10.dp))
                Text(tr("« {0}… »", it.replace('\n', ' ').take(90)), color = Palette.TextSecondary, fontSize = 12.5.sp, lineHeight = 17.sp, maxLines = 3, overflow = TextOverflow.Ellipsis)
            }
        }
    }
    Spacer(Modifier.height(12.dp))
    SideButton(tr("Arrêter"), null, Modifier.fillMaxWidth(), onClick = onStop)
}

@Composable
private fun ThinBar(progress: Float) {
    val accent = LocalAccent.current.start
    val track = Palette.TextPrimary.copy(alpha = 0.08f)
    val shown = animateFloatAsState(progress.coerceIn(0f, 1f), tween(350), label = "readBar")
    Canvas(Modifier.fillMaxWidth().height(8.dp)) {
        val r = CornerRadius(size.height / 2)
        drawRoundRect(track, cornerRadius = r)
        drawRoundRect(accent, size = Size(size.width * shown.value, size.height), cornerRadius = r)
    }
}

@Composable
private fun ResultView(result: ReadResult, thumbs: Map<Long, Bitmap>, actions: ScanTextActions) {
    if (result.words == 0) {
        BlockLabel(tr("Aucun mot trouvé"))
        Spacer(Modifier.height(6.dp))
        Text(
            tr("Gulp lit les textes imprimés. L'écriture à la main et les photos floues lui échappent souvent."),
            color = Palette.TextSecondary,
            fontSize = 13.5.sp,
            lineHeight = 19.sp,
        )
        return
    }
    val best = result.pages.maxBy { it.text.words.size }
    Row(
        Modifier.fillMaxWidth().bounceClick(pressedScale = 0.98f, onClick = actions.onShowResult).semantics(mergeDescendants = true) { role = Role.Button },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        ScannedPage(thumbs[best.pageId], best, beam = false, Modifier.width(92.dp))
        Spacer(Modifier.width(16.dp))
        Column(Modifier.weight(1f)) {
            Text(if (result.words > 1) tr("{0} mots lus", result.words) else tr("1 mot lu"), color = Palette.TextPrimary, fontSize = 20.sp, fontWeight = FontWeight.ExtraBold, fontFamily = LocalTokens.current.display)
            Spacer(Modifier.height(4.dp))
            val where = listOfNotNull(
                tr("Tu peux les chercher dans « Mes scans »").takeIf { result.kept },
                tr("les sélectionner dans le PDF").takeIf { result.inPdf },
            ).joinToString(tr(" et "))
            if (where.isNotEmpty()) Text("$where.".replaceFirstChar(Char::uppercase), color = Palette.TextSecondary, fontSize = 13.sp, lineHeight = 18.sp)
            if (result.failed > 0) Text(if (result.failed > 1) tr("{0} pages n'ont pas pu être lues.", result.failed) else tr("Une page n'a pas pu être lue."), color = Palette.Danger, fontSize = 13.sp)
        }
    }
    Spacer(Modifier.height(12.dp))
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        SideButton(tr("Voir le texte"), Icons.Rounded.TextFields, Modifier.weight(1f), onClick = actions.onShowResult)
        SideButton(tr("Copier"), Icons.Rounded.ContentCopy, Modifier.weight(1f)) {
            actions.onCopy(result.pages.map { it.text.text }.filter { it.isNotBlank() }.joinToString("\n\n"))
        }
    }
}

/** A page, with a beam going over it while it is read, or the words of [last] lighting up from top to bottom. */
@Composable
private fun ScannedPage(picture: Bitmap?, last: ReadPage?, beam: Boolean, modifier: Modifier) {
    val accent = LocalAccent.current.start
    val image = remember(picture) { picture?.asImageBitmap() }
    val sweep = if (beam) {
        rememberInfiniteTransition(label = "beam").animateFloat(0f, 1f, infiniteRepeatable(tween(1500, easing = LinearEasing), RepeatMode.Reverse), label = "beamY")
    } else {
        null
    }
    var lit by remember(last) { mutableStateOf(false) }
    LaunchedEffect(last) { lit = true }
    val reveal = animateFloatAsState(if (lit) 1.2f else 0f, tween(1100, delayMillis = 200, easing = LinearEasing), label = "words")
    Box(
        modifier
            .aspectRatio(if (picture == null) 0.75f else picture.width.toFloat() / picture.height)
            .clip(RoundedCornerShape(if (LocalSkin.current == Skin.TERMINAL) 0.dp else 8.dp))
            .background(Color.White),
    ) {
        if (image != null) Image(image, contentDescription = null, contentScale = ContentScale.FillBounds, modifier = Modifier.matchParentSize())
        Canvas(Modifier.matchParentSize()) {
            last?.text?.words?.forEach { w ->
                val a = ((reveal.value - w.top) * 6f).coerceIn(0f, 1f)
                if (a > 0f) {
                    drawRoundRect(
                        accent.copy(alpha = 0.32f * a),
                        Offset(w.left * size.width, w.top * size.height),
                        Size((w.right - w.left) * size.width, (w.bottom - w.top) * size.height),
                        CornerRadius(1.5.dp.toPx()),
                    )
                }
            }
            if (sweep != null) {
                val y = sweep.value * size.height
                val glow = 16.dp.toPx()
                drawRect(Brush.verticalGradient(listOf(Color.Transparent, accent.copy(alpha = 0.45f), Color.Transparent), y - glow, y + glow), Offset(0f, y - glow), Size(size.width, glow * 2))
                drawLine(accent, Offset(0f, y), Offset(size.width, y), 2.dp.toPx())
            }
        }
    }
}

// MARK: - The text

@Composable
internal fun TextView(open: OpenText, thumbs: Map<Long, Bitmap>, actions: ScanTextActions) {
    val page = open.pages.getOrNull(open.page).orEmpty()
    Row(verticalAlignment = Alignment.CenterVertically) {
        SquareButton(Icons.AutoMirrored.Rounded.ArrowBack, tr("Fermer le texte"), onClick = actions.onClose)
        Spacer(Modifier.width(12.dp))
        Text(open.name, color = Palette.TextPrimary, fontSize = 16.sp, fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
    }
    if (open.pages.size > 1) OptionChips(open.pages.indices.toList(), open.page, { tr("Page {0}", it + 1) }, actions.onPage)
    Column(Modifier.fillMaxWidth().toolCard().padding(16.dp)) {
        open.read.getOrNull(open.page)?.takeIf { thumbs[it.pageId] != null }?.let {
            Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) { ScannedPage(thumbs[it.pageId], it, beam = false, Modifier.width(190.dp)) }
            Spacer(Modifier.height(16.dp))
        }
        if (page.isBlank()) {
            Text(tr("Aucun mot sur cette page."), color = Palette.TextSecondary, fontSize = 15.sp)
        } else {
            val marks = remember(page, open.query) { if (open.query.isBlank()) emptyList() else ScanSearch.marks(page, open.query) }
            // A long press takes just a phone number, an address…
            SelectionContainer { Text(marked(page, marks), color = Palette.TextPrimary, fontSize = 15.5.sp, lineHeight = 23.sp) }
        }
    }
    if (open.truncated) Hint(tr("Ce texte était très long : la fin n'a pas été gardée ici, elle est dans le PDF."))
    if (open.all.isNotBlank()) {
        MainButton(if (open.pages.size > 1) tr("Copier tout le texte") else tr("Copier le texte"), icon = Icons.Rounded.ContentCopy) { actions.onCopy(open.all) }
        SideButton(tr("Partager le texte"), Icons.Rounded.Share, Modifier.fillMaxWidth()) { actions.onShareText(open.all) }
    }
}

@Composable
private fun marked(text: String, marks: List<IntRange>): AnnotatedString {
    val accent = LocalAccent.current.start
    return remember(text, marks, accent) {
        AnnotatedString(text, marks.map { AnnotatedString.Range(SpanStyle(background = accent.copy(alpha = 0.35f), fontWeight = FontWeight.Bold), it.first, it.last + 1) })
    }
}

// MARK: - Mes scans

@Composable
internal fun LibraryView(library: ScanLibrary, actions: ScanTextActions) {
    if (library.damaged > 0) ToolErrorCard(if (library.damaged > 1) tr("{0} textes étaient abîmés : Gulp les a mis de côté. Leurs PDF n'ont rien.", library.damaged) else tr("Un texte était abîmé : Gulp l'a mis de côté. Son PDF n'a rien."))
    if (library.loading) return
    if (library.scans.isEmpty()) {
        Column(Modifier.fillMaxWidth().staggeredEntrance(0).toolCard().padding(20.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Icon(Icons.Rounded.TextFields, contentDescription = null, tint = LocalAccent.current.start, modifier = Modifier.size(38.dp))
            Spacer(Modifier.height(10.dp))
            Text(tr("Aucun scan lu pour l'instant"), color = Palette.TextPrimary, fontSize = 17.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(4.dp))
            Text(tr("Scanne une page, puis touche « Lire le texte » : elle se retrouvera ici par n'importe lequel de ses mots."), color = Palette.TextSecondary, fontSize = 13.5.sp, lineHeight = 19.sp)
        }
        SideButton(tr("Scanner une page"), null, Modifier.fillMaxWidth()) { actions.onTab(ScannerTab.SCAN) }
        return
    }
    LineField(library.query, tr("Un mot : loyer, facture, un nom…"), actions.onQuery, Modifier.fillMaxWidth())
    val hits = library.hits ?: library.scans.map { ScanHit(it, null, -1) }
    if (library.hits != null) {
        Hint(if (hits.isEmpty()) tr("Aucun scan ne contient « {0} ».", library.query.trim()) else if (hits.size > 1) tr("{0} scans trouvés", hits.size) else tr("1 scan trouvé"))
    }
    hits.take(SHOWN_SCANS).forEachIndexed { i, hit ->
        key(hit.scan.id) { ScanRow(hit, missing = hit.scan.id in library.missing, order = i, actions) }
    }
    if (hits.size > SHOWN_SCANS) Hint(tr("et {0} autres : tape un mot pour trouver le bon.", hits.size - SHOWN_SCANS))
    Hint(tr("Seul le texte est gardé dans Gulp, sur ce téléphone. Les PDF sont dans Download/Gulp."), modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp))
    if (library.hits == null) TwiceButton(tr("Oublier tous les textes"), tr("Toucher encore pour tout oublier"), actions.onForgetAll)
}

@Composable
private fun ScanRow(hit: ScanHit, missing: Boolean, order: Int, actions: ScanTextActions) {
    val scan = hit.scan
    var sure by remember { mutableStateOf(false) }
    LaunchedEffect(sure) {
        if (sure) {
            delay(3_500)
            sure = false
        }
    }
    Column(Modifier.fillMaxWidth().staggeredEntrance(order, baseDelay = 40).toolCard().padding(start = 16.dp, end = 8.dp, top = 12.dp, bottom = 4.dp)) {
        Column(
            Modifier
                .fillMaxWidth()
                .bounceClick(pressedScale = 0.98f) { actions.onOpenScan(scan.id, hit.page) }
                .semantics(mergeDescendants = true) { role = Role.Button }
                .padding(end = 8.dp),
        ) {
            Text(scan.name, color = Palette.TextPrimary, fontSize = 15.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            val date = remember(scan.date) { DateFormat.getDateInstance(DateFormat.LONG, Lang.locale).format(Date(scan.date)) }
            val pages = if (scan.pages.size > 1) tr("{0} pages", scan.pages.size) else tr("1 page")
            Text("$date · $pages" + if (hit.page > 0) tr(" · trouvé page {0}", hit.page + 1) else "", color = Palette.TextTertiary, fontSize = 12.sp)
            Spacer(Modifier.height(6.dp))
            val excerpt = hit.excerpt
            Text(
                if (excerpt != null) marked(excerpt.text, excerpt.marks) else AnnotatedString(scan.pages.firstOrNull { it.isNotBlank() }.orEmpty().replace('\n', ' ').take(140)),
                color = Palette.TextSecondary,
                fontSize = 13.5.sp,
                lineHeight = 19.sp,
                maxLines = 3,
                overflow = TextOverflow.Ellipsis,
            )
            if (missing) Text(tr("Le PDF n'est plus sur le téléphone."), color = Palette.Danger, fontSize = 12.5.sp)
        }
        Row(Modifier.fillMaxWidth().heightIn(min = 48.dp), horizontalArrangement = Arrangement.End, verticalAlignment = Alignment.CenterVertically) {
            if (sure) Text(tr("Oublier ce texte ? Le PDF reste."), color = Palette.Danger, fontSize = 13.sp, modifier = Modifier.weight(1f))
            if (!missing) SquareButton(if (sure) Icons.Rounded.PictureAsPdf else Icons.Rounded.OpenInNew, tr("Ouvrir {0}", scan.name), bare = true) { actions.onOpenPdf(scan) }
            SquareButton(if (sure) Icons.Rounded.DeleteForever else Icons.Rounded.DeleteOutline, tr("Oublier {0}", scan.name), bare = true, danger = sure) {
                if (sure) actions.onForget(scan.id) else sure = true
            }
        }
    }
}

/** A button that asks to be touched twice. */
@Composable
private fun TwiceButton(text: String, again: String, onClick: () -> Unit) {
    var sure by remember { mutableStateOf(false) }
    LaunchedEffect(sure) {
        if (sure) {
            delay(3_500)
            sure = false
        }
    }
    SideButton(if (sure) again else text, Icons.Rounded.DeleteOutline, Modifier.fillMaxWidth()) { if (sure) onClick() else sure = true }
}

private const val SHOWN_SCANS = 40
