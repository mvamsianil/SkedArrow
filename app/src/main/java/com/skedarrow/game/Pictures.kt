package com.skedarrow.game

import kotlin.math.sqrt
import kotlin.random.Random

/** A picture made of pixels. Each row has one letter per pixel, which stands for a colour, and a dot where it's empty. */
class Picture(val name: String, pixels: String) {
    private val grid = pixels.split('\n').map { it.trim() }.filter { it.isNotEmpty() }
    val rows = grid.size
    val cols = grid[0].length
    /** The colour of each pixel, row by row. */
    private val colors by lazy { IntArray(cols * rows) { COLORS.getValue(grid[it / cols][it % cols]) } }
    /** Number of coloured pixels. */
    val size get() = colors.count { it != 0 }

    /** The colour of a pixel, or 0 if it's empty. */
    fun color(x: Int, y: Int): Int = colors[y * cols + x]

    private companion object {
        val COLORS = mapOf(
            '.' to 0,
            'r' to 0xFFF2545B.toInt(),
            'd' to 0xFFC23A4B.toInt(),
            'w' to 0xFFF4F1E8.toInt(),
            'o' to 0xFFFF9A3C.toInt(),
            'k' to 0xFF7480A8.toInt(),
            'b' to 0xFF5BB8FF.toInt(),
            'c' to 0xFF9AD8FF.toInt(),
            'y' to 0xFFFFD44D.toInt(),
            'g' to 0xFF4FC27A.toInt(),
            'n' to 0xFFB98252.toInt(),
            't' to 0xFFE2B07A.toInt(),
            'p' to 0xFFFF9FB8.toInt(),
            'v' to 0xFFB48BFF.toInt(),
            'u' to 0xFF8A63E0.toInt(),
            'l' to 0xFFB8DC5A.toInt(),
            's' to 0xFFAAB4C8.toInt(),
            'm' to 0xFF4FD0C4.toInt(),
            'f' to 0xFFFFD3AE.toInt(),
            'e' to 0xFF3A9C6B.toInt(),
            'a' to 0xFFA56A42.toInt(),
            'i' to 0xFF6C8CF5.toInt()
        )
    }
}

/**
 * The boards of the picture mode. Every piece has the colour of its pixel. They are drawn in [PICTURE_ART].
 */
object Pictures {
    /** Share of the pixels that get a piece. With all of them, boards could be cleared from the outside in. */
    private const val FILL = 0.85
    private const val PLANES = 0.18
    /** Boards to build. The one that's furthest from being cleared from the outside in is kept. */
    private const val CANDIDATES = 15
    private const val ATTEMPTS = 400
    /** Gives an album where the types are well mixed. */
    private const val SHUFFLE = 158_573

    val ALL = PICTURE_ART

    /** Pictures on a page of the album. */
    const val PER_PAGE = 9

    /** The places in [ALL] in the order of the album, where the types are mixed. */
    val ORDER: List<Int> = ALL.indices.shuffled(Random(SHUFFLE))
    private val position = IntArray(ALL.size).also { for ((i, n) in ORDER.withIndex()) it[n] = i }
    val PAGES = (ALL.size + PER_PAGE - 1) / PER_PAGE

    fun board(index: Int): Board {
        val picture = ALL[index]
        val rnd = Random(index * 7919L + 53_000_017L)
        return (1..CANDIDATES).map { build(picture, rnd) }.minBy { it.ringness() }
    }

    /**
     * Places the pieces in reverse removal order: each one can leave past those already there. Removing a piece never
     * blocks another, so the board can be solved from every state.
     */
    private fun build(picture: Picture, rnd: Random): Board {
        val cells = (0 until picture.cols * picture.rows).filter { picture.color(it % picture.cols, it / picture.cols) != 0 }
        val goal = (cells.size * FILL).toInt()
        repeat(ATTEMPTS) {
            val board = Board(picture.cols, picture.rows)
            // Starts around two or three pixels and grows from there.
            val seeds = List(2 + rnd.nextInt(2)) { cells.random(rnd) }
            val late = cells.associateWith { c -> seeds.minOf { distance(it, c, picture.cols) } + rnd.nextDouble() * 3 }
            var left = cells.sortedBy { late.getValue(it) }
            var planes = 0
            var moved = true
            while (moved && board.count < goal) {
                moved = false
                val next = ArrayList<Int>()
                for (c in left) {
                    if (board.count == goal) break
                    val piece = if (rnd.nextDouble() < 1 - FILL) null else piece(board, c, planes < cells.size * PLANES, rnd)
                    if (piece == null) { next += c; continue }
                    board.place(piece)
                    if (piece.plane) planes++
                    moved = true
                }
                left = next
            }
            if (board.count == goal) return board
        }
        error("No board for ${picture.name}")
    }

    private fun distance(a: Int, b: Int, cols: Int): Double {
        val dx = (a % cols - b % cols).toDouble()
        val dy = (a / cols - b / cols).toDouble()
        return sqrt(dx * dx + dy * dy)
    }

    /** A piece for [cell] that can leave the board as it is now, preferably across a long way. */
    private fun piece(board: Board, cell: Int, planeAllowed: Boolean, rnd: Random): Arrow? {
        val x = cell % board.cols
        val y = cell / board.cols
        val options = Dir.entries.sortedByDescending { d ->
            val way = when (d) {
                Dir.UP -> y
                Dir.DOWN -> board.rows - 1 - y
                Dir.LEFT -> x
                Dir.RIGHT -> board.cols - 1 - x
            }
            way + rnd.nextDouble() * 7
        }
        fun inWay(d: Dir) = board.ahead(Arrow(cell, x, y, d), 2).size
        val free = options.firstOrNull { inWay(it) == 0 }
        val jump = if (planeAllowed) options.firstOrNull { inWay(it) == 1 } else null
        return when {
            jump != null && (free == null || rnd.nextDouble() < 0.2) -> Arrow(cell, x, y, jump, plane = true)
            free != null -> Arrow(cell, x, y, free)
            else -> null
        }
    }

    /** The next picture in the album that isn't [cleared], or -1 if the album is full. */
    fun next(from: Int, cleared: (Int) -> Boolean): Int =
        ORDER.indices.map { ORDER[(position[from] + 1 + it) % ORDER.size] }.firstOrNull { !cleared(it) } ?: -1

    /** The pictures on a [page] of the album, counted from 0, as places in [ALL]. */
    fun page(page: Int): List<Int> = ORDER.drop(page * PER_PAGE).take(PER_PAGE)

    /** The page of the album where the picture at [index] is. */
    fun pageOf(index: Int): Int = position[index] / PER_PAGE

    /** The number in the album of the picture at [index], from 1. */
    fun number(index: Int): Int = position[index] + 1
}
