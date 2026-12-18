package net.seilent.funekit.kit.saver

import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import kotlinx.atomicfu.locks.SynchronizedObject
import kotlinx.atomicfu.locks.synchronized
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelChildren
import kotlinx.coroutines.launch
import net.seilent.funekit.Kit
import net.seilent.funekit.kit.art.KitImage
import net.seilent.funekit.kit.stack.DrawRecord
import net.seilent.funekit.kit.stack.Mark
import kotlin.coroutines.CoroutineContext
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

private const val TWO = 2

internal interface SaverPainter {
    fun tile(c: Canvas, img: KitImage, x: Float, y: Float, a: Int)
    fun glyphAlpha(a: Int)
    fun glyph(c: Canvas, img: KitImage, x: Float, y: Float)
    fun shifted(src: KitImage, w: Int, h: Int, l: Float, t: Float, r: Float, b: Float): KitImage
    fun turned(src: KitImage, w: Int, h: Int, half: Float, deg: Float, tx: Float, ty: Float, side: Float): KitImage
}

internal class SaverInk(val painter: SaverPainter) {
    val range = IntArray(TWO)
    val glyphs = IntArray(TWO)
    val quads = ArrayList<Quad>()
}

class SaverTiles(private val s: SaverScenes, work: CoroutineContext, private val onMade: () -> Unit = {}) {
    private val job = SupervisorJob()
    private val scope = CoroutineScope(work + job)
    private val lock = SynchronizedObject()
    private val raster = Kit.host.raster
    private val made = HashMap<SaverTile, Array<SaverRaster>>()
    private val asked = HashSet<SaverTile>()
    private var source: ImageBitmap? = null
    private var pixels: KitImage? = null

    init {
        s.tileSet = this
    }

    internal var builds = 0
        private set

    fun ask(t: SaverTile) {
        synchronized(lock) {
            if (t in made || !asked.add(t)) return
        }
        val px = t.slot?.pixels
        scope.launch {
            val b = build(t, px)
            val kept = synchronized(lock) { asked.remove(t).also { if (it) made[t] = b } }
            if (kept) onMade()
        }
    }

    fun drop() {
        job.cancelChildren()
        synchronized(lock) {
            made.clear()
            asked.clear()
            source = null
            pixels = null
        }
    }

    internal fun of(t: SaverTile, j: Int): SaverRaster? = synchronized(lock) { made[t]?.get(j) }

    internal fun holds(a: ImageBitmap): Boolean = synchronized(lock) { made.keys.any { it.art === a } || asked.any { it.art === a } }

    internal fun retain(lanes: List<Lane>) {
        synchronized(lock) {
            made.keys.retainAll { k -> lanes.any { it.tile == k || it.swap == k } }
            asked.retainAll { k -> lanes.any { it.tile == k || it.swap == k } }
            if (source != null && lanes.none { it.tile?.art === source }) {
                source = null
                pixels = null
            }
        }
    }

    internal fun release(t: SaverTile, lanes: List<Lane>) {
        if (holds(lanes, t)) return
        synchronized(lock) {
            made.remove(t)
            asked.remove(t)
        }
    }

    private fun holds(lanes: List<Lane>, t: SaverTile): Boolean {
        for (i in lanes.indices) if (lanes[i].tile == t || lanes[i].swap == t) return true
        return false
    }

    private fun full(a: ImageBitmap): KitImage {
        synchronized(lock) { pixels?.takeIf { source === a }?.let { return it } }
        val px = IntArray(a.width * a.height)
        a.readPixels(px)
        val b = raster.fromArgb(px, a.width, a.height)
        synchronized(lock) {
            source = a
            pixels = b
        }
        return b
    }

