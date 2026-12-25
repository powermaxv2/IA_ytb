package com.powermaxv2.ytdownloader.core.chess

import com.powermaxv2.ytdownloader.core.i18n.tr
import com.powermaxv2.ytdownloader.core.i18n.trAs
import kotlin.random.Random

/** The pieces, with what they are usually said to be worth (the king has no price). */
enum class Piece(val label: String, val points: Int, val rule: String, val tip: String) {
    KING(tr("Roi"), 0, tr("Une case, dans toutes les directions."), tr("S'il est attaqué et ne peut plus s'échapper, c'est échec et mat.")),
    QUEEN(tr("Dame"), 9, tr("Autant de cases qu'elle veut, en ligne droite ou en diagonale."), tr("La plus forte. Ne la sors pas trop tôt.")),
    ROOK(trAs("échecs", "Tour"), 5, tr("Autant de cases qu'elle veut, en ligne droite."), tr("Elle aime les colonnes sans pions.")),
    BISHOP(tr("Fou"), 3, tr("Autant de cases qu'il veut, en diagonale."), tr("Il reste toute la partie sur la même couleur.")),
    KNIGHT(tr("Cavalier"), 3, tr("En L : deux cases tout droit, puis une sur le côté."), tr("Le seul qui saute par-dessus les autres.")),
    PAWN(tr("Pion"), 1, tr("Une case tout droit, ou deux à son premier coup. Il prend en diagonale."), tr("Il ne recule jamais.")),
}

/** A square: [file] 0..7 is a..h, [rank] 0..7 is 1..8. a1 is dark. */
data class Square(val file: Int, val rank: Int) {
    val inside: Boolean get() = file in 0..7 && rank in 0..7
    val light: Boolean get() = (file + rank) % 2 == 1

    companion object {
        fun of(name: String) = Square(name[0] - 'a', name[1] - '1')
    }
}

/** A piece on the board of the memo. It goes to [to] between the moments [start] and [end] (0..1) of the scene. */
data class Actor(
    val piece: Piece,
    val white: Boolean,
    val from: Square,
    val to: Square = from,
    val start: Float = 0.25f,
    val end: Float = 0.5f,
    /** Taken at that moment. */
    val gone: Float? = null,
    /** Becomes this piece at the end of its move. */
    val becomes: Piece? = null,
)

/** A small film on the board: the special moves of the memo. */
data class Scene(val title: String, val text: String, val actors: List<Actor>, val marks: List<Square> = emptyList())

object Chess {
    private val back = listOf(Piece.ROOK, Piece.KNIGHT, Piece.BISHOP, Piece.QUEEN, Piece.KING, Piece.BISHOP, Piece.KNIGHT, Piece.ROOK)

    /** One step of the set-up: the sentence, and the pieces it lays (none for the board itself). */
    data class SetupStep(val title: String, val text: String, val pieces: Set<Piece>)

    val setup = listOf(
        SetupStep(tr("Le plateau"), tr("Chaque joueur doit avoir une case blanche en bas à droite."), emptySet()),
        SetupStep(tr("Les tours"), tr("Une dans chaque coin."), setOf(Piece.ROOK)),
        SetupStep(tr("Les cavaliers"), tr("Juste à côté des tours."), setOf(Piece.KNIGHT)),
        SetupStep(tr("Les fous"), tr("À côté des cavaliers."), setOf(Piece.BISHOP)),
        SetupStep(tr("La dame"), tr("Sur sa couleur : dame blanche sur case blanche, dame noire sur case noire."), setOf(Piece.QUEEN)),
        SetupStep(tr("Le roi"), tr("Sur la case qui reste, à côté de la dame."), setOf(Piece.KING)),
        SetupStep(tr("Les pions"), tr("Tous les huit, devant. Les blancs commencent."), setOf(Piece.PAWN)),
    )

    /** The pieces laid once the steps up to [step] are done. */
    fun laid(step: Int): List<Actor> = setup.take(step + 1).flatMap { it.pieces }.toSet().let { pieces -> start().filter { it.piece in pieces } }

    /** The starting position, with another [row] behind the pawns for Chess960. */
    fun start(row: List<Piece> = back): List<Actor> = (0..7).flatMap { file ->
        listOf(
            Actor(row[file], true, Square(file, 0)),
            Actor(Piece.PAWN, true, Square(file, 1)),
            Actor(Piece.PAWN, false, Square(file, 6)),
            Actor(row[file], false, Square(file, 7)),
        )
    }

