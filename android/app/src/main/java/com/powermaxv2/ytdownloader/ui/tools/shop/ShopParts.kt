package com.powermaxv2.ytdownloader.ui.tools.shop

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.powermaxv2.ytdownloader.core.Skin
import com.powermaxv2.ytdownloader.core.i18n.tr
import com.powermaxv2.ytdownloader.core.qr.QrCodec
import com.powermaxv2.ytdownloader.core.qr.QrMatrix
import com.powermaxv2.ytdownloader.core.quickreply.QuickReply
import com.powermaxv2.ytdownloader.core.shop.MenuSection
import com.powermaxv2.ytdownloader.core.shop.Shop
import com.powermaxv2.ytdownloader.core.shop.ShopColor
import com.powermaxv2.ytdownloader.core.shop.ShopMenu
import com.powermaxv2.ytdownloader.ui.LocalAccent
import com.powermaxv2.ytdownloader.ui.Palette
import com.powermaxv2.ytdownloader.ui.bounceClick
import com.powermaxv2.ytdownloader.ui.skin.LocalSkin
import com.powermaxv2.ytdownloader.ui.skin.LocalTokens
import com.powermaxv2.ytdownloader.ui.staggeredEntrance
import com.powermaxv2.ytdownloader.ui.tools.convert.toolCard
import kotlin.math.PI
import kotlin.math.min
import kotlin.math.sin

// Pieces of Gulp Boutique: the shop front whose awning moves in the wind, the colours, the menu being typed, the
// sheet coming out of the printer and the answers in their bubbles.

/** The shop itself: its awning in its colour, its sign, its menu and its code in the windows. */
@Composable
internal fun ShopFront(shop: Shop, modifier: Modifier = Modifier) {
    val transition = rememberInfiniteTransition(label = "shopFront")
    val wind = transition.animateFloat(0f, 1f, infiniteRepeatable(tween(4_200, easing = LinearEasing)), label = "wind")
    ShopFrontDrawing(shop, { wind.value }, modifier)
}

/** The same, at the moment [at] of its loop (0 to 1), read while drawing only. */
@Composable
internal fun ShopFrontDrawing(shop: Shop, at: () -> Float, modifier: Modifier = Modifier) {
    val color by animateColorAsState(Color(shop.color.argb), tween(420), label = "shopColor")
    val matrix = remember(shop.ready?.link) { shop.ready?.takeIf { it.qrFits }?.let { QrCodec.encode(it.link) } }
    val lines = remember(shop.menu, shop.country) { shop.sections.sumOf { it.items.size } }
    val name = shop.name.trim()
    Box(modifier.toolCard()) {
        Canvas(Modifier.fillMaxWidth().height(172.dp)) { front(color, matrix, lines, at()) }
        Text(
            name.ifEmpty { tr("Ta boutique") },
            color = if (name.isEmpty()) Color.White.copy(alpha = 0.7f) else Color.White,
            fontSize = if (name.length > 22) 15.sp else 21.sp,
            fontWeight = FontWeight.ExtraBold,
            fontFamily = LocalTokens.current.display,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 26.dp)
                .padding(top = 9.dp),
        )
    }
}

