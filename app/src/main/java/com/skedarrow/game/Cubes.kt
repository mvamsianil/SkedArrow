package com.skedarrow.game

import kotlin.math.abs
import kotlin.random.Random

/** The six directions in a 3D puzzle: x goes right, y up, and z towards the player before the model is turned. */
enum class Dir3(val dx: Int, val dy: Int, val dz: Int, val label: String) {
    RIGHT(1, 0, 0, "right"), LEFT(-1, 0, 0, "left"), UP(0, 1, 0, "up"), DOWN(0, -1, 0, "down"),
    FRONT(0, 0, 1, "front"), BACK(0, 0, -1, "back")
}

/** A cube that flies off in the direction of its arrow. [color] is a place in [CubeArt.COLORS], and [id] is where it is. */
class Cube(val id: Int, val x: Int, val y: Int, val z: Int, val dir: Dir3, val color: Int)

/**
 * The cubes that are left of a model. A cube can leave if no other one is anywhere in its way. Taking one away never
 * blocks another.
 */
class CubeBoard(val w: Int, val h: Int, val d: Int) {
    private val grid = arrayOfNulls<Cube>(w * h * d)
    var count = 0
        private set

    operator fun get(x: Int, y: Int, z: Int): Cube? =
        if (x in 0 until w && y in 0 until h && z in 0 until d) grid[id(x, y, z)] else null

    /** The number of a place, which is also the [Cube.id] of the cube there. */
    fun id(x: Int, y: Int, z: Int) = (z * h + y) * w + x

    fun beside(c: Cube, dir: Dir3): Cube? = get(c.x + dir.dx, c.y + dir.dy, c.z + dir.dz)

    fun place(c: Cube) {
        require(c.x in 0 until w && c.y in 0 until h && c.z in 0 until d && c.id == id(c.x, c.y, c.z) && grid[c.id] == null)
        grid[c.id] = c
        count++
    }

    fun remove(c: Cube) {
        check(grid[c.id] === c)
        grid[c.id] = null
        count--
    }

    fun cubes(): List<Cube> = grid.filterNotNull()

    /** The nearest cube in the way of [c], or null if it's free. */
    fun blocker(c: Cube): Cube? {
        var x = c.x + c.dir.dx
        var y = c.y + c.dir.dy
        var z = c.z + c.dir.dz
        while (x in 0 until w && y in 0 until h && z in 0 until d) {
            grid[(z * h + y) * w + x]?.let { return it }
            x += c.dir.dx; y += c.dir.dy; z += c.dir.dz
        }
        return null
    }

    fun free(): List<Cube> = cubes().filter { blocker(it) == null }

    fun copy() = CubeBoard(w, h, d).also { b -> cubes().forEach(b::place) }

    /** Rounds needed if every free cube is taken each round, or -1 if the puzzle can't be solved. */
    fun rounds(): Int {
        val b = copy()
        var n = 0
        while (b.count > 0) {
            val free = b.free()
            if (free.isEmpty()) return -1
            free.forEach(b::remove)
            n++
        }
        return n
    }

    /** Five characters per cube: its place, its direction and its colour. */
    fun encode(): String {
        val s = StringBuilder(count * 5 + 10).append("$w.$h.$d.")
        for (c in cubes()) for (v in intArrayOf(c.x, c.y, c.z, c.dir.ordinal, c.color)) s.append(v.toString(36))
        return s.toString()
    }

    companion object {
        /** Every number in [encode] has one character, so nothing can be longer than this. */
        const val MAX_SIDE = 36

        /** Throws an [IllegalArgumentException] or [IndexOutOfBoundsException] if [s] isn't a board. */
        fun decode(s: String): CubeBoard {
            val parts = s.split(".")
            val (w, h, d) = parts.take(3).map { it.toInt() }
            require(w in 1..MAX_SIDE && h in 1..MAX_SIDE && d in 1..MAX_SIDE && parts.size == 4 && parts[3].length % 5 == 0)
            val board = CubeBoard(w, h, d)
            parts[3].chunked(5).forEach { five ->
                val v = five.map { it.digitToInt(36) }
                require(v[4] in CubeArt.COLORS.indices)
                board.place(Cube(board.id(v[0], v[1], v[2]), v[0], v[1], v[2], Dir3.entries[v[3]], v[4]))
            }
            return board
        }
    }
}

/** The levels of the 3D puzzles. Each model comes back several times, always with more cubes. */
object CubeLevels {
    const val TOTAL = 1000
    private const val FIRST = 60
    private const val LAST = 1000
    /** Share of the cubes that can leave at the start, at the first and at the last level. */
    private const val FREE_FIRST = 0.22
    private const val FREE_LAST = 0.05
    private const val CANDIDATES = 4

    /** Wrong moves allowed and hints, on every level. */
    const val HEARTS = 3
    const val HINTS = 3

    /** The levels at which each [Tier] ends. The tier is only a name here: the hearts stay the same. */
    private val ENDS = listOf(80, 200, 380, 580, 800, TOTAL)

    fun tier(level: Int): Tier = Tier.entries[ENDS.indexOfFirst { level <= it }]

    private fun progress(level: Int) = (level - 1) / (TOTAL - 1.0)