    private fun build(t: SaverTile, px: IntArray?): Array<SaverRaster> {
        val slot = t.slot ?: return phases(full(requireNotNull(t.art)), t)
        val n = slot.side
        val pixels = requireNotNull(px)
        return when (val form = cutForm(n, t.w, t.h, t.angle, true)) {
            Cut.Area -> areaPhases(pixels, n, n, t)
            Cut.BoxArea -> {
                val (bw, bh) = requireNotNull(boxOf(form, t.w, t.h))
                val box = IntArray(bw * bh)
                areaInto(pixels, n, n, bw, bh, 0, 0) { y, row -> row.copyInto(box, y * bw) }
                areaPhases(box, bw, bh, t)
            }
            Cut.BoxUp, Cut.BoxTurn -> {
                val (bw, bh) = requireNotNull(boxOf(form, t.w, t.h))
                val box = raster.argb(bw, bh)
                areaInto(pixels, n, n, bw, bh, 0, 0) { y, row -> raster.writeRow(box, row, y) }
                phases(box, t).also { raster.free(box) }
            }
            Cut.Tile -> raster.fromArgb(pixels, n, n).let { b -> phases(b, t).also { raster.free(b) } }
        }
    }

    private fun phases(src: KitImage, t: SaverTile): Array<SaverRaster> {
        synchronized(lock) { builds++ }
        return Array(PHASES) { j -> phase(src, t, wrap(j * t.dx, PHASES), wrap(j * t.dy, PHASES)) }
    }

    private fun areaPhases(src: IntArray, sw: Int, sh: Int, t: SaverTile): Array<SaverRaster> {
        synchronized(lock) { builds++ }
        return Array(PHASES) { j -> areaPhase(src, sw, sh, t, wrap(j * t.dx, PHASES), wrap(j * t.dy, PHASES)) }
    }

    private fun areaPhase(src: IntArray, sw: Int, sh: Int, t: SaverTile, qx: Int, qy: Int): SaverRaster {
        val b = raster.argb(t.w + (if (qx != 0) 1 else 0), t.h + (if (qy != 0) 1 else 0))
        areaInto(src, sw, sh, t.w, t.h, (qx * ONE / PHASES).toInt(), (qy * ONE / PHASES).toInt()) { y, row -> raster.writeRow(b, row, y) }
        return SaverRaster(b, 0, -t.h)
    }

    private fun phase(src: KitImage, t: SaverTile, qx: Int, qy: Int): SaverRaster {
        val sx = qx / PHASES.toFloat()
        val sy = qy / PHASES.toFloat()
        val painter = s.ink.painter
        if (t.angle == 0) {
            val b = painter.shifted(src, t.w + (if (qx != 0) 1 else 0), t.h + (if (qy != 0) 1 else 0), sx, sy, t.w + sx, t.h + sy)
            return SaverRaster(b, 0, -t.h)
        }
        val bw = ((t.w * ROOT2 + ONE - 1) shr BITS).toInt()
        val d = rnd(t.w * R)
        val half = (t.w * HALF).toFloat() / ONE
        val b = painter.turned(src, bw + (if (qx != 0) 1 else 0), bw + (if (qy != 0) 1 else 0), half, turn(t.angle), (bw * HALF).toFloat() / ONE + sx, (bw * HALF).toFloat() / ONE + sy, t.w.toFloat())
        return SaverRaster(b, (if (t.angle > 0) d else 0) - (bw shr 1), (if (t.angle > 0) 0 else -d) - (bw shr 1))
    }
}

internal fun turn(angle: Int): Float = if (angle == UP) -UP.toFloat() else angle.toFloat()

private fun paintAlpha(a: Int): Int = min(a, TOP_ALPHA)

private fun seen(angle: Int, ox: Int, oy: Int, b: SaverRect, w: Float, h: Float): Boolean {
    val x0: Int
    val y0: Int
    val x1: Int
    val y1: Int
    when (angle) {
        0 -> {
            x0 = ox + b.x0
            y0 = oy + b.y0
            x1 = ox + b.x1
            y1 = oy + b.y1
        }
        UP -> {
            x0 = ox + b.y0
            y0 = oy - b.x1
            x1 = ox + b.y1
            y1 = oy - b.x0
        }
        else -> {
            val r = max(abs(b.x0), abs(b.x1)) + max(abs(b.y0), abs(b.y1))
            x0 = ox - r
            y0 = oy - r
            x1 = ox + r
            y1 = oy + r
        }
    }
    return x1 >= 0 && y1 >= 0 && x0 <= w && y0 <= h
}

