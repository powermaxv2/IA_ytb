package com.powermaxv2.ytdownloader.ui.tools.words

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Cancel
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Spellcheck
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.powermaxv2.ytdownloader.core.Skin
import com.powermaxv2.ytdownloader.core.i18n.tr
import com.powermaxv2.ytdownloader.core.words.FoundWord
import com.powermaxv2.ytdownloader.core.words.WordLanguage
import com.powermaxv2.ytdownloader.core.words.WordList
import com.powermaxv2.ytdownloader.core.words.WordSearch
import com.powermaxv2.ytdownloader.core.words.WordVerdict
import com.powermaxv2.ytdownloader.ui.LocalAccent
import com.powermaxv2.ytdownloader.ui.MainViewModel
import com.powermaxv2.ytdownloader.ui.Palette
import com.powermaxv2.ytdownloader.ui.SegmentedControl
import com.powermaxv2.ytdownloader.ui.bounceClick
import com.powermaxv2.ytdownloader.ui.shakeOnAppear
import com.powermaxv2.ytdownloader.ui.skin.LocalSkin
import com.powermaxv2.ytdownloader.ui.skin.LocalTokens
import com.powermaxv2.ytdownloader.ui.staggeredEntrance
import com.powermaxv2.ytdownloader.ui.tools.ToolScaffold
import com.powermaxv2.ytdownloader.ui.tools.compress.Hint
import com.powermaxv2.ytdownloader.ui.tools.convert.BlockLabel
import com.powermaxv2.ytdownloader.ui.tools.convert.OptionChips
import com.powermaxv2.ytdownloader.ui.tools.games.GameCard
import com.powermaxv2.ytdownloader.ui.tools.qr.QrField
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

val WORDS_TITLE = tr("Jeux de lettres")
const val WORDS_COMMAND = "words"
val WORDS_SUBTITLE = tr("Ce mot existe-t-il ? Et que faire avec tes lettres ? Sans internet.")

enum class WordsMode(val label: String, val icon: ImageVector) {
    CHECK(tr("Vérifier"), Icons.Rounded.Spellcheck),
    FIND(tr("Trouver"), Icons.Rounded.Search),
}

data class WordsUiState(
    val mode: WordsMode = WordsMode.CHECK,
    val language: WordLanguage = WordLanguage.default,
    val word: String = "",
    val rack: String = "",
    val board: String = "",
    /** Null while nothing can be said: too short, or still reading the list. */
    val verdict: WordVerdict? = null,
    val search: WordSearch? = null,
)

data class WordsActions(
    val onMode: (WordsMode) -> Unit = {},
    val onLanguage: (WordLanguage) -> Unit = {},
    val onWord: (String) -> Unit = {},
    val onRack: (String) -> Unit = {},
    val onBoard: (String) -> Unit = {},
)

/** Jeux de lettres (ToolRegistry.WORDS): checks a word and finds those a rack can make, in a list held in the app. */
@Composable
fun WordsTool(vm: MainViewModel) {
    val app = LocalContext.current.applicationContext
    var mode by rememberSaveable { mutableStateOf(WordsMode.CHECK) }
    var language by rememberSaveable { mutableStateOf(WordLanguage.default) }
    var word by rememberSaveable { mutableStateOf("") }
    var rack by rememberSaveable { mutableStateOf("") }
    var board by rememberSaveable { mutableStateOf("") }
    var list by remember { mutableStateOf<WordList?>(null) }
    var verdict by remember { mutableStateOf<WordVerdict?>(null) }
    var search by remember { mutableStateOf<WordSearch?>(null) }
    LaunchedEffect(language) {
        list = null
        list = withContext(Dispatchers.IO) { WordList.load(app, language) }
    }
    LaunchedEffect(list, word) {
        delay(140)
        verdict = list?.let { withContext(Dispatchers.Default) { it.check(word) } }
    }
    LaunchedEffect(list, rack, board) {
        delay(180)
        search = list?.takeIf { rack.isNotBlank() }?.let { withContext(Dispatchers.Default) { it.find(rack, board) } }
    }
    ToolScaffold(vm, title = WORDS_TITLE, command = WORDS_COMMAND, subtitle = WORDS_SUBTITLE) {
        WordsContent(
            WordsUiState(mode, language, word, rack, board, verdict, search),
            WordsActions({ mode = it }, { language = it }, { word = it }, { rack = it }, { board = it }),
        )
    }
}

