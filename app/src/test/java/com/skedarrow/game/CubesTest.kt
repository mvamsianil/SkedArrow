package com.skedarrow.game

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.stream.IntStream
import kotlin.random.Random

class CubesTest {
    /** Every level can be solved, whatever the order, because no cube waits for itself. Runs on all cores. */
    @Test
    fun everyLevelCanBeSolvedAndGetsHarder() {
        val levels = IntStream.rangeClosed(1, CubeLevels.TOTAL).parallel().mapToObj { n ->
            val start = System.nanoTime()
            val b = CubeLevels.board(n)
            val ms = (System.nanoTime() - start) / 1_000_000
            val rounds = b.rounds()
            assertTrue("Level $n can't be solved", rounds > 0)
            val goal = CubeLevels.size(n)
            assertTrue("Level $n, ${CubeLevels.model(n).name}: ${b.count} cubes instead of $goal", b.count in goal * 7 / 10..goal * 13 / 10)
            assertTrue("Level $n, ${CubeLevels.model(n).name}: ${b.w} x ${b.h} x ${b.d}", maxOf(b.w, b.h, b.d) <= CubeBoard.MAX_SIDE)
            intArrayOf(n, b.count, b.free().size, rounds, ms.toInt())
        }.toList()
        fun share(from: Int, to: Int) = levels.filter { it[0] in from..to }.let { l -> l.sumOf { it[2] }.toDouble() / l.sumOf { it[1] } }
        assertTrue(share(951, 1000) < share(1, 50) / 2)
        for (r in listOf(1..50, 251..300, 501..550, 751..800, 951..1000)) levels.filter { it[0] in r }.let { l ->
            println("Levels $r: ${l.map { it[1] }.average().toInt()} cubes, ${l.map { it[2] }.average().toInt()} free, ${l.map { it[3] }.average().toInt()} rounds, ${l.maxOf { it[4] }} ms at most")
        }
    }

    @Test
    fun anyOrderClearsTheModel() {
        for (n in listOf(1, 77, 500)) repeat(5) { seed ->
            val b = CubeLevels.board(n)
            val rnd = Random(seed)
            while (b.count > 0) b.remove(b.free().random(rnd))
        }
    }

    @Test
    fun levelsStayTheSame() {
        assertEquals(CubeLevels.board(42).encode(), CubeLevels.board(42).encode())
        assertNotEquals(CubeLevels.board(42).encode(), CubeLevels.board(43).encode())
        for (n in 2..CubeLevels.TOTAL) assertTrue("Level $n", CubeLevels.model(n) !== CubeLevels.model(n - 1))
    }

    @Test
    fun boardsAreStoredWithEveryCube() {
        val b = CubeLevels.board(CubeLevels.TOTAL)
        repeat(100) { b.remove(b.free().first()) }
        val back = CubeBoard.decode(b.encode())
        assertEquals(b.count, back.count)
        assertEquals(b.encode(), back.encode())
        for (c in b.cubes()) back[c.x, c.y, c.z]!!.let { assertEquals(c.dir, it.dir); assertEquals(c.color, it.color) }
    }
}