private fun DrawScope.front(color: Color, matrix: QrMatrix?, lines: Int, at: Float) {
    val w = size.width
    val h = size.height
    val signH = 44.dp.toPx()
    val dark = lerp(color, Color.Black, 0.28f)
    drawRect(lerp(color, Color.White, 0.86f))
    // Windows: the menu on the left, the code on the right, the door between them.
    val glassTop = signH + 44.dp.toPx()
    val glassH = h - glassTop - 12.dp.toPx()
    val pad = 16.dp.toPx()
    val doorW = 52.dp.toPx()
    val glassW = (w - doorW - pad * 4) / 2
    val corner = CornerRadius(6.dp.toPx())
    val left = Offset(pad, glassTop)
    val right = Offset(w - pad - glassW, glassTop)
    for (o in listOf(left, right)) drawRoundRect(Color.White, o, Size(glassW, glassH), corner)
    val rows = 4
    repeat(rows) { i ->
        val y = glassTop + glassH * (i + 1) / (rows + 1)
        val on = if (i < lines) color else color.copy(alpha = 0.18f)
        val long = glassW * (if (i % 2 == 0) 0.52f else 0.4f)
        drawRoundRect(on, Offset(pad + 12.dp.toPx(), y - 2.dp.toPx()), Size(long, 4.dp.toPx()), CornerRadius(2.dp.toPx()))
        drawRoundRect(on, Offset(pad + glassW - 28.dp.toPx(), y - 2.dp.toPx()), Size(16.dp.toPx(), 4.dp.toPx()), CornerRadius(2.dp.toPx()))
    }
    val side = min(glassW, glassH) - 8.dp.toPx()
    val qx = right.x + (glassW - side) / 2
    val qy = glassTop + (glassH - side) / 2
    if (matrix != null) {
        val cell = side / matrix.size
        for (y in 0 until matrix.size) for (x in 0 until matrix.size) {
            if (matrix[x, y]) drawRect(color, Offset(qx + x * cell, qy + y * cell), Size(cell * 1.04f, cell * 1.04f))
        }
    } else {
        repeat(9) { i ->
            val c = side / 5
            if (i % 2 == 0) drawRoundRect(color.copy(alpha = 0.18f), Offset(qx + c * (0.4f + 1.5f * (i % 3)), qy + c * (0.4f + 1.5f * (i / 3))), Size(c * 1.2f, c * 1.2f), CornerRadius(3.dp.toPx()))
        }
    }
    val doorX = (w - doorW) / 2
    drawRoundRect(dark, Offset(doorX, glassTop), Size(doorW, h - glassTop), CornerRadius(6.dp.toPx()))
    drawRoundRect(Color.White.copy(alpha = 0.85f), Offset(doorX + 8.dp.toPx(), glassTop + 8.dp.toPx()), Size(doorW - 16.dp.toPx(), glassH * 0.55f), CornerRadius(4.dp.toPx()))
    drawCircle(Color.White, 2.5.dp.toPx(), Offset(doorX + doorW - 9.dp.toPx(), glassTop + glassH * 0.8f))

    // A light runs across the windows once per loop.
    val shine = -0.3f + 1.6f * at
    for (o in listOf(left, right)) {
        val x = w * shine
        val from = x.coerceIn(o.x, o.x + glassW)
        val to = (x + 18.dp.toPx()).coerceIn(o.x, o.x + glassW)
        if (to > from) drawRect(Color.White.copy(alpha = 0.45f), Offset(from, glassTop), Size(to - from, glassH))
    }

    // The awning: stripes whose hem follows a slow wave.
    val stripes = 11
    val sw = w / stripes
    val hem = signH + 24.dp.toPx()
    repeat(stripes) { i ->
        val swing = sin(2 * PI * at + i * 0.75).toFloat() * 2.6.dp.toPx()
        val tint = if (i % 2 == 0) color else Color.White
        val bottom = hem + swing
        // Shadow of the hem on the wall.
        drawCircle(Color.Black.copy(alpha = 0.1f), sw / 2, Offset(sw * (i + 0.5f), bottom + 3.dp.toPx()))
        drawRect(tint, Offset(sw * i, signH), Size(sw + 0.5f, bottom - signH))
        drawCircle(tint, sw / 2, Offset(sw * (i + 0.5f), bottom))
    }
    drawRect(dark, Offset.Zero, Size(w, signH))
    drawRect(Color.Black.copy(alpha = 0.18f), Offset(0f, signH), Size(w, 3.dp.toPx()))
}

/** The colours of the shop; the chosen one opens into a ring. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ColorDots(selected: ShopColor, onPick: (ShopColor) -> Unit) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        ShopColor.entries.forEach { color ->
            val on = color == selected
            val gap by animateDpAsState(if (on) 5.dp else 0.dp, spring(dampingRatio = 0.5f, stiffness = 500f), label = "dot")
            Box(
                Modifier
                    .size(44.dp)
                    .bounceClick(pressedScale = 0.85f) { onPick(color) }
                    .semantics {
                        contentDescription = color.label
                        this.selected = on
                    }
                    .border(2.5.dp, if (on) Palette.TextPrimary else Color.Transparent, CircleShape)
                    .padding(gap.coerceAtLeast(0.dp) + 1.dp)
                    .clip(CircleShape)
                    .background(Color(color.argb))
                    .border(1.dp, Palette.TextPrimary.copy(alpha = 0.25f), CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                if (on) Icon(Icons.Rounded.Check, contentDescription = null, tint = Color.White, modifier = Modifier.size(20.dp))
            }
        }
    }
}

/** The menu as typed: a tall field, one line per item. */
@Composable
internal fun MenuField(value: String, onChange: (String) -> Unit) {
    val terminal = LocalSkin.current == Skin.TERMINAL
    val shape = RoundedCornerShape(LocalTokens.current.fieldRadius)
    Box(
        Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(if (terminal) Color.Transparent else Palette.Surface2)
            .border(1.dp, Palette.Stroke, shape)
            .padding(14.dp),
    ) {
        if (value.isEmpty()) {
            Text(tr("Boissons\nCafé 1,50\nThé à la menthe 2\n\nPlats\nCouscous 12\nlégumes, pois chiches"), color = Palette.TextTertiary, fontSize = 16.sp, lineHeight = 24.sp)
        }
        BasicTextField(
            value = value,
            onValueChange = { onChange(it.take(ShopMenu.MAX_TEXT)) },
            textStyle = TextStyle(color = Palette.TextPrimary, fontSize = 16.sp, lineHeight = 24.sp, fontFamily = LocalTokens.current.body),
            cursorBrush = SolidColor(LocalAccent.current.start),
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 168.dp)
                .semantics { contentDescription = tr("Ton menu") },
        )
    }
}