    /** About how many cubes a level has. */
    fun size(level: Int): Int = (FIRST + (LAST - FIRST) * progress(level)).toInt()

    /** The models of each round, in another order every time and never the same one twice in a row. */
    private val order: IntArray by lazy {
        val rnd = Random(60_000)
        val all = CubeArt.MODELS.indices.toList()
        val list = ArrayList<Int>()
        while (list.size < TOTAL) {
            var round = all.shuffled(rnd)
            while (list.isNotEmpty() && round.first() == list.last()) round = all.shuffled(rnd)
            list += round
        }
        IntArray(TOTAL) { list[it] }
    }

    fun model(level: Int): CubeModel = CubeArt.MODELS[order[level - 1]]

    fun board(level: Int): CubeBoard {
        val voxels = model(level).voxels(size(level))
        val rnd = Random(level * 7919L + 60_000_011L)
        val goal = (voxels.count * (FREE_FIRST + (FREE_LAST - FREE_FIRST) * progress(level))).toInt()
        return (1..CANDIDATES).map { Weaver(voxels, rnd).weave(goal) }.maxBy { it.rounds() }
    }
}

/**
 * Gives every cube of a model a direction. First the model is taken apart, and each cube gets a direction in
 * which it can leave at that moment. Then cubes that are free at the start are turned towards others, until few enough are free.
 */
private class Weaver(private val voxels: Voxels, private val rnd: Random) {
    private val w = voxels.w
    private val h = voxels.h
    private val d = voxels.d
    /** The places with a cube. */
    private val cells = voxels.color.indices.filter { voxels.color[it] >= 0 }.toIntArray()
    private val full = BooleanArray(voxels.color.size) { voxels.color[it] >= 0 }
    /** The direction of the cube at each place, or -1. */
    private val dirs = IntArray(voxels.color.size) { -1 }
    private val seen = IntArray(voxels.color.size)
    private var search = 0
    private val stack = IntArray(voxels.color.size)

    fun weave(goal: Int): CubeBoard {
        peel()
        tighten(goal)
        val board = CubeBoard(w, h, d)
        for (c in cells) {
            board.place(Cube(c, c % w, c / w % h, c / (w * h), Dir3.entries[dirs[c]], voxels.color[c]))
        }
        return board
    }

    private val steps = IntArray(6) { i -> Dir3.entries[i].let { (it.dz * h + it.dy) * w + it.dx } }
    private fun step(dir: Int) = steps[dir]

    /** How many places there are from [c] to the edge in direction [dir]. */
    private fun way(c: Int, dir: Int): Int = when (dir) {
        0 -> w - 1 - c % w
        1 -> c % w
        2 -> h - 1 - c / w % h
        3 -> c / w % h
        4 -> d - 1 - c / (w * h)
        else -> c / (w * h)
    }

    /** True if no cube that's [there] is in the way of [c]. */
    private fun open(c: Int, dir: Int, there: BooleanArray): Boolean {
        val s = step(dir)
        for (i in 1..way(c, dir)) if (there[c + s * i]) return false
        return true
    }

    /** How many places of the model are ahead of [c]. */
    private fun ahead(c: Int, dir: Int): Int {
        val s = step(dir)
        var n = 0
        for (i in 1..way(c, dir)) if (full[c + s * i]) n++
        return n
    }

    /** Takes the whole model apart. An outermost cube can always leave, so this can't get stuck. */
    private fun peel() {
        val seeds = List(2 + rnd.nextInt(2)) { cells.random(rnd) }
        fun far(c: Int) = seeds.minOf { s ->
            abs(c % w - s % w) + abs(c / w % h - s / w % h) + abs(c / (w * h) - s / (w * h))
        }
        val there = full.copyOf()
        var left = cells.map { it to far(it) + rnd.nextDouble() * 4 }.sortedByDescending { it.second }.map { it.first }
        while (left.isNotEmpty()) left = left.filter { c ->
            // Points at as many cubes that have left before as possible: they block this one until then.
            var best = -1
            var most = -1.0
            for (dir in 0..5) {
                if (!open(c, dir, there)) continue
                val score = ahead(c, dir) + rnd.nextDouble() * 1.5
                if (score > most) { most = score; best = dir }
            }
            if (best >= 0) { dirs[c] = best; there[c] = false }
            best < 0
        }
    }

    private fun tighten(goal: Int) {
        val free = cells.filter { open(it, dirs[it], full) }.shuffled(rnd)
        var count = free.size
        for (c in free) {
            if (count <= goal) return
            val dir = (0..5).shuffled(rnd).firstOrNull { !open(c, it, full) && !waitsFor(c, it) } ?: continue
            dirs[c] = dir
            count--
        }
    }

    /** True if a cube that [c] would have to wait for in direction [dir] waits for [c] itself, now or later. */
    private fun waitsFor(c: Int, dir: Int): Boolean {
        search++
        var top = 0
        fun push(from: Int, to: Int): Boolean {
            val s = step(to)
            for (i in 1..way(from, to)) {
                val at = from + s * i
                if (at == c) return true
                if (dirs[at] < 0 || seen[at] == search) continue
                seen[at] = search
                stack[top++] = at
            }
            return false
        }
        push(c, dir)
        while (top > 0) {
            val at = stack[--top]
            if (push(at, dirs[at])) return true
        }
        return false
    }
}
