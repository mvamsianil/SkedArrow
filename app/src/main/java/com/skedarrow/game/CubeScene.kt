package com.skedarrow.game

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PointF
import android.graphics.RectF
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Turns, draws and picks the cubes of a 3D puzzle. There is no perspective, so cubes can be drawn from back to front
 * by the depth of their middles and always cover each other correctly.
 */
class CubeScene {
    /** A cube on its way out. */
    class Flyer(val cube: Cube, val start: Long)

    /** What is marked while drawing. */
    class Marks(val bumped: Int = -1, val bump: Float = 0f, val blockers: Set<Int> = emptySet(), val hint: Int = -1)

    private var board = CubeBoard(1, 1, 1)
    /** How the model is turned. The rows are the screen's right, up and towards-the-player, in model directions. */
    private var rot = FloatArray(9)
    private var midX = 0f
    private var midY = 0f
    private val area = RectF()
    /** How far the farthest corner is from the middle, in every direction and only sideways. */
    private var radius = 1f
    private var wide = 1f
    private var scale = 1f
    var zoom = 1f
        private set
    private var panX = 0f
    private var panY = 0f
    private val size get() = scale * zoom
    /** How wide a cube is, in pixels. */
    val width get() = size

    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val matrix = Matrix()
    private val values = FloatArray(9).also { it[8] = 1f }
    private val head = Path().apply { moveTo(0.12f, -0.2f); lineTo(0.42f, 0f); lineTo(0.12f, 0.2f); close() }
    // For each direction: where it goes on the screen, and how much it points at the player.
    private val sx = FloatArray(6)
    private val sy = FloatArray(6)
    private val sz = FloatArray(6)
    private val shades = IntArray(6 * CubeArt.COLORS.size)
    private val edges = IntArray(6 * CubeArt.COLORS.size)
    private var order = LongArray(0)

    /** Shows a model from the front, a little from above and from the side. */
    fun show(b: CubeBoard) {
        board = b
        seenFor = emptyList()
        radius = 1f
        wide = 1f
        for (c in b.cubes()) {
            val x = abs(c.x - (b.w - 1) / 2f) + 0.5f
            val y = abs(c.y - (b.h - 1) / 2f) + 0.5f
            val z = abs(c.z - (b.d - 1) / 2f) + 0.5f
            radius = max(radius, sqrt(x * x + y * y + z * z))
            wide = max(wide, hypot(x, z))
        }
        stand(-0.6f)
        zoom = 1f
        panX = 0f
        panY = 0f
        stop()
        fit()
    }

    fun layout(r: RectF) {
        area.set(r)
        fit()
    }

    private fun fit() {
        midX = area.centerX()
        midY = area.centerY()
        // The height always fits. The width is a little more than fits in every position, and tall models lying down are too wide.
        scale = min(1.07f * area.width() / (2 * max(wide, radius * 0.75f)), area.height() / (2 * radius))
        clampPan()
    }

    // ---- turning ----

    /** Puts the model upright, turned by [yaw] and seen a little from above. */
    fun stand(yaw: Float) {
        rot = floatArrayOf(1f, 0f, 0f, 0f, 1f, 0f, 0f, 0f, 1f)
        turn(yaw, 0.45f)
    }

    /** Turns the model [yaw] around the screen's vertical axis and [pitch] around the horizontal one. */
    fun turn(yaw: Float, pitch: Float) {
        val r = rot
        val c = cos(yaw); val s = sin(yaw)
        for (i in 0..2) { val x = r[i]; val z = r[6 + i]; r[i] = c * x + s * z; r[6 + i] = -s * x + c * z }
        val d = cos(pitch); val t = sin(pitch)
        for (i in 0..2) { val y = r[3 + i]; val z = r[6 + i]; r[3 + i] = d * y - t * z; r[6 + i] = t * y + d * z }
        square(r)
    }

    /** Turns the model clockwise on the screen. */
    fun roll(by: Float) {
        val r = rot
        val c = cos(by); val s = sin(by)
        for (i in 0..2) { val x = r[i]; val y = r[3 + i]; r[i] = c * x + s * y; r[3 + i] = c * y - s * x }
        square(r)
    }

