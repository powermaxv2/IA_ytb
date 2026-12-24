package com.powermaxv2.ytdownloader.ui.simple

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Extension
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onLongClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.powermaxv2.ytdownloader.core.Settings
import com.powermaxv2.ytdownloader.core.i18n.tr
import com.powermaxv2.ytdownloader.ui.LocalAccent
import com.powermaxv2.ytdownloader.ui.Palette
import com.powermaxv2.ytdownloader.ui.bounceClick
import com.powermaxv2.ytdownloader.ui.brand.GulpMark
import com.powermaxv2.ytdownloader.ui.hub.ToolRegistry
import com.powermaxv2.ytdownloader.ui.panel
import com.powermaxv2.ytdownloader.ui.skin.LocalTokens
import com.powermaxv2.ytdownloader.ui.staggeredEntrance
import com.powermaxv2.ytdownloader.ui.tools.dossier.LineField
import java.time.LocalTime

// "Gulp pour mamie": six very big buttons chosen by a relative, whole sentences, one way back.

/** One colour per place, dark enough for white text. */
private val Colors = listOf(Color(0xFFC62A14), Color(0xFF1C5FA8), Color(0xFF1B6E45), Color(0xFF7A3B9C), Color(0xFF9A5200), Color(0xFF0E6B74))

/** The home screen: a greeting and the buttons. A long press on "Réglages" opens them, so nobody gets lost there. */
@Composable
fun SimpleHome(settings: Settings, contentPadding: PaddingValues, hour: Int = LocalTime.now().hour, onOpen: (String) -> Unit, onSettings: () -> Unit, banner: @Composable () -> Unit = {}) {
    val buttons = SimpleButtons.of(settings.simpleTools)
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(contentPadding).padding(horizontal = 18.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Row(Modifier.fillMaxWidth().padding(bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            GulpMark(56.dp)
            Spacer(Modifier.width(14.dp))
            Column {
                Text(greeting(settings.simpleName, hour), color = Palette.TextPrimary, fontSize = 28.sp, lineHeight = 32.sp, fontWeight = FontWeight.Bold)
                Text(tr("Que veux-tu faire ?"), color = Palette.TextSecondary, fontSize = 19.sp, lineHeight = 24.sp)
            }
        }
        banner()
        buttons.forEachIndexed { i, button -> BigButton(button, Colors[i % Colors.size], i) { onOpen(button.toolId) } }
        RelativeDoor(onSettings)
    }
}

internal fun greeting(name: String, hour: Int): String {
    val hello = if (hour in 5..17) tr("Bonjour") else tr("Bonsoir")
    return if (name.isBlank()) hello else "$hello ${name.trim()}"
}

@Composable
private fun BigButton(button: SimpleButton, color: Color, order: Int, onClick: () -> Unit) {
    val icon = ToolRegistry.find(button.toolId)?.icon ?: Icons.Rounded.Extension
    Row(
        Modifier
            .fillMaxWidth()
            .staggeredEntrance(order, baseDelay = 80)
            .bounceClick(pressedScale = 0.96f, onClick = onClick)
            .semantics(mergeDescendants = true) { role = Role.Button }
            .clip(RoundedCornerShape(24.dp))
            .background(color)
            .heightIn(min = 104.dp)
            .padding(horizontal = 18.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, contentDescription = null, tint = Color.White, modifier = Modifier.size(48.dp))
        Spacer(Modifier.width(18.dp))
        Column(Modifier.weight(1f)) {
            Text(button.sentence, color = Color.White, fontSize = 23.sp, lineHeight = 27.sp, fontWeight = FontWeight.Bold)
            Text(button.help, color = Color.White, fontSize = 15.sp, lineHeight = 19.sp)
        }
    }
}

/** Opens the settings on a long press; a short one says so. */
@Composable
private fun RelativeDoor(onSettings: () -> Unit) {
    var asked by remember { mutableStateOf(false) }
    Text(
        if (asked) tr("Garde le doigt appuyé pour ouvrir les réglages.") else tr("Réglages, pour un proche"),
        color = Palette.TextTertiary,
        fontSize = 15.sp,
        textAlign = TextAlign.Center,
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp)
            .pointerInput(Unit) { detectTapGestures(onTap = { asked = true }, onLongPress = { onSettings() }) }
            .semantics {
                role = Role.Button
                contentDescription = tr("Réglages, pour un proche : appui long")
                onLongClick(tr("Ouvrir les réglages")) {
                    onSettings()
                    true
                }
            }
            .padding(vertical = 16.dp),
    )
}

