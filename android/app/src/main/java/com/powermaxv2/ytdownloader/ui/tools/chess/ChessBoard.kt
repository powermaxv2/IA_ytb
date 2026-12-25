package com.powermaxv2.ytdownloader.ui.tools.chess

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.powermaxv2.ytdownloader.core.Skin
import com.powermaxv2.ytdownloader.core.chess.Actor
import com.powermaxv2.ytdownloader.core.chess.Piece
import com.powermaxv2.ytdownloader.core.chess.Square
import com.powermaxv2.ytdownloader.ui.LocalAccent
import com.powermaxv2.ytdownloader.ui.Palette
import com.powermaxv2.ytdownloader.ui.skin.LocalSkin
import com.powermaxv2.ytdownloader.ui.skin.LocalTokens
import kotlin.math.PI
import kotlin.math.sin

// The board and the pieces of Échecs, drawn by Gulp itself: the chess characters of the fonts change from one phone to
// another (the black pawn is an emoji on some). Every moment of the films is read while drawing, never while composing.

/** The outlines of the pieces, in a square of side 1. */
private object PieceShapes {
    private fun shape(build: Path.() -> Unit): Path = Path().apply {
        build()
        // The foot, the same for all.
        addRoundRect(androidx.compose.ui.geometry.RoundRect(0.22f, 0.79f, 0.78f, 0.91f, 0.04f, 0.04f))
    }

    private fun Path.ball(x: Float, y: Float, r: Float) = addOval(Rect(x - r, y - r, x + r, y + r))

    private fun Path.polygon(vararg points: Float) {
        moveTo(points[0], points[1])
        for (i in 2 until points.size step 2) lineTo(points[i], points[i + 1])
        close()
    }

    private val shapes: Map<Piece, Path> = mapOf(
        Piece.PAWN to shape {
            moveTo(0.44f, 0.44f)
            cubicTo(0.44f, 0.6f, 0.34f, 0.68f, 0.31f, 0.8f)
            lineTo(0.69f, 0.8f)
            cubicTo(0.66f, 0.68f, 0.56f, 0.6f, 0.56f, 0.44f)
            close()
            ball(0.5f, 0.36f, 0.135f)
        },
        Piece.ROOK to shape {
            polygon(
                0.27f, 0.17f, 0.38f, 0.17f, 0.38f, 0.24f, 0.445f, 0.24f, 0.445f, 0.17f, 0.555f, 0.17f, 0.555f, 0.24f, 0.62f, 0.24f,
                0.62f, 0.17f, 0.73f, 0.17f, 0.73f, 0.35f, 0.65f, 0.41f, 0.68f, 0.8f, 0.32f, 0.8f, 0.35f, 0.41f, 0.27f, 0.35f,
            )
        },
        Piece.BISHOP to shape {
            moveTo(0.5f, 0.17f)
            cubicTo(0.75f, 0.36f, 0.7f, 0.52f, 0.6f, 0.57f)
            lineTo(0.68f, 0.8f)
            lineTo(0.32f, 0.8f)
            lineTo(0.4f, 0.57f)
            cubicTo(0.3f, 0.52f, 0.25f, 0.36f, 0.5f, 0.17f)
            close()
            ball(0.5f, 0.13f, 0.05f)
        },
        Piece.KNIGHT to shape {
            moveTo(0.31f, 0.8f)
            cubicTo(0.3f, 0.64f, 0.48f, 0.6f, 0.47f, 0.46f)
            cubicTo(0.4f, 0.5f, 0.36f, 0.53f, 0.3f, 0.56f)
            cubicTo(0.24f, 0.58f, 0.18f, 0.51f, 0.21f, 0.45f)
            lineTo(0.35f, 0.26f)
            lineTo(0.38f, 0.11f)
            lineTo(0.48f, 0.19f)
            cubicTo(0.74f, 0.22f, 0.78f, 0.52f, 0.71f, 0.8f)
            close()
        },
        Piece.QUEEN to shape {
            polygon(0.17f, 0.28f, 0.33f, 0.5f, 0.35f, 0.19f, 0.46f, 0.46f, 0.5f, 0.16f, 0.54f, 0.46f, 0.65f, 0.19f, 0.67f, 0.5f, 0.83f, 0.28f, 0.71f, 0.8f, 0.29f, 0.8f)
            ball(0.17f, 0.26f, 0.045f)
            ball(0.35f, 0.17f, 0.045f)
            ball(0.5f, 0.13f, 0.05f)
            ball(0.65f, 0.17f, 0.045f)
            ball(0.83f, 0.26f, 0.045f)
        },
        Piece.KING to shape {
            polygon(0.465f, 0.05f, 0.535f, 0.05f, 0.535f, 0.12f, 0.61f, 0.12f, 0.61f, 0.19f, 0.535f, 0.19f, 0.535f, 0.33f, 0.465f, 0.33f, 0.465f, 0.19f, 0.39f, 0.19f, 0.39f, 0.12f, 0.465f, 0.12f)
            moveTo(0.5f, 0.38f)
            cubicTo(0.6f, 0.24f, 0.86f, 0.3f, 0.82f, 0.5f)
            cubicTo(0.8f, 0.62f, 0.7f, 0.68f, 0.7f, 0.8f)
            lineTo(0.3f, 0.8f)
            cubicTo(0.3f, 0.68f, 0.2f, 0.62f, 0.18f, 0.5f)
            cubicTo(0.14f, 0.3f, 0.4f, 0.24f, 0.5f, 0.38f)
            close()
        },
    )