    /** Keeps the rows at right angles and at length 1, so rounding errors don't add up. */
    private fun square(r: FloatArray) {
        fun norm(o: Int) { val l = sqrt(r[o] * r[o] + r[o + 1] * r[o + 1] + r[o + 2] * r[o + 2]); for (i in 0..2) r[o + i] /= l }
        norm(0)
        val dot = r[0] * r[3] + r[1] * r[4] + r[2] * r[5]
        for (i in 0..2) r[3 + i] -= dot * r[i]
        norm(3)
        r[6] = r[1] * r[5] - r[2] * r[4]; r[7] = r[2] * r[3] - r[0] * r[5]; r[8] = r[0] * r[4] - r[1] * r[3]
    }

    private var spinX = 0f
    private var spinY = 0f

    /** Lets the model turn on after a finger has let go, at this speed per ms. */
    fun spin(x: Float, y: Float) { spinX = x; spinY = y }

    fun stop() {
        spinX = 0f
        spinY = 0f
        target = null
    }

    private class Pose(val rot: FloatArray, val panX: Float, val panY: Float)

    /** Where the model is going by itself, for a hint. */
    private var target: Pose? = null
    private var from = Pose(FloatArray(9), 0f, 0f)
    private var turnStart = 0L

    val moving get() = target != null || abs(spinX) >= SLOW || abs(spinY) >= SLOW

    /** Moves on by [dt] ms. */
    fun animate(now: Long, dt: Float) {
        val to = target
        if (to != null) {
            val t = ((now - turnStart) / 450f).coerceIn(0f, 1f)
            val e = t * t * (3 - 2 * t)
            rot = FloatArray(9) { from.rot[it] + (to.rot[it] - from.rot[it]) * e }.also(::square)
            panX = from.panX + (to.panX - from.panX) * e
            panY = from.panY + (to.panY - from.panY) * e
            if (t == 1f) target = null
        } else if (moving) {
            turn(spinX * dt, spinY * dt)
            val slow = Math.pow(0.994, dt.toDouble()).toFloat()
            spinX *= slow
            spinY *= slow
        }
    }

    // ---- zooming ----

    fun pan(dx: Float, dy: Float) {
        panX += dx
        panY += dy
        clampPan()
    }

    /** Zooms by [factor], and keeps what is at the point where it is. Cubes can always get at least [large] pixels wide. */
    fun zoomBy(factor: Float, x: Float, y: Float, large: Float) {
        val to = (zoom * factor).coerceIn(0.7f, max(4f, large / scale))
        val f = to / zoom
        zoom = to
        panX += (x - midX - panX) * (1 - f)
        panY += (y - midY - panY) * (1 - f)
        clampPan()
    }

    fun whole() {
        zoom = 1f
        panX = 0f
        panY = 0f
    }

    private fun clampPan() {
        val limit = radius * scale * max(0f, zoom - 0.95f)
        panX = panX.coerceIn(-limit, limit)
        panY = panY.coerceIn(-limit, limit)
    }

    // ---- where things are ----

    private fun facing(d: Dir3) = rot[6] * d.dx + rot[7] * d.dy + rot[8] * d.dz

    private fun depth(x: Float, y: Float, z: Float) = rot[6] * x + rot[7] * y + rot[8] * z

    private fun screenX(x: Float, y: Float, z: Float) =
        midX + panX + size * (rot[0] * (x - (board.w - 1) / 2f) + rot[1] * (y - (board.h - 1) / 2f) + rot[2] * (z - (board.d - 1) / 2f))

    private fun screenY(x: Float, y: Float, z: Float) =
        midY + panY - size * (rot[3] * (x - (board.w - 1) / 2f) + rot[4] * (y - (board.h - 1) / 2f) + rot[5] * (z - (board.d - 1) / 2f))