/** A tool in "Pour mamie": bigger letters, and under it one big way back. */
@Composable
fun SimpleToolFrame(bottomInset: PaddingValues, onHome: () -> Unit, tool: @Composable () -> Unit) {
    val density = LocalDensity.current
    Column(Modifier.fillMaxSize()) {
        Box(Modifier.weight(1f)) {
            // Up to where the screens are known to hold.
            CompositionLocalProvider(LocalDensity provides Density(density.density, maxOf(density.fontScale, (density.fontScale * 1.15f).coerceAtMost(1.3f)))) { tool() }
        }
        Row(
            Modifier
                .fillMaxWidth()
                .bounceClick(pressedScale = 0.98f, onClick = onHome)
                .semantics(mergeDescendants = true) { role = Role.Button }
                .background(Palette.TextPrimary)
                .padding(bottom = bottomInset.calculateBottomPadding())
                .height(72.dp),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = null, tint = Color.White, modifier = Modifier.size(32.dp))
            Spacer(Modifier.width(12.dp))
            Text(tr("Revenir aux boutons"), color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.Bold)
        }
    }
}

/** In the settings: who it is for, and which six buttons. */
@Composable
internal fun SimpleSetup(settings: Settings, onChange: (Settings) -> Unit) {
    val chosen = SimpleButtons.of(settings.simpleTools).map { it.toolId }
    Column(Modifier.fillMaxWidth().staggeredEntrance(0).panel(RoundedCornerShape(LocalTokens.current.cardRadius)).padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(tr("Préparer Gulp pour un proche"), color = Palette.TextPrimary, fontSize = 17.sp, fontWeight = FontWeight.Bold)
        LineField(settings.simpleName, tr("Son prénom, ou « Mamie »"), { onChange(settings.copy(simpleName = it.take(24))) }, Modifier.fillMaxWidth())
        Text(
            if (chosen.size < SimpleButtons.COUNT) tr("Choisis encore {0} bouton{1}, dans l'ordre.", SimpleButtons.COUNT - chosen.size, if (chosen.size < SimpleButtons.COUNT - 1) "s" else "") else tr("Six boutons choisis. Enlèves-en un pour en mettre un autre."),
            color = Palette.TextSecondary,
            fontSize = 14.sp,
        )
        SimpleButtons.choices.forEach { button ->
            val place = chosen.indexOf(button.toolId)
            val next = SimpleButtons.toggled(settings.simpleTools, button.toolId)
            Row(
                Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
                    .bounceClick(enabled = next != null, pressedScale = 0.98f) { next?.let { onChange(settings.copy(simpleTools = it)) } }
                    .semantics(mergeDescendants = true) {
                        role = Role.Checkbox
                        stateDescription = if (place >= 0) tr("Bouton {0}", place + 1) else tr("Pas choisi")
                    },
                verticalAlignment = Alignment.CenterVertically,
            ) {
                val color = if (place >= 0) Colors[place % Colors.size] else Color.Transparent
                Box(Modifier.size(30.dp).clip(CircleShape).background(color).border(2.dp, if (place >= 0) color else Palette.Stroke, CircleShape), contentAlignment = Alignment.Center) {
                    if (place >= 0) Text("${place + 1}", color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.Bold)
                }
                Spacer(Modifier.width(12.dp))
                Text(button.sentence, color = if (next == null && place < 0) Palette.TextTertiary else Palette.TextPrimary, fontSize = 16.sp, modifier = Modifier.weight(1f))
                if (place >= 0) Icon(Icons.Rounded.Check, contentDescription = null, tint = LocalAccent.current.start, modifier = Modifier.size(20.dp))
            }
        }
        Text(tr("Pour revenir ici depuis les gros boutons : appui long sur « Réglages », tout en bas."), color = Palette.TextTertiary, fontSize = 13.sp, lineHeight = 17.sp)
    }
}
