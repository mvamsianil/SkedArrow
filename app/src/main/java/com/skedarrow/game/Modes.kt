package com.skedarrow.game

import kotlin.random.Random

/**
 * The boards of Zen, Strict, Pictures, Timer and the 3D puzzles. In places that take a level number, they have numbers far above the levels, so they
 * are never the board of a level.
 */
object Modes {
    /**
     * Each difficulty in Zen and each other mode has this many numbers. Boards in progress are stored under them, so
     * they can't change. That's why Super Hard, which came to Zen in 5.4.1, is after the others.
     */
    private const val ROOM = 1_000_000
    private const val STRICT = 4 * ROOM
    private const val PICTURES = 5 * ROOM
    private const val TIMER = 6 * ROOM
    private const val ZEN_SUPER_HARD = 7 * ROOM
    private const val CUBES = 8 * ROOM
    /** The difficulties in Zen. Boards of the two above them take too long to be relaxing. */
    val ZEN_TIERS = listOf(Tier.EASY, Tier.MEDIUM, Tier.HARD, Tier.SUPER_HARD)
    /** Numbers per difficulty in Timer. */
    private const val TIMER_ROOM = 100_000
    /** How hard the boards are for their tier, from 0 to 1. */
    const val PROGRESS = 0.6

    fun zen(tier: Tier, n: Int): Int {
        require(tier in ZEN_TIERS)
        return (if (tier == Tier.SUPER_HARD) ZEN_SUPER_HARD else ROOM * (tier.ordinal + 1)) + Math.floorMod(n, ROOM)
    }

    /** Any Zen board, with another difficulty than the board [after] which it comes. */
    fun randomZen(after: Int, rnd: Random = Random.Default): Int {
        val tiers = if (isZen(after)) ZEN_TIERS - tier(after) else ZEN_TIERS
        return zen(tiers.random(rnd), rnd.nextInt(ROOM))
    }

    fun strict(n: Int): Int = STRICT + Math.floorMod(n, ROOM)

    fun isZen(level: Int) = level in ROOM until STRICT || level in ZEN_SUPER_HARD until ZEN_SUPER_HARD + ROOM

    fun isStrict(level: Int) = level in STRICT until STRICT + ROOM

    /** The board of the picture at [index] in [Pictures.ALL]. */
    fun pictureBoard(index: Int): Int = PICTURES + index

    fun timer(tier: Tier, n: Int): Int = TIMER + TIMER_ROOM * tier.ordinal + Math.floorMod(n, TIMER_ROOM)

    /** The board of level [n] of the 3D puzzles, from 1 to [CubeLevels.TOTAL]. */
    fun cubeBoard(n: Int): Int = CUBES + n

    fun isCube(level: Int) = level in CUBES + 1..CUBES + CubeLevels.TOTAL

    /** Which level of the 3D puzzles [level] is. */
    fun cubeLevel(level: Int): Int = level - CUBES

    fun isPicture(level: Int) = level in PICTURES until PICTURES + Pictures.ALL.size

    fun isTimer(level: Int) = level in TIMER until TIMER + TIMER_ROOM * Tier.entries.size

    fun isMode(level: Int) = isZen(level) || isStrict(level) || isPicture(level) || isTimer(level) || isCube(level)

    /** Where the picture of [level] is in [Pictures.ALL]. */
    fun picture(level: Int): Int = level - PICTURES

    /** Pictures have no difficulty of their own. They get the hearts and hints of [Tier.HARD]. */
    fun tier(level: Int): Tier = when {
        isStrict(level) -> Tier.SUPER_HARD
        isPicture(level) -> Tier.HARD
        isCube(level) -> CubeLevels.tier(cubeLevel(level))
        isTimer(level) -> Tier.entries[(level - TIMER) / TIMER_ROOM]
        level >= ZEN_SUPER_HARD -> Tier.SUPER_HARD
        else -> ZEN_TIERS[level / ROOM - 1]
    }

    /** Wrong moves allowed on any board. Zen and Timer don't count them. */
    fun hearts(level: Int): Int = if (isStrict(level)) 1 else if (isCube(level)) CubeLevels.HEARTS else Tier.of(level).hearts