    /** The middle of a cube on the screen. */
    fun at(c: Cube) = PointF(screenX(c.x.toFloat(), c.y.toFloat(), c.z.toFloat()), screenY(c.x.toFloat(), c.y.toFloat(), c.z.toFloat()))

    /** The front cube at a point on the screen, or null. */
    fun pick(x: Float, y: Float): Cube? = pick(x, y, board.cubes())

    private fun pick(x: Float, y: Float, cubes: List<Cube>): Cube? {
        var best: Cube? = null
        var most = -Float.MAX_VALUE
        for (c in cubes) {
            val a = c.x.toFloat(); val b = c.y.toFloat(); val e = c.z.toFloat()
            val depth = depth(a, b, e)
            if (depth <= most) continue
            if (inCube((x - screenX(a, b, e)) / size, (screenY(a, b, e) - y) / size)) { best = c; most = depth }
        }
        return best
    }

    /** True if the ray at ([u], [v]) from the middle of a cube goes through it. */
    private fun inCube(u: Float, v: Float): Boolean {
        if (abs(u) > 0.87f || abs(v) > 0.87f) return false
        var near = -9f
        var far = 9f
        for (i in 0..2) {
            val o = rot[i] * u + rot[3 + i] * v
            val d = rot[6 + i]
            if (abs(d) < 1e-5f) { if (abs(o) > 0.5f) return false else continue }
            val a = (-0.5f - o) / d; val b = (0.5f - o) / d
            near = max(near, min(a, b)); far = min(far, max(a, b))
        }
        return near <= far
    }

    /** Where the player sees a side of [c] that shows its direction, or null. */
    private fun visible(c: Cube, cubes: List<Cube>): PointF? {
        for (n in Dir3.entries) {
            // The side at the back is blank.
            if (n.dx == -c.dir.dx && n.dy == -c.dir.dy && n.dz == -c.dir.dz) continue
            if (facing(n) < 0.35f || board.beside(c, n) != null) continue
            val x = screenX(c.x + n.dx * 0.49f, c.y + n.dy * 0.49f, c.z + n.dz * 0.49f)
            val y = screenY(c.x + n.dx * 0.49f, c.y + n.dy * 0.49f, c.z + n.dz * 0.49f)
            if (pick(x, y, cubes) === c) return PointF(x, y)
        }
        return null
    }

    private var seen: List<Pair<Cube, PointF>> = emptyList()
    /** What [seen] belongs to. The screen reader asks for it again and again. */
    private var seenFor: List<Float> = emptyList()

    /** All cubes whose direction can be seen within the screen area, with a point to tap. */
    fun visible(): List<Pair<Cube, PointF>> {
        val now = rot.toList() + listOf(panX, panY, size, midX, midY, board.count.toFloat())
        if (now != seenFor) {
            val cubes = board.cubes()
            seen = cubes.mapNotNull { c -> visible(c, cubes)?.takeIf { area.contains(it.x, it.y) }?.let { c to it } }
            seenFor = now
        }
        return seen
    }

    /** The cube for a hint: one whose arrow can be seen now, if there is one. */
    fun choose(free: List<Cube>): Cube? {
        val cubes = board.cubes()
        return free.firstOrNull { c -> visible(c, cubes)?.let { area.contains(it.x, it.y) } == true } ?: free.firstOrNull()
    }

    /** Turns and moves the model until the player sees which way [c] points. Tries small turns first. */
    fun lookAt(c: Cube, now: Long) {
        stop()
        val start = Pose(rot.copyOf(), panX, panY)
        val cubes = board.cubes()
        if (visible(c, cubes) == null && !search(c, cubes, start.rot)) {
            // A cube that can leave can always be seen from where it's going.
            rot = facingRotation(c.dir)
        }
        val p = at(c)
        val insideX = area.width() * 0.4f
        val insideY = area.height() * 0.4f
        if (abs(p.x - midX) > insideX || abs(p.y - midY) > insideY) { panX -= p.x - midX; panY -= p.y - midY; clampPan() }
        target = Pose(rot, panX, panY)
        from = start
        rot = start.rot.copyOf()
        panX = start.panX
        panY = start.panY
        turnStart = now
    }

