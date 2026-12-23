package com.powermaxv2.ytdownloader.ui.tools.quiz

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Quiz
import androidx.compose.material.icons.rounded.UploadFile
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.powermaxv2.ytdownloader.core.Skin
import com.powermaxv2.ytdownloader.core.quiz.QuizGame
import com.powermaxv2.ytdownloader.core.quiz.QuizSeat
import com.powermaxv2.ytdownloader.core.quiz.QuizTimer
import com.powermaxv2.ytdownloader.core.quiz.QuizUiState
import com.powermaxv2.ytdownloader.ui.LocalAccent
import com.powermaxv2.ytdownloader.ui.Palette
import com.powermaxv2.ytdownloader.ui.bounceClick
import com.powermaxv2.ytdownloader.ui.shimmer
import com.powermaxv2.ytdownloader.ui.skin.LocalSkin
import com.powermaxv2.ytdownloader.ui.skin.LocalTokens
import com.powermaxv2.ytdownloader.ui.staggeredEntrance
import com.powermaxv2.ytdownloader.ui.tools.FileDropZone
import com.powermaxv2.ytdownloader.ui.tools.ToolErrorCard
import com.powermaxv2.ytdownloader.ui.tools.chat.initial
import com.powermaxv2.ytdownloader.ui.tools.chat.personColor
import com.powermaxv2.ytdownloader.ui.tools.compress.Hint
import com.powermaxv2.ytdownloader.ui.tools.convert.BlockLabel
import com.powermaxv2.ytdownloader.ui.tools.convert.CardColumn
import com.powermaxv2.ytdownloader.ui.tools.convert.KindTile
import com.powermaxv2.ytdownloader.ui.tools.convert.MainButton
import com.powermaxv2.ytdownloader.ui.tools.convert.OptionChips
import com.powermaxv2.ytdownloader.ui.tools.convert.SideButton
import com.powermaxv2.ytdownloader.ui.tools.convert.toolCard
import com.powermaxv2.ytdownloader.ui.tools.qr.QrField

// "Qui a écrit ça ?" before the game: choosing the discussion, then the players and the length.

internal val isTerminal: Boolean @Composable get() = LocalSkin.current == Skin.TERMINAL

/** A round portrait: the first letter on the player's colour. */
@Composable
internal fun PlayerDot(name: String, index: Int, modifier: Modifier = Modifier, size: Dp = 40.dp) {
    Box(
        modifier
            .size(size)
            .clip(if (isTerminal) RoundedCornerShape(5.dp) else CircleShape)
            .background(personColor(index)),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            initial(name),
            color = Color.White,
            fontSize = (size.value * 0.42f).sp,
            fontWeight = FontWeight.ExtraBold,
            fontFamily = LocalTokens.current.display,
        )
    }
}

@Composable
internal fun IdleStep(actions: QuizActions) {
    FileDropZone(
        title = "Choisir une discussion",
        hint = "Export WhatsApp : fichier .txt ou .zip",
        icon = Icons.Rounded.UploadFile,
        onClick = actions.onChoose,
    )
    SideButton(
        "Essayer avec un exemple",
        Icons.Rounded.AutoAwesome,
        Modifier
            .fillMaxWidth()
            .staggeredEntrance(3, baseDelay = 160),
        onClick = actions.onSample,
    )
    CardColumn(Modifier.staggeredEntrance(4, baseDelay = 160)) {
        BlockLabel("Comment on joue")
        listOf(
            "Dans WhatsApp, ouvre la discussion : ⋮ › Plus › Exporter la discussion, « Sans médias ».",
            "Choisis le fichier ici, puis les joueurs : de 1 à ${QuizGame.MAX_PLAYERS}, sur un seul téléphone.",
            "Chacun son tour : on se passe le téléphone et on devine qui a écrit la phrase.",
        ).forEachIndexed { i, line ->
            Row(verticalAlignment = Alignment.Top) {
                Box(
                    Modifier
                        .size(24.dp)
                        .clip(if (isTerminal) RoundedCornerShape(3.dp) else CircleShape)
                        .background(LocalAccent.current.tint(0.18f)),
                    contentAlignment = Alignment.Center,
                ) {
                    Text("${i + 1}", color = LocalAccent.current.start, fontSize = 12.sp, lineHeight = 14.sp, fontWeight = FontWeight.ExtraBold)
                }
                Spacer(Modifier.width(12.dp))
                Text(line, color = Palette.TextPrimary, fontSize = 13.5.sp, lineHeight = 19.sp, modifier = Modifier.weight(1f))
            }
        }
    }
    PrivacyNote("Tout reste sur le téléphone. La discussion est oubliée quand tu quittes le classement, ou quand Gulp se ferme.")
}