    /** Where [piece], white and alone on the board at [from], can go. */
    fun reach(piece: Piece, from: Square): List<Square> {
        val straight = listOf(1 to 0, -1 to 0, 0 to 1, 0 to -1)
        val diagonal = listOf(1 to 1, 1 to -1, -1 to 1, -1 to -1)
        fun step(moves: List<Pair<Int, Int>>) = moves.map { (f, r) -> Square(from.file + f, from.rank + r) }.filter { it.inside }
        fun slide(moves: List<Pair<Int, Int>>) = moves.flatMap { (f, r) ->
            (1..7).map { Square(from.file + f * it, from.rank + r * it) }.takeWhile { it.inside }
        }
        return when (piece) {
            Piece.KING -> step(straight + diagonal)
            Piece.QUEEN -> slide(straight + diagonal)
            Piece.ROOK -> slide(straight)
            Piece.BISHOP -> slide(diagonal)
            Piece.KNIGHT -> step(listOf(1 to 2, 2 to 1, 2 to -1, 1 to -2, -1 to -2, -2 to -1, -2 to 1, -1 to 2))
            Piece.PAWN -> step(if (from.rank == 1) listOf(0 to 1, 0 to 2) else listOf(0 to 1))
        }
    }

    private fun white(piece: Piece, from: String, to: String = from, start: Float = 0.25f, end: Float = 0.5f, becomes: Piece? = null) =
        Actor(piece, true, Square.of(from), Square.of(to), start, end, becomes = becomes)

    private fun black(piece: Piece, from: String, to: String = from, start: Float = 0.25f, end: Float = 0.5f, gone: Float? = null) =
        Actor(piece, false, Square.of(from), Square.of(to), start, end, gone)

    val scenes = listOf(
        Scene(
            tr("Le roque"),
            tr("Le roi avance de deux cases vers une tour, et la tour passe de l'autre côté. Possible si ni l'un ni l'autre n'a bougé, si rien n'est entre eux, et si le roi n'est pas en échec, ne traverse pas et n'arrive pas sur une case attaquée."),
            listOf(white(Piece.KING, "e1", "g1", 0.2f, 0.42f), white(Piece.ROOK, "h1", "f1", 0.42f, 0.64f), white(Piece.ROOK, "a1")) +
                listOf("a2", "b2", "c2", "f2", "g2", "h2").map { white(Piece.PAWN, it) },
            listOf(Square.of("g1"), Square.of("f1")),
        ),
        Scene(
            tr("La prise en passant"),
            tr("Un pion avance de deux cases et arrive juste à côté du tien ? Prends-le comme s'il n'avait avancé que d'une. C'est tout de suite, ou jamais."),
            listOf(black(Piece.PAWN, "d7", "d5", 0.15f, 0.35f, gone = 0.66f), white(Piece.PAWN, "e5", "d6", 0.48f, 0.68f)),
            listOf(Square.of("d6")),
        ),
        Scene(
            tr("La promotion"),
            tr("Un pion qui arrive au bout devient une dame, une tour, un fou ou un cavalier, au choix. Presque toujours une dame."),
            listOf(white(Piece.PAWN, "c7", "c8", 0.25f, 0.5f, becomes = Piece.QUEEN), black(Piece.KING, "g6"), white(Piece.KING, "g3")),
            listOf(Square.of("c8")),
        ),
        Scene(
            tr("Échec et mat"),
            tr("Le roi est attaqué, il ne peut ni fuir, ni être protégé, et la pièce qui l'attaque ne peut pas être prise : c'est gagné."),
            listOf(white(Piece.ROOK, "a1", "a8", 0.25f, 0.55f), white(Piece.KING, "g1"), black(Piece.KING, "g8")) +
                listOf("f7", "g7", "h7").map { black(Piece.PAWN, it) },
            listOf(Square.of("g8")),
        ),
        Scene(
            tr("Le pat"),
            tr("Le joueur qui doit jouer n'est pas en échec mais n'a plus aucun coup possible : partie nulle. À éviter quand tu gagnes !"),
            listOf(white(Piece.QUEEN, "c2", "c7", 0.25f, 0.55f), white(Piece.KING, "e4"), black(Piece.KING, "a8")),
            listOf(Square.of("a7"), Square.of("b7"), Square.of("b8")),
        ),
    )

    /** A Chess960 row: bishops on opposite colours, and the king between the rooks. */
    fun shuffled(random: Random = Random.Default): List<Piece> {
        val row = arrayOfNulls<Piece>(8)
        row[random.nextInt(4) * 2] = Piece.BISHOP
        row[random.nextInt(4) * 2 + 1] = Piece.BISHOP
        fun free() = row.indices.filter { row[it] == null }
        row[free().random(random)] = Piece.QUEEN
        repeat(2) { row[free().random(random)] = Piece.KNIGHT }
        free().zip(listOf(Piece.ROOK, Piece.KING, Piece.ROOK)).forEach { (i, piece) -> row[i] = piece }
        return row.map { it!! }
    }

    /** How many of [piece] a side starts with, so can lose. */
    fun count(piece: Piece): Int = if (piece == Piece.PAWN) 8 else back.count { it == piece }

    /** What the pieces taken are worth. */
    fun worth(taken: Map<Piece, Int>): Int = taken.entries.sumOf { (piece, n) -> piece.points * n }
}