    fun of(piece: Piece): Path = shapes.getValue(piece)
}

private val WhiteFill = Color(0xFFFBF8F1)
private val WhiteLine = Color(0xFF3A332C)
private val BlackFill = Color(0xFF2A2522)
private val BlackLine = Color(0xFFE9DFCF)

/** [piece] in the square of side [side] at [at]; the outline first, so that the parts of the shape read as one. */
internal fun DrawScope.drawPiece(piece: Piece, white: Boolean, at: Offset, side: Float, alpha: Float = 1f, scale: Float = 1f) {
    if (alpha <= 0f || scale <= 0f) return
    val path = PieceShapes.of(piece)
    val fill = if (white) WhiteFill else BlackFill
    val line = if (white) WhiteLine else BlackLine
    withTransform({
        translate(at.x, at.y)
        scale(side * scale, side * scale, Offset.Zero)
        // Grow around the middle of the square, not its corner.
        translate((1 / scale - 1) / 2, (1 / scale - 1) / 2)
    }) {
        drawPath(path, line, alpha, Stroke(0.065f, join = StrokeJoin.Round))
        drawPath(path, fill, alpha)
        when (piece) {
            Piece.KNIGHT -> drawCircle(line, 0.026f, Offset(0.41f, 0.31f), alpha)
            Piece.BISHOP -> drawLine(line, Offset(0.5f, 0.3f), Offset(0.5f, 0.46f), 0.035f, StrokeCap.Round, alpha = alpha)
            else -> Unit
        }
    }
}

/** A piece on its own (buttons, lists). */
@Composable
internal fun PieceIcon(piece: Piece, modifier: Modifier = Modifier, white: Boolean = true) {
    Canvas(modifier.aspectRatio(1f).semantics { contentDescription = piece.label }) { drawPiece(piece, white, Offset.Zero, size.minDimension) }
}

/** The two colours of the squares, in the skin's spirit. */
@Composable
internal fun boardColors(): Pair<Color, Color> = when (LocalSkin.current) {
    Skin.CLASSIC -> Color(0xFFEAD7BB) to Color(0xFFB07B55)
    Skin.PAPER -> Color(0xFFF1E6D2) to Color(0xFFC79A6B)
    Skin.TERMINAL -> LocalAccent.current.start.copy(alpha = 0.55f) to LocalAccent.current.start.copy(alpha = 0.16f)
}

/**
 * The board with its [actors]. [time] is the moment of the film (0..1), [drop] how far the pieces of [dropping] have come
 * down (they fall one after the other), [glow] the breath of the [marks] (dots) and [targets] (rings: what can be taken).
 */