@Composable
private fun PrivacyNote(text: String) {
    Row(Modifier.padding(horizontal = 6.dp), verticalAlignment = Alignment.Top) {
        Icon(Icons.Rounded.Lock, contentDescription = null, tint = Palette.TextTertiary, modifier = Modifier.size(16.dp))
        Spacer(Modifier.width(8.dp))
        Hint(text)
    }
}

@Composable
internal fun LoadingStep() {
    Row(
        Modifier
            .fillMaxWidth()
            .toolCard()
            .shimmer()
            .padding(16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        KindTile(Icons.Rounded.Quiz)
        Spacer(Modifier.width(14.dp))
        Column {
            Text("Je cherche les perles…", color = Palette.TextPrimary, fontSize = 16.sp, fontWeight = FontWeight.Bold)
            Text("Lecture de la discussion et tri des messages.", color = Palette.TextSecondary, fontSize = 13.sp)
        }
    }
}

@Composable
internal fun FailedStep(message: String, actions: QuizActions) {
    ToolErrorCard(message, title = "Pas de partie possible")
    SideButton("Choisir une autre discussion", Icons.Rounded.UploadFile, Modifier.fillMaxWidth(), onClick = actions.onChoose)
    SideButton("Essayer avec un exemple", Icons.Rounded.AutoAwesome, Modifier.fillMaxWidth(), onClick = actions.onSample)
}

// MARK: - Setup

@Composable
internal fun SetupStep(state: QuizUiState, actions: QuizActions) {
    val pool = state.pool ?: return
    Row(
        Modifier
            .fillMaxWidth()
            .staggeredEntrance(0),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        KindTile(Icons.Rounded.Quiz, size = 48.dp)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(
                if (state.sample) "${state.name} (exemple)" else state.name,
                color = Palette.TextPrimary,
                fontSize = 15.5.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            val questions = state.available
            Text(
                "${pool.people.size} personnes · $questions question${if (questions > 1) "s" else ""}",
                color = Palette.TextSecondary,
                fontSize = 13.sp,
                lineHeight = 18.sp,
            )
        }
        TextAction("Changer", actions.onChoose)
    }
    PlayersCard(state, actions)
    CardColumn(Modifier.staggeredEntrance(2)) {
        BlockLabel("Nombre de questions")
        OptionChips(QuizGame.LENGTHS, state.wanted, { "$it" }, actions.onWanted)
        BlockLabel("Chrono")
        OptionChips(QuizTimer.entries.toList(), state.timer, { it.label }, actions.onTimer)
    }
    MainButton(
        "C'est parti",
        subtitle = lengthLine(state.total, state.seats.size),
        icon = Icons.Rounded.PlayArrow,
        enabled = state.total > 0,
        modifier = Modifier.staggeredEntrance(3),
        onClick = actions.onStart,
    )
    val left = when (pool.left) {
        0 -> "Gulp écarte les numéros, liens, adresses, codes et sujets délicats."
        1 -> "1 message écarté : numéro, lien, adresse, code ou sujet délicat."
        else -> "${pool.left} messages écartés : numéros, liens, adresses, codes ou sujets délicats."
    }
    PrivacyNote("$left Ce tri n'est pas parfait : en cas de doute, touche « Passer cette question ».")
}

/** "12 questions · 4 chacun". */
private fun lengthLine(total: Int, players: Int): String {
    val questions = if (total > 1) "$total questions" else "$total question"
    return when {
        players <= 1 -> questions
        total % players == 0 -> "$questions · ${total / players} chacun"
        else -> "$questions, pas assez pour tout le monde"
    }
}

/** Accent text one can touch (48 dp high). */
@Composable
internal fun TextAction(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, color: Color = LocalAccent.current.start) {
    Box(
        modifier
            .bounceClick(pressedScale = 0.92f, onClick = onClick)
            .defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
            .semantics { role = Role.Button }
            .padding(horizontal = 8.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(if (isTerminal) "[${text.uppercase()}]" else text, color = color, fontSize = 13.5.sp, fontWeight = FontWeight.Bold)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PlayersCard(state: QuizUiState, actions: QuizActions) {
    val full = state.seats.size >= QuizGame.MAX_PLAYERS
    CardColumn(Modifier.staggeredEntrance(1)) {
        BlockLabel("Qui joue ? (${state.seats.size}/${QuizGame.MAX_PLAYERS})")
        state.seats.forEachIndexed { i, seat ->
            key(seat.id) { SeatRow(seat, i, removable = state.seats.size > 1, actions) }
        }
        if (!full) {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                NameChip("Ajouter", strong = true, description = "Ajouter un joueur") { actions.onAdd("") }
                state.suggestions.forEach { name -> key(name) { NameChip(name, strong = false, description = "Ajouter $name") { actions.onAdd(name) } } }
            }
        }
    }
}

@Composable
private fun SeatRow(seat: QuizSeat, index: Int, removable: Boolean, actions: QuizActions) {
    // The field keeps its own text: a round trip through the state could move the cursor.
    var text by remember { mutableStateOf(seat.name) }
    val pop = remember { Animatable(0f) }
    LaunchedEffect(Unit) { pop.animateTo(1f, spring(dampingRatio = 0.6f, stiffness = 420f)) }
    Row(
        Modifier
            .fillMaxWidth()
            .graphicsLayer {
                alpha = pop.value.coerceIn(0f, 1f)
                translationX = (1f - pop.value) * -24.dp.toPx()
            },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        PlayerDot(text.ifBlank { "?" }, index)
        Spacer(Modifier.width(10.dp))
        QrField(
            "Joueur ${index + 1}",
            text,
            {
                text = it
                actions.onName(seat.id, it)
            },
            modifier = Modifier.weight(1f),
            placeholder = "Prénom",
            maxLength = QuizGame.MAX_NAME,
        )
        if (removable) {
            Box(
                Modifier
                    .size(48.dp)
                    .bounceClick(pressedScale = 0.85f) { actions.onRemove(seat.id) },
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    Icons.Rounded.Close,
                    contentDescription = "Retirer ${text.ifBlank { "le joueur ${index + 1}" }}",
                    tint = Palette.TextTertiary,
                    modifier = Modifier.size(20.dp),
                )
            }
        }
    }
}

@Composable
private fun NameChip(text: String, strong: Boolean, description: String, onClick: () -> Unit) {
    val shape = RoundedCornerShape(LocalTokens.current.chipRadius)
    val accent = LocalAccent.current
    Row(
        Modifier
            .bounceClick(pressedScale = 0.92f, onClick = onClick)
            .semantics(mergeDescendants = true) {
                role = Role.Button
                contentDescription = description
            }
            .height(48.dp)
            .clip(shape)
            .background(if (strong) accent.tint(0.16f) else Color.Transparent)
            .border(1.dp, if (strong) accent.start.copy(alpha = 0.6f) else Palette.Stroke, shape)
            .padding(horizontal = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Icon(Icons.Rounded.Add, contentDescription = null, tint = accent.start, modifier = Modifier.size(17.dp))
        Text(text, color = Palette.TextPrimary, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}