private fun laneName(s: SaverScenes, i: Int): String {
    val spec = s.lanes[i].spec
    var k = 0
    for (x in s.specs) {
        if (x === spec) break
        if (x.scene == spec.scene) k++
    }
    return "saver.${spec.scene.name.lowercase()}${laneId(spec.scene, k)}"
}

private fun record(s: SaverScenes, i: Int, now: Long, rec: DrawRecord, kind: Mark, a: Int, q: ArrayList<Quad>) {
    s.quadsOf(s.lanes[i], now, q)
    if (q.isEmpty()) return
    var x0 = Int.MAX_VALUE
    var y0 = Int.MAX_VALUE
    var x1 = Int.MIN_VALUE
    var y1 = Int.MIN_VALUE
    for (k in q) for (c in k.p) {
        x0 = min(x0, c.x)
        y0 = min(y0, c.y)
        x1 = max(x1, c.x)
        y1 = max(y1, c.y)
    }
    val sub = SUB.toFloat()
    rec.box(laneName(s, i), kind, Rect(x0 / sub, y0 / sub, x1 / sub, y1 / sub), a / A256.toFloat())
}

fun DrawScope.saverLanes(s: SaverScenes, now: Long, rec: DrawRecord?) {
    val ink = s.ink
    val text = s.glyphs
    for (pass in 0..1) {
        val tiles = pass == 1
        for (i in s.lanes.indices) {
            val l = s.lanes[i]
            if ((l.spec.src == Src.Art) != tiles || !s.laneIn(l, now)) continue
            val a = s.alpha(l, now)
            if (a <= 0) continue
            val k = s.stepsNow(l, now)
            val fx4 = l.rest.x * PHASES + k * l.dir.x
            val fy4 = l.rest.y * PHASES + k * l.dir.y
            val px = fdiv(fx4, PHASES)
            val py = fdiv(fy4, PHASES)
            val qx = fx4 - px * PHASES
            val qy = fy4 - py * PHASES
            val angle = l.spec.angle
            if (tiles) {
                val t = l.tile ?: continue
                val r = s.tileSet?.of(t, wrap(k, PHASES)) ?: continue
                drawIntoCanvas { c -> ink.painter.tile(c, r.image, (px + r.x).toFloat(), (py + r.y).toFloat(), paintAlpha(a)) }
                if (rec != null) record(s, i, now, rec, Mark.Glyph, a, ink.quads)
                continue
            }
            s.laneCopyRange(l, now, ink.range)
            val textPx = l.t.st.px
            val sign = if (l.spec.speed >= 0) 1 else -1
            drawIntoCanvas { c ->
                ink.painter.glyphAlpha(paintAlpha(a))
                for (copy in ink.range[0]..ink.range[1]) {
                    s.laneCopyGlyphs(l, copy, l.t.g, ink.glyphs)
                    val off = sign * s.laneCopyOff(l, copy).toInt()
                    for (j in ink.glyphs[0] until ink.glyphs[1]) {
                        val g = l.t.g[j]
                        if (g.box.empty) continue
                        val u = g.ox - off
                        val v = g.oy
                        val ox: Int
                        val oy: Int
                        when (angle) {
                            0 -> {
                                ox = px + u
                                oy = py + v
                            }
                            UP -> {
                                ox = px + v
                                oy = py - u
                            }
                            DIAG -> {
                                ox = px + rnd((u - v).toLong() * R)
                                oy = py + rnd((u + v).toLong() * R)
                            }
                            else -> {
                                ox = px + rnd((u + v).toLong() * R)
                                oy = py + rnd((v - u).toLong() * R)
                            }
                        }
                        if (!seen(angle, ox, oy, g.box, size.width, size.height)) continue
                        val r = text.raster(g.face, textPx, g.gid, angle, qx, qy) ?: continue
                        ink.painter.glyph(c, r.image, (ox + r.x).toFloat(), (oy + r.y).toFloat())
                    }
                }
            }
            if (rec != null) record(s, i, now, rec, Mark.Text, a, ink.quads)
        }
    }
}