    private fun search(c: Cube, cubes: List<Cube>, start: FloatArray): Boolean {
        for (step in 1..12) for (k in 0 until 12) {
            rot = start.copyOf()
            val a = k * PI / 6
            turn((cos(a) * step * 0.26).toFloat(), (sin(a) * step * 0.26).toFloat())
            if (visible(c, cubes) != null) return true
        }
        return false
    }

    /** The turn at which [d] points at the player. */
    private fun facingRotation(d: Dir3): FloatArray {
        val f = floatArrayOf(d.dx.toFloat(), d.dy.toFloat(), d.dz.toFloat())
        val up = if (d.dy == 0) floatArrayOf(0f, 1f, 0f) else floatArrayOf(0f, 0f, 1f)
        val right = floatArrayOf(up[1] * f[2] - up[2] * f[1], up[2] * f[0] - up[0] * f[2], up[0] * f[1] - up[1] * f[0])
        return right + up + f
    }

    /** Which way [c] flies for someone who looks at the screen, for the screen reader. */
    fun way(c: Cube): String {
        val x = rot[0] * c.dir.dx + rot[1] * c.dir.dy + rot[2] * c.dir.dz
        val y = rot[3] * c.dir.dx + rot[4] * c.dir.dy + rot[5] * c.dir.dz
        val z = facing(c.dir)
        val most = max(abs(x), max(abs(y), abs(z)))
        return when (most) {
            abs(x) -> if (x > 0) "right" else "left"
            abs(y) -> if (y > 0) "up" else "down"
            else -> if (z > 0) "towards you" else "away from you"
        }
    }

    // ---- drawing ----

    private fun shade(color: Int, light: Float) =
        Color.rgb((Color.red(color) * light).toInt(), (Color.green(color) * light).toInt(), (Color.blue(color) * light).toInt())

    /** Prepares what is the same for all cubes. The light stays with the player and comes from the top right. */
    private fun prepare() {
        for (n in Dir3.entries) {
            val i = n.ordinal
            val r = rot[0] * n.dx + rot[1] * n.dy + rot[2] * n.dz
            val u = rot[3] * n.dx + rot[4] * n.dy + rot[5] * n.dz
            sx[i] = r * size
            sy[i] = -u * size
            sz[i] = facing(n)
            val light = 0.8f + 0.2f * (0.3f * r + 0.8f * u + 0.65f * sz[i]).coerceIn(0f, 1f)
            for (k in CubeArt.COLORS.indices) {
                shades[i * CubeArt.COLORS.size + k] = shade(CubeArt.COLORS[k], light)
                edges[i * CubeArt.COLORS.size + k] = shade(CubeArt.COLORS[k], light * 0.5f)
            }
        }
    }

    /**
     * Draws all cubes that are left and the [flyers]. [dp] is the size of one dp. Colours of the marks: [alert] for
     * what is in the way, [glow] for the hint. Without [arrows] it's only the model.
     */
    fun draw(
        c: Canvas, now: Long, dp: Float, flyers: List<Flyer> = emptyList(), marks: Marks = Marks(), alert: Int = 0, glow: Int = 0,
        arrows: Boolean = true
    ) {
        prepare()
        val cubes = board.cubes()
        val total = cubes.size + flyers.size
        if (order.size < total) order = LongArray(total)
        // The depth in the upper half and the place in the list in the lower one, so that plain numbers can be sorted.
        fun key(depth: Float, i: Int) = (((depth + 1000f) * 100_000f).toLong() shl 20) or i.toLong()
        for (i in cubes.indices) {
            val q = cubes[i]
            val s = if (q.id == marks.bumped) marks.bump else 0f
            order[i] = key(depth(q.x + q.dir.dx * s, q.y + q.dir.dy * s, q.z + q.dir.dz * s), i)
        }
        flyers.forEachIndexed { i, f ->
            val s = flown(f, now)
            val d = f.cube.dir
            order[cubes.size + i] = key(depth(f.cube.x + d.dx * s, f.cube.y + d.dy * s, f.cube.z + d.dz * s).coerceIn(-900f, 900f), cubes.size + i)
        }
        order.sort(0, total)
        for (k in 0 until total) {
            val i = (order[k] and 0xFFFFF).toInt()
            if (i >= cubes.size) {
                val f = flyers[i - cubes.size]
                val alpha = (255 * (1 - (now - f.start) / FLY_MS)).toInt().coerceIn(0, 255)
                drawCube(c, f.cube, flown(f, now), alpha, true, 0, dp, arrows)
            } else {
                val q = cubes[i]
                val mark = if (q.id in marks.blockers) alert else if (q.id == marks.hint) glow else 0
                val bumped = q.id == marks.bumped
                drawCube(c, q, if (bumped) marks.bump else 0f, 255, bumped, mark, dp, arrows, marks.bumped)
            }
        }
    }