    /** Hints on any board. Zen doesn't count them. */
    fun hints(level: Int): Int = if (isStrict(level)) 0 else if (isCube(level)) CubeLevels.HINTS else Tier.of(level).hints
}

/**
 * Free hearts, earned with wins in Strict and used when the hearts run out in a level. The wins don't have to be in
 * a row. Someone who holds [MAX] keeps the wins, and gets the next heart as soon as one is used.
 */
class FreeHearts(held: Int = 0, wins: Int = 0, earned: Int = 0) {
    companion object {
        const val MAX = 3
        /** The first heart comes sooner, to show what the wins are for. */
        const val FIRST_WINS = 3
        const val WINS = 5
    }

    var held = held.coerceIn(0, MAX)
        private set
    /** Hearts earned in total. */
    var earned = earned.coerceAtLeast(0)
        private set
    /** Wins that count for the next heart. */
    var wins = wins.coerceIn(0, needed)
        private set

    val needed get() = if (earned == 0) FIRST_WINS else WINS
    val full get() = held == MAX

    /** Counts a win and returns true if it earned a heart. */
    fun won(): Boolean {
        if (wins < needed) wins++
        return collect()
    }

    fun use() {
        if (held == 0) return
        held--
        collect()
    }

    private fun collect(): Boolean {
        if (wins < needed || full) return false
        held++
        earned++
        wins = 0
        return true
    }
}

/** Earned with the daily puzzles of one month, whenever they were cleared. */
enum class Trophy(val label: String) {
    BRONZE("Bronze"), SILVER("Silver"), GOLD("Gold");

    /** Puzzles needed in a month with this many [days]. */
    fun needed(days: Int): Int = when (this) {
        BRONZE -> 10
        SILVER -> 20
        GOLD -> days
    }

    companion object {
        fun of(cleared: Int, days: Int): Trophy? = entries.lastOrNull { cleared >= it.needed(days) }

        /** The next trophy to earn, or null once the month has its gold. */
        fun next(cleared: Int, days: Int): Trophy? = entries.firstOrNull { cleared < it.needed(days) }

        /** For example "8 more for silver". */
        fun goal(cleared: Int, days: Int): String {
            val next = next(cleared, days) ?: return "Every day cleared"
            return "${next.needed(days) - cleared} more for ${next.label.lowercase()}"
        }
    }
}

/** How fast the player clears each difficulty: the time per piece of the last wins, in ms. [Countdown] uses it. */
object Pace {
    const val KEPT = 10

    /** Adds a win to the [stored] ones, oldest first. */
    fun add(stored: String?, time: Long, pieces: Int): String =
        (read(stored) + time / pieces.coerceAtLeast(1)).takeLast(KEPT).joinToString(",")

    fun read(stored: String?): List<Long> = stored.orEmpty().split(",").mapNotNull { it.toLongOrNull()?.takeIf { ms -> ms > 0 } }
}

/** The time for a board in Timer. It follows the player's own pace, so it gets shorter as they get faster. */
object Countdown {
    /** What a wrong tap costs, in ms. */
    const val PENALTY = 2000L
    /** With fewer wins than this at a difficulty, [standard] is used. */
    const val WINS = 3
    /** Extra time on top of the average. */
    private const val MARGIN = 1.15

    /** Time per piece in ms, for players whose pace isn't known yet. */
    private fun standard(tier: Tier): Long = when (tier) {
        Tier.EASY -> 1800
        Tier.MEDIUM -> 2000
        Tier.HARD -> 2300
        Tier.SUPER_HARD -> 2600
        Tier.EXTREME -> 3000
        Tier.SUPER_EXTREME -> 3300
    }

    /** The time for a board of [pieces] in ms, in whole seconds. [paces] are the ones [Pace] keeps. */
    fun limit(tier: Tier, paces: List<Long>, pieces: Int): Long {
        val pace = if (paces.size < WINS) standard(tier).toDouble() else paces.average()
        return (pace * pieces * MARGIN / 1000).toLong() * 1000 + 1000
    }
}
