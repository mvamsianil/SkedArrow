package com.skedarrow.game

import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.ceil
import kotlin.math.max

/** A model made of cubes: the colour of each place, or -1 where it's empty. Places are counted along x, then y, then z. */
class Voxels(val w: Int, val h: Int, val d: Int, val color: IntArray) {
    val count = color.count { it >= 0 }
}

/**
 * A model made of round and square solids, from which cubes of any size can be cut. That's how the same model works
 * with 60 and with 1000 cubes. x goes right, y up and z to the front.
 */
class CubeModel(val name: String, build: Builder.() -> Unit) {
    /** [paint] only colours cubes that are there already. */
    private class Solid(
        val color: Int, val paint: Boolean, val x0: Double, val x1: Double, val y0: Double, val y1: Double, val z0: Double, val z1: Double,
        /** The last value is half the size of a cube: nothing may get thinner than that. */
        val inside: (Double, Double, Double, Double) -> Boolean
    )

    enum class Axis { X, Y, Z }

    class Builder {
        internal val solids = ArrayList<Any>()
        private var mirrored = false
        private var painting = false

        private fun add(c: Char, x0: Double, x1: Double, y0: Double, y1: Double, z0: Double, z1: Double, inside: (Double, Double, Double, Double) -> Boolean) {
            val color = CubeArt.KEYS.indexOf(c)
            require(color >= 0)
            solids += Solid(color, painting, x0, x1, y0, y1, z0, z1, inside)
            if (mirrored) solids += Solid(color, painting, -x1, -x0, y0, y1, z0, z1) { x, y, z, p -> inside(-x, y, z, p) }
        }

        /** Adds everything in [block] on the left as well. */
        fun both(block: Builder.() -> Unit) { mirrored = true; block(); mirrored = false }

        /** Everything in [block] only colours what's there. */
        fun paint(block: Builder.() -> Unit) { painting = true; block(); painting = false }

        fun box(c: Char, x0: Double, x1: Double, y0: Double, y1: Double, z0: Double, z1: Double) {
            fun within(v: Double, a: Double, b: Double, p: Double) = abs(v - (a + b) / 2) <= max((b - a) / 2, p) + EPS
            add(c, x0, x1, y0, y1, z0, z1) { x, y, z, p -> within(x, x0, x1, p) && within(y, y0, y1, p) && within(z, z0, z1, p) }
        }

        fun ball(c: Char, x: Double, y: Double, z: Double, rx: Double, ry: Double = rx, rz: Double = rx) {
            add(c, x - rx, x + rx, y - ry, y + ry, z - rz, z + rz) { px, py, pz, p ->
                val a = (px - x) / max(rx, p * THIN); val b = (py - y) / max(ry, p * THIN); val e = (pz - z) / max(rz, p * THIN)
                a * a + b * b + e * e <= 1 + EPS
            }
        }

        /** A round bar along [axis] from [from] to [to]. [u] and [v] are its middle on the two other axes, in the order x, y, z. */
        fun rod(c: Char, axis: Axis, from: Double, to: Double, u: Double, v: Double, r: Double, end: Double = r) {
            val m = max(r, end)
            fun inside(a: Double, b: Double, e: Double, p: Double): Boolean {
                if (abs(a - (from + to) / 2) > max((to - from) / 2, p) + EPS) return false
                val t = ((a - from) / (to - from)).coerceIn(0.0, 1.0)
                val radius = max(r + (end - r) * t, p * THIN)
                return (b - u) * (b - u) + (e - v) * (e - v) <= radius * radius + EPS
            }
            when (axis) {
                Axis.X -> add(c, from, to, u - m, u + m, v - m, v + m) { x, y, z, p -> inside(x, y, z, p) }
                Axis.Y -> add(c, u - m, u + m, from, to, v - m, v + m) { x, y, z, p -> inside(y, x, z, p) }
                Axis.Z -> add(c, u - m, u + m, v - m, v + m, from, to) { x, y, z, p -> inside(z, x, y, p) }
            }
        }

        /** A flat shape, seen from the front, that goes from [z0] to [z1]. */
        fun flat(c: Char, x0: Double, x1: Double, y0: Double, y1: Double, z0: Double, z1: Double, shape: (Double, Double) -> Boolean) {
            add(c, x0, x1, y0, y1, z0, z1) { x, y, z, p -> abs(z - (z0 + z1) / 2) <= max((z1 - z0) / 2, p) + EPS && shape(x, y) }
        }