@Composable
internal fun ChessBoard(
    actors: List<Actor>,
    modifier: Modifier = Modifier,
    marks: List<Square> = emptyList(),
    targets: List<Square> = emptyList(),
    corners: Boolean = false,
    dropping: Set<Piece> = emptySet(),
    time: () -> Float = { 0f },
    drop: () -> Float = { 1f },
    glow: () -> Float = { 1f },
    label: String = "",
    /** Drawn over the pieces, with the side of a square. */
    over: DrawScope.(side: Float) -> Unit = {},
) {
    val (light, dark) = boardColors()
    val accent = LocalAccent.current.start
    val danger = Palette.Danger
    val dotOnBoard = if (LocalSkin.current == Skin.TERMINAL) Palette.TextPrimary else accent
    val measurer = rememberTextMeasurer(24)
    val coordinates = remember { TextStyle(fontSize = 8.5.sp, fontWeight = FontWeight.Bold) }
    Canvas(
        modifier
            .fillMaxWidth()
            .aspectRatio(1f)
            .clip(RoundedCornerShape(LocalTokens.current.cardRadius.coerceAtMost(14.dp)))
            .semantics { contentDescription = label },
    ) {
        val s = size.width / 8
        fun at(file: Float, rank: Float) = Offset(file * s, (7 - rank) * s)
        for (f in 0..7) for (r in 0..7) drawRect(if ((f + r) % 2 == 1) light else dark, at(f.toFloat(), r.toFloat()), Size(s + 0.5f, s + 0.5f))
        for (i in 0..7) {
            drawText(measurer, "${'a' + i}", at(i.toFloat(), 0f) + Offset(s - 9.dp.toPx(), s - 13.dp.toPx()), coordinates.copy(color = if (i % 2 == 1) dark.copy(alpha = 1f) else light.copy(alpha = 1f)))
            drawText(measurer, "${i + 1}", at(0f, i.toFloat()) + Offset(2.dp.toPx(), 0f), coordinates.copy(color = if (i % 2 == 1) dark.copy(alpha = 1f) else light.copy(alpha = 1f)))
        }
        val breath = glow()
        if (corners) {
            // The white squares at each player's right hand.
            listOf(7f to 0f, 0f to 7f).forEach { (f, r) ->
                val inset = 2.dp.toPx() + s * 0.06f * breath
                drawRect(accent.copy(alpha = 0.35f + 0.65f * breath), at(f, r) + Offset(inset, inset), Size(s - inset * 2, s - inset * 2), style = Stroke(3.dp.toPx()))
            }
        }
        marks.forEach { m -> drawCircle(dotOnBoard.copy(alpha = 0.45f + 0.5f * breath), s * (0.13f + 0.05f * breath), at(m.file.toFloat(), m.rank.toFloat()) + Offset(s / 2, s / 2)) }
        targets.forEach { m -> drawCircle(danger.copy(alpha = 0.5f + 0.5f * breath), s * 0.44f, at(m.file.toFloat(), m.rank.toFloat()) + Offset(s / 2, s / 2), style = Stroke(3.dp.toPx())) }

        val t = time()
        val fall = drop()
        // What moves is drawn last, over the others.
        actors.sortedBy { it.from != it.to }.forEach { a -> drawActor(a, t, s, if (a.piece in dropping) fall else 1f) }
        over(s)
    }
}

/** [actor] at the moment [t] of its film, on a board whose squares have a side of [s]; [fall] below 1 while it is being laid. */
internal fun DrawScope.drawActor(actor: Actor, t: Float, s: Float, fall: Float = 1f) {
    val moved = ease(((t - actor.start) / (actor.end - actor.start)).coerceIn(0f, 1f))
    val file = actor.from.file + (actor.to.file - actor.from.file) * moved
    val rank = actor.from.rank + (actor.to.rank - actor.from.rank) * moved
    var place = Offset(file * s, (7 - rank) * s)
    if (actor.piece == Piece.KNIGHT) place -= Offset(0f, sin(moved * PI.toFloat()) * s * 0.45f)
    var alpha = actor.gone?.let { 1f - ((t - it) / 0.08f).coerceIn(0f, 1f) } ?: 1f
    var scale = 1f
    if (fall < 1f) {
        val mine = ease((fall * 1.8f - actor.from.file * 0.1f).coerceIn(0f, 1f))
        alpha *= mine
        scale = 0.6f + 0.4f * mine
        place -= Offset(0f, (1f - mine) * s * 1.4f)
    }
    val piece = actor.becomes?.takeIf { t >= actor.end } ?: actor.piece
    if (piece != actor.piece) scale = 1f + 0.35f * (1f - ((t - actor.end) / 0.12f).coerceIn(0f, 1f))
    drawPiece(piece, actor.white, place, s, alpha, scale)
}

private fun ease(x: Float): Float = x * x * (3 - 2 * x)