/** Body of the tool for a [state]. */
@Composable
fun ColumnScope.WordsContent(state: WordsUiState, actions: WordsActions) {
    SegmentedControl(WordsMode.entries, state.mode, { it.label }, { it.icon }, actions.onMode, Modifier.staggeredEntrance(0, baseDelay = 40))
    OptionChips(WordLanguage.entries, state.language, { it.label }, actions.onLanguage, Modifier.staggeredEntrance(1, baseDelay = 40))
    when (state.mode) {
        WordsMode.CHECK -> CheckPage(state, actions)
        WordsMode.FIND -> FindPage(state, actions)
    }
    Hint(
        tr("Cette liste libre n'est pas le dictionnaire officiel des tournois : pour un mot rare, mettez-vous d'accord avant."),
        modifier = Modifier.padding(horizontal = 8.dp),
    )
}

@Composable
private fun CheckPage(state: WordsUiState, actions: WordsActions) {
    GameCard(2) {
        QrField(tr("Le mot à vérifier"), state.word, actions.onWord, placeholder = tr("Écris-le ici"), maxLength = WordList.MAX_LENGTH + 5)
        val letters = WordList.letters(state.word, state.language)
        if (letters.isNotEmpty()) TileRow(letters, state.language)
    }
    // Only what has been read for the word on screen: an old verdict never shows under a new word.
    val verdict = state.verdict?.takeIf { it.word == WordList.letters(state.word, state.language) }
    AnimatedContent(
        verdict,
        transitionSpec = { (scaleIn(spring(dampingRatio = 0.6f, stiffness = 380f), initialScale = 0.9f) + fadeIn(tween(160))) togetherWith fadeOut(tween(90)) },
        label = "verdict",
    ) { v -> if (v != null) Verdict(v, onWord = actions.onWord) }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Verdict(v: WordVerdict, onWord: (String) -> Unit) {
    val color = if (v.valid) Palette.Success else Palette.Danger
    GameCard(0) {
        Row(
            if (v.valid) Modifier else Modifier.shakeOnAppear(v.word),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Icon(if (v.valid) Icons.Rounded.CheckCircle else Icons.Rounded.Cancel, contentDescription = null, tint = color, modifier = Modifier.size(38.dp))
            Column {
                Text(if (v.valid) tr("Ce mot existe") else tr("Pas dans la liste"), color = color, fontSize = 19.sp, fontWeight = FontWeight.ExtraBold)
                Text(
                    if (v.valid) tr("{0} point{1}, sans les cases bonus", v.points, if (v.points > 1) "s" else "") else tr("Vérifie l'orthographe, ou essaie une autre forme."),
                    color = Palette.TextSecondary,
                    fontSize = 13.5.sp,
                )
            }
        }
        listOf(tr("Avec une lettre devant") to v.before, tr("Avec une lettre au bout") to v.after).forEach { (title, words) ->
            if (words.isNotEmpty()) {
                BlockLabel(title)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    words.take(12).forEachIndexed { i, w -> key(w) { WordChip(FoundWord(w, 0), i, points = false) { onWord(w) } } }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun FindPage(state: WordsUiState, actions: WordsActions) {
    val rack = state.rack.lowercase()
    GameCard(2) {
        QrField(tr("Tes lettres"), state.rack, actions.onRack, placeholder = tr("Un ? pour une lettre blanche"), maxLength = 12)
        val shown = rack.map { if (it == WordList.JOKER) "?" else WordList.letters("$it", state.language) }.joinToString("")
        if (shown.isNotEmpty()) TileRow(shown, state.language)
        QrField(tr("Lettres déjà posées (facultatif)"), state.board, actions.onBoard, placeholder = tr("Le mot les contiendra, dans cet ordre"), maxLength = 10)
    }
    val search = state.search ?: return
    GameCard(3) {
        BlockLabel(
            when {
                search.total == 0 -> tr("Aucun mot avec ces lettres")
                search.total > search.words.size -> tr("{0} mots, les {1} meilleurs", search.total, search.words.size)
                else -> tr("{0} mot{1}", search.total, if (search.total > 1) "s" else "")
            },
        )
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            search.words.forEachIndexed { i, w ->
                key(w.word) {
                    WordChip(w, i) {
                        actions.onWord(w.word)
                        actions.onMode(WordsMode.CHECK)
                    }
                }
            }
        }
    }
}

@Composable
private fun WordChip(found: FoundWord, index: Int, points: Boolean = true, onClick: () -> Unit) {
    val accent = LocalAccent.current
    val shape = RoundedCornerShape(LocalTokens.current.chipRadius)
    Row(
        Modifier
            .staggeredEntrance(index)
            .bounceClick(pressedScale = 0.92f, onClick = onClick)
            .clip(shape)
            .background(Palette.Surface2)
            .border(1.dp, Palette.Stroke, shape)
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(7.dp),
    ) {
        Text(
            buildAnnotatedString {
                found.word.uppercase().forEachIndexed { i, c -> if (i in found.jokers) withStyle(SpanStyle(color = accent.start)) { append(c) } else append(c) }
            },
            color = Palette.TextPrimary,
            fontSize = 14.5.sp,
            fontWeight = FontWeight.Bold,
        )
        if (points) Text("${found.points}", color = Palette.TextTertiary, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
    }
}

/** The letters as wooden tiles with their points; each one turns over as it comes. */
@Composable
private fun TileRow(letters: String, language: WordLanguage) {
    Row(Modifier.semantics(mergeDescendants = true) { contentDescription = letters }, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        letters.forEachIndexed { i, c -> key(i, c) { LetterTile(c, language.value(c), Modifier.weight(1f, fill = false)) } }
    }
}

@Composable
private fun LetterTile(letter: Char, points: Int, modifier: Modifier = Modifier) {
    val turn = remember { Animatable(0f) }
    LaunchedEffect(Unit) { turn.animateTo(1f, spring(dampingRatio = 0.55f, stiffness = 260f)) }
    val terminal = LocalSkin.current == Skin.TERMINAL
    val shape = RoundedCornerShape(if (terminal) 0.dp else 8.dp)
    val ink = if (terminal) LocalAccent.current.start else Color(0xFF3B2A1A)
    Box(
        modifier
            .widthIn(max = 46.dp)
            .aspectRatio(0.92f)
            .graphicsLayer {
                rotationY = (1f - turn.value) * 90f
                cameraDistance = 12f * density
            }
            .clip(shape)
            .background(if (terminal) LocalAccent.current.start.copy(alpha = 0.12f) else Color(0xFFF2DDB4))
            .border(1.dp, if (terminal) LocalAccent.current.start else Color(0xFFCFAE78), shape)
            .clearAndSetSemantics {},
        contentAlignment = Alignment.Center,
    ) {
        if (letter != WordList.JOKER) {
            Text(letter.uppercase(), color = ink, fontSize = 19.sp, fontWeight = FontWeight.ExtraBold, maxLines = 1, softWrap = false)
            Text("$points", color = ink.copy(alpha = 0.75f), fontSize = 8.sp, lineHeight = 9.sp, fontWeight = FontWeight.Bold, modifier = Modifier.align(Alignment.BottomEnd).padding(end = 3.dp, bottom = 2.dp))
        }
    }
}