    private fun flown(f: Flyer, now: Long): Float { val t = (now - f.start) / 1000f; return 6f * t + 22f * t * t }

    /** The direction to the right of [d], for someone who stands on side [n]. */
    private val across = Array(6) { n -> IntArray(6) { d -> cross(Dir3.entries[n], Dir3.entries[d]) } }

    private fun cross(a: Dir3, b: Dir3): Int {
        val x = a.dy * b.dz - a.dz * b.dy; val y = a.dz * b.dx - a.dx * b.dz; val z = a.dx * b.dy - a.dy * b.dx
        return Dir3.entries.indexOfFirst { it.dx == x && it.dy == y && it.dz == z }
    }

    private fun drawCube(
        c: Canvas, q: Cube, shift: Float, alpha: Int, alone: Boolean, mark: Int, dp: Float, arrows: Boolean, bumped: Int = -1
    ) {
        val x = q.x + q.dir.dx * shift
        val y = q.y + q.dir.dy * shift
        val z = q.z + q.dir.dz * shift
        val cx = screenX(x, y, z)
        val cy = screenY(x, y, z)
        if (cx < area.left - size || cx > area.right + size || cy < area.top - size || cy > area.bottom + size) return
        for (side in Dir3.entries) {
            val n = side.ordinal
            if (sz[n] < 0.01f) continue
            if (!alone) {
                val beside = board.beside(q, side)
                if (beside != null && beside.id != bumped) continue // covered
            }
            val along = across[n][q.dir.ordinal] >= 0
            val u = if (along) q.dir.ordinal else if (side.dy != 0) 0 else 2
            val v = across[n][u]
            // A side is a square that the matrix moves into place, which is much faster than drawing new shapes.
            values[0] = sx[u]; values[1] = sx[v]; values[2] = cx + sx[n] / 2
            values[3] = sy[u]; values[4] = sy[v]; values[5] = cy + sy[n] / 2
            matrix.setValues(values)
            c.save()
            c.concat(matrix)
            val color = n * CubeArt.COLORS.size + q.color
            fill.color = if (mark != 0) mark else edges[color]
            fill.alpha = alpha
            c.drawRect(-0.5f, -0.5f, 0.5f, 0.5f, fill)
            val edge = 0.5f - ((if (mark != 0) 2.4f else 0.6f) * dp / size).coerceAtMost(if (mark != 0) 0.12f else 0.04f)
            fill.color = shades[color]
            fill.alpha = alpha
            c.drawRect(-edge, -edge, edge, edge, fill)
            if (arrows) {
                fill.color = Color.BLACK
                fill.alpha = alpha
                if (along) {
                    c.drawRect(-0.4f, -0.055f, 0.13f, 0.055f, fill)
                    c.drawPath(head, fill)
                } else if (n == q.dir.ordinal) {
                    c.drawCircle(0f, 0f, 0.12f, fill)
                }
            }
            c.restore()
        }
    }

    companion object {
        /** How long a cube takes to fly off. */
        const val FLY_MS = 800f
        private const val SLOW = 0.00005f
    }
}
