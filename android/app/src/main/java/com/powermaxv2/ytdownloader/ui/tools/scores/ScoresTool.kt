package com.powermaxv2.ytdownloader.ui.tools.scores

import android.content.Context
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Undo
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Casino
import androidx.compose.material.icons.rounded.EmojiEvents
import androidx.compose.material.icons.rounded.PersonAdd
import androidx.compose.material.icons.rounded.PersonRemove
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Remove
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.powermaxv2.ytdownloader.core.Skin
import com.powermaxv2.ytdownloader.core.i18n.tr
import com.powermaxv2.ytdownloader.core.scores.Dice
import com.powermaxv2.ytdownloader.core.scores.ScoreSheet
import com.powermaxv2.ytdownloader.ui.LocalAccent
import com.powermaxv2.ytdownloader.ui.MainViewModel
import com.powermaxv2.ytdownloader.ui.Palette
import com.powermaxv2.ytdownloader.ui.skin.LocalSkin
import com.powermaxv2.ytdownloader.ui.tools.ToolScaffold
import com.powermaxv2.ytdownloader.ui.tools.convert.BlockLabel
import com.powermaxv2.ytdownloader.ui.tools.convert.MainButton
import com.powermaxv2.ytdownloader.ui.tools.convert.OptionChips
import com.powermaxv2.ytdownloader.ui.tools.games.GameCard
import com.powermaxv2.ytdownloader.ui.tools.games.NameField
import com.powermaxv2.ytdownloader.ui.tools.games.playerName
import com.powermaxv2.ytdownloader.ui.tools.styled.MiniAction
import com.powermaxv2.ytdownloader.ui.tools.timer.RollingDigits
import com.powermaxv2.ytdownloader.ui.tools.timer.RoundAction
import kotlin.random.Random

val SCORES_TITLE = tr("Scores et dés")
const val SCORES_COMMAND = "scores"
val SCORES_SUBTITLE = tr("Pour tous les autres jeux : les points de chacun, des dés, et qui commence.")

/** Scores et dés (ToolRegistry.SCORES): the points of any game, kept if Gulp is closed, dice, and who starts. */
@Composable
fun ScoresTool(vm: MainViewModel) {
    val context = LocalContext.current
    val prefs = remember { context.getSharedPreferences("scores", Context.MODE_PRIVATE) }
    var sheet by remember { mutableStateOf(ScoreSheet.decode(prefs.getString("sheet", null)) ?: ScoreSheet(listOf("", ""))) }
    LaunchedEffect(sheet) { prefs.edit().putString("sheet", sheet.encode()).apply() }
    ToolScaffold(vm, title = SCORES_TITLE, command = SCORES_COMMAND, subtitle = SCORES_SUBTITLE) {
        ScoresContent(sheet) { sheet = it }
    }
}

/** Body of the tool (also drawn by the screenshot tests). */
@Composable
fun ColumnScope.ScoresContent(sheet: ScoreSheet, onSheet: (ScoreSheet) -> Unit = {}) {
    var step by rememberSaveable { mutableIntStateOf(1) }
    var first by remember { mutableStateOf<Int?>(null) }
    GameCard(1) {
        BlockLabel(tr("Chaque touche vaut"))
        OptionChips(listOf(1, 5, 10, 20, 50, 100), step, { "$it" }, { step = it })
        sheet.players.forEachIndexed { i, name ->
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                NameField(name, tr("Joueur {0}", i + 1), { onSheet(sheet.rename(i, it)) }, Modifier.weight(1f), max = ScoreSheet.MAX_NAME)
                AnimatedVisibility(i in sheet.leaders, enter = scaleIn(spring(dampingRatio = 0.4f, stiffness = 380f)), exit = fadeOut(tween(120))) {
                    Icon(Icons.Rounded.EmojiEvents, contentDescription = tr("En tête"), tint = LocalAccent.current.start, modifier = Modifier.size(22.dp))
                }
                RoundAction(Icons.Rounded.Remove, tr("Retirer {0} points", step), size = 40.dp) { onSheet(sheet.add(i, -step)) }
                Row(Modifier.widthIn(min = 54.dp), horizontalArrangement = Arrangement.Center) { RollingDigits("${sheet.totals[i]}", 25.sp, Palette.TextPrimary) }
                RoundAction(Icons.Rounded.Add, tr("Ajouter {0} points", step), strong = true, size = 40.dp) { onSheet(sheet.add(i, step)) }
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (sheet.players.size < ScoreSheet.MAX_PLAYERS) RoundAction(Icons.Rounded.PersonAdd, tr("Ajouter un joueur"), size = 40.dp) { onSheet(sheet.join("")) }
            if (sheet.players.size > ScoreSheet.MIN_PLAYERS) {
                RoundAction(Icons.Rounded.PersonRemove, tr("Retirer le dernier joueur"), size = 40.dp) {
                    first = null
                    onSheet(sheet.leave())
                }
            }
            if (sheet.entries.isNotEmpty()) {
                RoundAction(Icons.AutoMirrored.Rounded.Undo, tr("Annuler"), size = 40.dp) { onSheet(sheet.undo()) }
                RoundAction(Icons.Rounded.Refresh, tr("Remettre à zéro"), size = 40.dp) { onSheet(sheet.cleared()) }
            }
        }
    }
    DiceCard()
    GameCard(3, padding = PaddingValues(16.dp)) {
        BlockLabel(tr("Qui commence ?"))
        first?.let { Text(tr("{0} commence !", playerName(sheet.players[it], it)), color = Palette.TextPrimary, fontSize = 20.sp, fontWeight = FontWeight.ExtraBold) }
        MiniAction(tr("Tirer au sort"), Icons.Rounded.Shuffle) { first = Random.nextInt(sheet.players.size) }
    }
}