        /** Any shape within the given box. */
        fun solid(c: Char, x0: Double, x1: Double, y0: Double, y1: Double, z0: Double, z1: Double, shape: (Double, Double, Double) -> Boolean) {
            add(c, x0, x1, y0, y1, z0, z1) { x, y, z, _ -> shape(x, y, z) }
        }
    }

    private val solids by lazy { Builder().apply(build).solids.map { it as Solid } }

    /** The model with about [goal] cubes. */
    fun voxels(goal: Int): Voxels {
        var small = 0.05
        var large = 5.0
        var best = cut(small)!!
        repeat(18) {
            val middle = (small + large) / 2
            val v = cut(middle, goal * 3)
            if (v == null || v.count > goal) large = middle else small = middle
            if (v != null && abs(v.count - goal) < abs(best.count - goal)) best = v
        }
        return best
    }

    /** Cuts the model into cubes, [scale] of them per unit, or returns null if that's far more than [most]. */
    private fun cut(scale: Double, most: Int = Int.MAX_VALUE): Voxels? {
        val p = 0.5 / scale
        fun low(v: Double) = floor(v * scale).toInt() - 1
        fun high(v: Double) = ceil(v * scale).toInt() + 1
        val x0 = low(solids.minOf { it.x0 }); val y0 = low(solids.minOf { it.y0 }); val z0 = low(solids.minOf { it.z0 })
        val w = high(solids.maxOf { it.x1 }) - x0 + 1; val h = high(solids.maxOf { it.y1 }) - y0 + 1; val d = high(solids.maxOf { it.z1 }) - z0 + 1
        if (w.toLong() * h * d > most * 12L + 4000) return null
        val color = IntArray(w * h * d) { -1 }
        for (s in solids) {
            for (k in max(0, low(s.z0) - z0)..minOf(d - 1, high(s.z1) - z0)) for (j in max(0, low(s.y0) - y0)..minOf(h - 1, high(s.y1) - y0)) {
                for (i in max(0, low(s.x0) - x0)..minOf(w - 1, high(s.x1) - x0)) {
                    val at = (k * h + j) * w + i
                    if (s.paint && color[at] < 0) continue
                    if (s.inside((i + x0) / scale, (j + y0) / scale, (k + z0) / scale, p)) color[at] = s.color
                }
            }
        }
        return trim(w, h, d, color)
    }

    /** Leaves out loose cubes and the empty space around the model. */
    private fun trim(w: Int, h: Int, d: Int, color: IntArray): Voxels {
        val part = IntArray(color.size)
        val stack = IntArray(color.size)
        var parts = 0
        var largest = 0
        var most = 0
        for (from in color.indices) {
            if (color[from] < 0 || part[from] != 0) continue
            parts++
            var top = 0
            var size = 0
            stack[top++] = from
            part[from] = parts
            while (top > 0) {
                val c = stack[--top]
                size++
                val x = c % w; val y = c / w % h; val z = c / (w * h)
                fun visit(there: Boolean, n: Int) { if (there && color[n] >= 0 && part[n] == 0) { part[n] = parts; stack[top++] = n } }
                visit(x > 0, c - 1); visit(x < w - 1, c + 1)
                visit(y > 0, c - w); visit(y < h - 1, c + w)
                visit(z > 0, c - w * h); visit(z < d - 1, c + w * h)
            }
            if (size > most) { most = size; largest = parts }
        }
        if (most == 0) return Voxels(1, 1, 1, intArrayOf(-1))
        val kept = color.indices.filter { part[it] == largest }
        val x0 = kept.minOf { it % w }; val y0 = kept.minOf { it / w % h }; val z0 = kept.minOf { it / (w * h) }
        val nw = kept.maxOf { it % w } - x0 + 1; val nh = kept.maxOf { it / w % h } - y0 + 1; val nd = kept.maxOf { it / (w * h) } - z0 + 1
        val out = IntArray(nw * nh * nd) { -1 }
        for (c in kept) out[((c / (w * h) - z0) * nh + c / w % h - y0) * nw + c % w - x0] = color[c]
        return Voxels(nw, nh, nd, out)
    }

    private companion object {
        const val EPS = 1e-6
        /** Round parts have to be a little thicker than half a cube, or they could fall between two of them. */
        const val THIN = 1.42
    }
}