/** What Gulp read in the menu, on a small white card like the printed one. */
@Composable
internal fun MenuCard(sections: List<MenuSection>, color: ShopColor) {
    val tint = Color(color.argb)
    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(Color.White)
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        sections.forEach { section ->
            section.title?.let { Text(it, color = tint, fontSize = 17.sp, fontWeight = FontWeight.ExtraBold, modifier = Modifier.padding(top = 6.dp)) }
            section.items.forEach { item ->
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Column(Modifier.weight(1f)) {
                        Text(item.name, color = Color(0xFF1B1715), fontSize = 14.5.sp, fontWeight = FontWeight.SemiBold)
                        item.detail?.let { Text(it, color = Color(0xFF6A615C), fontSize = 12.5.sp, lineHeight = 16.sp) }
                    }
                    Text(item.price ?: tr("sans prix"), color = if (item.price == null) Color(0xFF6A615C) else tint, fontSize = 14.5.sp, fontWeight = FontWeight.Bold)
                }
            }
        }
    }
}

/** The sheet coming out of a printer's slot, again each time another one is asked for. */
@Composable
internal fun PrinterPreview(preview: ShopPreview?) {
    val out = remember { Animatable(0f) }
    LaunchedEffect(preview?.doc) {
        if (preview == null) return@LaunchedEffect
        out.snapTo(0f)
        out.animateTo(1f, spring(dampingRatio = 0.82f, stiffness = 60f))
    }
    val terminal = LocalSkin.current == Skin.TERMINAL
    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
        Box(
            Modifier
                .widthIn(max = 330.dp)
                .fillMaxWidth()
                .height(16.dp)
                .clip(RoundedCornerShape(if (terminal) 2.dp else 8.dp))
                .background(Palette.TextPrimary.copy(alpha = 0.85f)),
            contentAlignment = Alignment.Center,
        ) {
            Box(Modifier.fillMaxWidth(0.88f).height(4.dp).clip(CircleShape).background(Color.Black.copy(alpha = 0.55f)))
        }
        Column(
            Modifier
                .widthIn(max = 280.dp)
                .fillMaxWidth()
                .clipToBounds(),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            if (preview == null) {
                Spacer(Modifier.fillMaxWidth().aspectRatio(595f / 842f))
            }
            preview?.pages?.forEachIndexed { i, page ->
                Image(
                    page,
                    contentDescription = tr("{0}, page {1}", preview.doc.label, i + 1),
                    modifier = Modifier
                        .graphicsLayer { if (i == 0) translationY = (out.value - 1f) * size.height }
                        .fillMaxWidth()
                        .aspectRatio(595f / 842f)
                        .border(1.dp, Palette.TextPrimary.copy(alpha = 0.18f)),
                )
            }
        }
    }
}

/** The answers as sent bubbles, each with the text that leaves right now; a touch sends one. */
@Composable
internal fun ReplyBubbles(replies: List<Pair<QuickReply, String>>, color: ShopColor, onSend: (QuickReply) -> Unit) {
    val terminal = LocalSkin.current == Skin.TERMINAL
    val shape = if (terminal) RoundedCornerShape(2.dp) else RoundedCornerShape(18.dp, 18.dp, 4.dp, 18.dp)
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp), horizontalAlignment = Alignment.End) {
        replies.forEachIndexed { i, (reply, text) ->
            Column(Modifier.staggeredEntrance(i, baseDelay = 60), horizontalAlignment = Alignment.End) {
                Text(if (terminal) reply.title.uppercase() else reply.title, color = Palette.TextTertiary, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.height(4.dp))
                Row(
                    Modifier
                        .padding(start = 28.dp)
                        .bounceClick(pressedScale = 0.97f) { onSend(reply) }
                        .clip(shape)
                        .background(Color(color.argb))
                        .padding(start = 14.dp, end = 12.dp, top = 10.dp, bottom = 10.dp),
                    verticalAlignment = Alignment.Bottom,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Text(text, color = Color.White, fontSize = 14.5.sp, lineHeight = 20.sp, maxLines = 8, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                    Icon(Icons.AutoMirrored.Rounded.Send, contentDescription = tr("Envoyer « {0} »", reply.title), tint = Color.White.copy(alpha = 0.85f), modifier = Modifier.size(16.dp))
                }
            }
        }
    }
}