@Composable
private fun DiceCard() {
    var count by rememberSaveable { mutableIntStateOf(2) }
    var faces by remember { mutableStateOf(listOf(5, 3)) }
    var rolls by remember { mutableIntStateOf(0) }
    val roll = remember { Animatable(1f) }
    LaunchedEffect(rolls) {
        if (rolls > 0) {
            roll.snapTo(0f)
            roll.animateTo(1f, tween(900, easing = FastOutSlowInEasing))
        }
    }
    val terminal = LocalSkin.current == Skin.TERMINAL
    val accent = LocalAccent.current.start
    GameCard(2) {
        BlockLabel(tr("Les dés"))
        OptionChips((1..Dice.MAX).toList(), count, { "$it" }, {
            count = it
            faces = Dice.roll(it)
        })
        val total = faces.sum()
        Row(
            Modifier.fillMaxWidth().padding(vertical = 10.dp).semantics { contentDescription = faces.joinToString(" + ") },
            horizontalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterHorizontally),
        ) {
            faces.forEachIndexed { i, face ->
                Canvas(
                    Modifier
                        .weight(1f, fill = false)
                        .widthIn(max = 72.dp)
                        .aspectRatio(1f)
                        .graphicsLayer {
                            // Each die stops a little after the one before.
                            val p = (roll.value * 1.35f - i * 0.05f).coerceIn(0f, 1f)
                            rotationZ = (1f - p) * (540f + 80f * i)
                            translationY = -(1f - p) * p * 4f * 26.dp.toPx()
                            scaleX = 1f - 0.18f * (1f - p)
                            scaleY = scaleX
                        },
                ) {
                    val p = (roll.value * 1.35f - i * 0.05f).coerceIn(0f, 1f)
                    // While it rolls, the faces pass; the real one shows for the last part.
                    val shown = if (p > 0.72f) face else (face + (p * 14).toInt() + i) % 6 + 1
                    drawDie(shown, if (terminal) Color.Transparent else Color(0xFFFDFBF6), if (terminal) accent else Color(0xFF2A2522), if (terminal) accent else Color(0xFFD8CFC0))
                }
            }
        }
        Text(
            tr("Total : {0}", total),
            color = Palette.TextPrimary,
            fontSize = 18.sp,
            fontWeight = FontWeight.Bold,
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth().graphicsLayer { alpha = ((roll.value - 0.75f) * 4f).coerceIn(0f, 1f) },
        )
        MainButton(tr("Lancer les dés"), icon = Icons.Rounded.Casino) {
            faces = Dice.roll(count)
            rolls++
        }
    }
}

private val pips = mapOf(
    1 to listOf(1 to 1),
    2 to listOf(0 to 0, 2 to 2),
    3 to listOf(0 to 0, 1 to 1, 2 to 2),
    4 to listOf(0 to 0, 0 to 2, 2 to 0, 2 to 2),
    5 to listOf(0 to 0, 0 to 2, 1 to 1, 2 to 0, 2 to 2),
    6 to listOf(0 to 0, 0 to 1, 0 to 2, 2 to 0, 2 to 1, 2 to 2),
)

private fun DrawScope.drawDie(face: Int, fill: Color, ink: Color, line: Color) {
    val r = CornerRadius(size.width * 0.2f)
    drawRoundRect(fill, cornerRadius = r)
    drawRoundRect(line, cornerRadius = r, style = androidx.compose.ui.graphics.drawscope.Stroke(1.5.dp.toPx()))
    pips.getValue(face).forEach { (x, y) -> drawCircle(ink, size.width * 0.09f, Offset(size.width * (0.25f + 0.25f * x), size.height * (0.25f + 0.25f * y))) }
}
