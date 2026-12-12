package net.seilent.funekit.kit.saver.mv

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.toArgb
import net.seilent.funekit.Kit
import net.seilent.funekit.fx
import net.seilent.funekit.fxInt
import net.seilent.funekit.fxMul
import net.seilent.funekit.fxProgress
import net.seilent.funekit.gen.Tok
import net.seilent.funekit.kit.Ink
import net.seilent.funekit.kit.art.KitImage
import net.seilent.funekit.kit.saver.A256
import net.seilent.funekit.kit.saver.BITS
import net.seilent.funekit.kit.saver.HALF
import net.seilent.funekit.kit.saver.ONE
import net.seilent.funekit.kit.saver.TOP_ALPHA
import net.seilent.funekit.kit.saver.easeOut
import net.seilent.funekit.kit.saver.ms
import net.seilent.funekit.kit.saver.rnd
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.roundToLong

private const val A_BITS = 8

private val wakeMs = ms(fx(Tok.motion_npWake)).toLong()
private val ruleA = rnd(fx(Tok.mvRuleA).coerceIn(0L, ONE) * TOP_ALPHA)
private val full = A256.toInt()

internal interface MvPainter {
    fun quad(
        c: Canvas, img: KitImage, x0: Int, y0: Int, x1: Int, y1: Int,
        dx0: Int, dy0: Int, dx1: Int, dy1: Int, rgb: Int, a: Int,
    )
    fun expose(gain: Int, lift: Int)
    fun ground(c: Canvas, img: KitImage, ps: MvPose, f: MvFrame, a: Int)
    fun rest(c: Canvas, img: KitImage, ps: MvPose, f: MvFrame, a: Int)
}

internal class MvQuads(private val painter: MvPainter) {
    var used = 0
    var page = 0
    private var dropped = 0
    private var peak = 0
    private var least = -1

    fun room(): Int = min(MV_OPS - used, FRAME_OPS - MV_TAIL - used - page)

    fun seen(base: Int) {
        peak = max(peak, used - base)
        least = if (least < 0) room() else min(least, room())
    }

    fun drop() {
        dropped++
    }

    fun said(): String? {
        if (least < 0) return null
        val s = "saver mv ops peak $peak least $least of $MV_OPS dropped $dropped"
        dropped = 0
        peak = 0
        least = -1
        return s
    }

    fun add(nc: Canvas, b: KitImage, x0: Int, y0: Int, x1: Int, y1: Int, x: Int, y: Int, scale: Int, rgb: Int, a: Int) {
        if (a <= 0 || x1 <= x0 || y1 <= y0) return
        if (room() <= 0) {
            dropped++
            return
        }
        used++
        painter.quad(nc, b, x0, y0, x1, y1, x + x0 * scale, y + y0 * scale, x + x1 * scale, y + y1 * scale, rgb, a)
    }
}

internal class MvPaints(val painter: MvPainter) {
    val order = IntArray(MV_SLOTS)
    val white = Ink.white.toArgb()
    val black = Color(Tok.color_black).toArgb()
    val quads = MvQuads(painter)
    var spans = IntArray(0)
    val grown = IntArray(BOX)
    var ruleMask: KitImage? = null
    val pose = MvPose()
    val expo = MvExpo()
}

private const val FRAME_OPS = 96
private const val MV_TAIL = 3
private const val MV_OPS = 92
private const val BOX = 4
private const val TWO = 2
private const val THREE = 3
private const val RIGHT = 2
private const val BOTTOM = 3

private fun groundOps(nc: Canvas, mv: SaverMv, now: Long, pos: Long, fade: Int) {
    val g = mv.ground?.image ?: return
    if (mv.cardUp(now, pos)) return
    val paints = mv.paints
    val f = mv.frame
    var a = mv.groundA(now)
    mv.expoAt(now, fade, paints.expo)
    paints.painter.expose(paints.expo.gain, paints.expo.lift)
    val mix = mv.lastMix
    val on = if (mix > 0) mix * a shr A_BITS else 0
    if (mix > 0 && a < full) a = a * (full - mix) / max(1, full - on)
    if (mix >= 0) paints.pose.set(mv.oldPose) else mv.pose(now, paints.pose)
    paints.painter.ground(nc, g, paints.pose, f, a)
    if (mix <= 0) return
    if (mv.froze) paints.pose.set(mv.nextPose) else mv.pose(now, paints.pose)
    paints.painter.ground(nc, g, paints.pose, f, on)
}

fun DrawScope.saverMvRest(mv: SaverMv, now: Long) {
    val f = mv.frame
    drawRect(Ink.bg, Offset(f.x.toFloat(), f.y.toFloat()), Size(f.w.toFloat(), f.h.toFloat()))
    val g = mv.ground?.image ?: return
    if (mv.restAt < 0) return
    val k = if (wakeMs > 0) easeOut((now - mv.restAt).coerceIn(0L, wakeMs) * ONE / wakeMs) else ONE
    val paints = mv.paints
    mv.camera.eased(mv.restFrom, k, paints.pose)
    drawIntoCanvas { c -> paints.painter.rest(c, g, paints.pose, f, mv.groundA(now)) }
}

private fun cardOps(nc: Canvas, mv: SaverMv, c: MvSlot, ca: Int) {
    val j = c.job ?: return
    if (!j.done || ca <= 0) return
    val cov = j.cov ?: return
    val ring = j.ring ?: return
    if (j.pages.isEmpty()) return
    val up = c.pick ?: return
    val low = c.lower ?: return
    val f = mv.frame
    val qd = mv.paints.quads
    val two = up.ink != low.ink || up.halo != low.halo || up.haloA != low.haloA
    val tx = f.x + c.x + j.ink.x0 - j.pad
    val ty = f.y + c.y + j.ink.y0 - j.pad
    val cut = if (two) j.cut.coerceIn(0, j.lh) else j.lh
    qd.band(nc, j, ring, 0, 0, j.lw, cut, tx, ty, up.halo, ca * up.haloA shr A_BITS)
    qd.band(nc, j, cov, 0, 0, j.lw, cut, tx, ty, up.ink, ca)
    qd.band(nc, j, ring, 0, cut, j.lw, j.lh, tx, ty, low.halo, ca * low.haloA shr A_BITS)
    qd.band(nc, j, cov, 0, cut, j.lw, j.lh, tx, ty, low.ink, ca)
}

private fun MvQuads.band(nc: Canvas, j: MvAtlas, b: MvPlace, x0: Int, y0: Int, x1: Int, y1: Int, tx: Int, ty: Int, rgb: Int, a: Int) {
    add(nc, j.pages[b.page], b.x0 + x0, b.y0 + y0, b.x0 + x1, b.y0 + y1, tx - b.x0, ty - b.y0, 1, rgb, a)
}

private fun MvQuads.strip(nc: Canvas, j: MvAtlas, b: MvPlace, x0: Int, y0: Int, x1: Int, y1: Int, tx: Int, ty: Int, rgb: Int, a: Int) {
    val ox = j.pad - j.ink.x0
    val oy = j.pad - j.ink.y0
    band(nc, j, b, x0 + ox, y0 + oy, x1 + ox, y1 + oy, tx, ty, rgb, a)
}

private fun MvQuads.cellAt(nc: Canvas, j: MvAtlas, c: MvPlace, x: Int, y: Int, rgb: Int, a: Int) {
    add(nc, j.pages[c.page], c.x0, c.y0, c.x1, c.y1, x - MV_CELL_DIV * c.x0, y - MV_CELL_DIV * c.y0, MV_CELL_DIV, rgb, a)
}

private fun MvQuads.whole(nc: Canvas, j: MvAtlas, cov: MvPlace, lv: Int, tx: Int, ty: Int, rgb: Int, a: Int) {
    val c = j.whole[lv]
    if (lv <= 0 || c == null) band(nc, j, cov, 0, 0, j.lw, j.lh, tx, ty, rgb, a) else cellAt(nc, j, c, tx, ty, rgb, a)
}

private fun grow(p: MvPaints, n: Int, x0: Int, y0: Int, x1: Int, y1: Int, reach: Int) {
    val r = p.grown
    val sp = p.spans
    r[0] = x0 - reach
    r[1] = y0 - reach
    r[RIGHT] = x1 + reach
    r[BOTTOM] = y1 + reach
    for (i in 0 until n) {
        val ox0 = sp[i * BOX]
        val oy0 = sp[i * BOX + 1]
        val ox1 = sp[i * BOX + RIGHT]
        val oy1 = sp[i * BOX + BOTTOM]
        if (ox1 <= x0) r[0] = max(r[0], (ox1 + x0) / TWO)
        if (ox0 >= x1) r[RIGHT] = min(r[RIGHT], (x1 + ox0) / TWO)
        if (oy1 <= y0 && ox1 > x0 && ox0 < x1) r[1] = max(r[1], (oy1 + y0) / TWO)
        if (oy0 >= y1 && ox1 > x0 && ox0 < x1) r[BOTTOM] = min(r[BOTTOM], (y1 + oy0) / TWO)
    }
}

private fun ruleOps(nc: Canvas, mv: SaverMv, pos: Long, a: Int) {
    var on: MvRules? = null
    val rules = mv.vert.rules
    for (i in rules.indices) {
        val r = rules[i]
        if (r.plan === mv.plan && r.picked && r.on && r.from <= pos && pos < mv.ruleEnd(r) && (on == null || r.from > on.from)) on = r
    }
    val r = on ?: return
    val pk = r.pick
    if (a <= 0) return
    val f = mv.frame
    val p = mv.paints
    val bm = p.ruleMask ?: Kit.host.raster.alpha8(ByteArray(f.h) { ruleA.toByte() }, 1, f.h).also { p.ruleMask = it }
    for (c in r.rule) {
        val y0 = max(0, c.y0)
        val y1 = min(f.h, c.y1)
        if (y0 >= y1) continue
        for (x in c.x0 until c.x1) p.quads.add(nc, bm, 0, 0, 1, y1 - y0, f.x + x, f.y + y0, 1, pk.ink, a)
    }
}

private fun lineOps(nc: Canvas, mv: SaverMv, s: MvSlot, at: Long, now: Long, a: Int) {
    val job = s.job ?: return
    val pl = s.plan ?: return
    val pk = s.pick ?: return
    if (!job.done || job.pages.isEmpty() || s.phrase < 0 || s.phrase >= pl.lines.size || a <= 0) return
    val f = mv.frame
    val p = mv.paints
    val qd = p.quads
    val l = pl.lines[s.phrase]
    var off = mv.offIn(pl, s.phrase, s.lag)
    val out = if (s.leave >= 0) mvOut(pl, s.phrase) else mv.outIn(pl, s.phrase, s.lag)
    var pos = at
    var e0 = pos - l.ms - s.lag - s.wait
    val from = (if (l.pair >= 0 && l.pair < s.phrase) pl.lines[l.pair].ms else l.ms) + s.lag
    if (s.wait > 0 && l.ms + s.lag + s.wait >= off) return
    if (s.leave >= 0) {
        val cut = l.ms + s.lag + s.cutE
        off = min(off, cut)
        pos = cut + (now - s.leave)
        e0 = pos - l.ms - s.lag - s.wait
    }
    if (s.inAt >= 0) e0 = if (s.inPos >= 0) max(e0, now - s.inAt) else e0 + s.lift
    val e = e0
    if (pos < from || pos >= off + out) return
    val lay = mvClassic.layout(s.layout)
    val scatter = lay.offsetEm > 0
    val small = s.kind == MvKind.Small && !scatter
    val lead = s.kind == MvKind.Lead
    val move = lay.moveTime
    val fadeIn = max(1L, lay.inTime)
    fun pop(q0: MvGlyph, t: Long): Long = if (t < 0) 0L else if (lead && s.lead > 0 && q0.run == 0 && !q0.sub && t < fadeIn) HALF else ONE
    val left = max(off - l.ms - s.lag - s.wait, e - max(0L, pos - off))
    val q = if (pos >= off) fxProgress(pos - off, out) else 0L
    var la = ((A256 - fxMul(A256, fxMul(q, q))) * a shr A_BITS).toInt()
    val sa = pk.haloA
    val ink = pk.ink
    val halo = pk.halo
    val going = q > 0
    val wj = s.wide
    val wide = small && s.widen && wj != null && wj.done && wj.pages.isNotEmpty() && (if (going) left else e) >= s.settle
    val j = wj?.takeIf { wide } ?: job
    val cov = j.cov ?: return
    val ring = j.ring ?: return
    val still = wide || (small && !s.widen)
    val tx = f.x + s.x + j.ink.x0 - j.pad
    val ty = f.y + s.y + j.ink.y0 - j.pad
    if (small) la = (la * e.coerceIn(0L, fadeIn) / fadeIn).toInt()
    if (!going && ((!small && e >= s.reveal) || (still && e >= 0))) {
        qd.band(nc, j, ring, 0, 0, j.lw, j.lh, tx, ty, halo, la * sa shr A_BITS)
        qd.band(nc, j, cov, 0, 0, j.lw, j.lh, tx, ty, ink, la)
        return
    }
    var settled = going && (!small || still)
    if (settled && !still) for (i in s.g.indices) if (left - s.g[i].at < move) settled = false
    if (settled) {
        val b = fxMul(fxInt(mvLevels - 1), q)
        val l0 = (b shr BITS).toInt()
        val l1 = min(l0 + 1, mvLevels - 1)
        val fr = b - fxInt(l0)
        qd.band(nc, j, ring, 0, 0, j.lw, j.lh, tx, ty, halo, la * sa shr A_BITS)
        qd.whole(nc, j, cov, l0, tx, ty, ink, la - fxMul(la.toLong(), fr).toInt())
        if (fr > 0) qd.whole(nc, j, cov, l1, tx, ty, ink, fxMul(la.toLong(), fr).toInt())
        return
    }
    if (e < 0) return
    val grow = if (small && s.widen) (s.grow * (1 - exp(-e.toDouble() / max(1L, lay.widenTime).toDouble()))).roundToLong() else 0L
    val cx = (j.ink.x0 + j.ink.x1) / TWO
    val g = s.g
    val n = g.size
    fun done(k: Int): Boolean = !small && (if (going) left else e) - g[k].at >= move
    fun head(k: Int): Boolean = !s.grouped || k == 0 || k >= j.unit.size || j.unit[k] != j.unit[k - 1]
    fun live(k: Int): Boolean = head(k) && !done(k) && (going || small || (e >= g[k].at && e - g[k].at < move))
    var moving = 0
    var runs = 0
    for (k in 0 until n) {
        if (live(k)) moving++
        if (done(k) && (k == 0 || !done(k - 1) || g[k - 1].run != g[k].run)) runs++
    }
    val cost = if (!going && (scatter || small || lead)) TWO else THREE
    val room = qd.room()
    val per = if (going) THREE else TWO
    val mode = if (room >= cost * moving + per * runs) THREE else if (room >= TWO * moving + per * runs) TWO else 1
    if (mode < THREE && moving > 0) qd.drop()
    if (small && !going && room < TWO * moving) {
        qd.drop()
        qd.band(nc, j, ring, 0, 0, j.lw, j.lh, tx, ty, halo, la * sa shr A_BITS)
        qd.band(nc, j, cov, 0, 0, j.lw, j.lh, tx, ty, ink, la)
        return
    }
    var spans = 0
    var k = 0
    while (k < n) {
        if (!done(k)) {
            k++
            continue
        }
        var ux0 = g[k].box.x0
        var uy0 = g[k].box.y0
        var ux1 = g[k].box.x1
        var uy1 = g[k].box.y1
        var b = k + 1
        while (b < n && g[b].run == g[k].run && done(b)) {
            val gb = g[b].box
            if (!gb.empty) {
                ux0 = min(ux0, gb.x0)
                uy0 = min(uy0, gb.y0)
                ux1 = max(ux1, gb.x1)
                uy1 = max(uy1, gb.y1)
            }
            b++
        }
        if ((spans + 1) * BOX > p.spans.size) p.spans = p.spans.copyOf(max(BOX, p.spans.size * TWO))
        p.spans[spans * BOX] = ux0
        p.spans[spans * BOX + 1] = uy0
        p.spans[spans * BOX + RIGHT] = ux1
        p.spans[spans * BOX + BOTTOM] = uy1
        spans++
        k = b
    }
    val ns = spans
    val walk = fxMul(fxInt(mvLevels - 1), q)
    val w0 = (walk shr BITS).toInt()
    val w1 = min(w0 + 1, mvLevels - 1)
    val wf = walk - fxInt(w0)
    val reach = min(j.pad, TWO * j.shade)
    fun part(i: Int, lv: Int, qa: Int) {
        val sp = p.spans
        val x0 = sp[i * BOX]
        val y0 = sp[i * BOX + 1]
        val x1 = sp[i * BOX + RIGHT]
        val y1 = sp[i * BOX + BOTTOM]
        val c = j.whole[lv]
        if (lv <= 0 || c == null) {
            qd.strip(nc, j, cov, x0, y0, x1, y1, tx, ty, ink, qa)
            return
        }
        grow(p, ns, x0, y0, x1, y1, j.pad)
        val r = p.grown
        val cx0 = (r[0] - j.ink.x0 + j.pad) / MV_CELL_DIV
        val cy0 = (r[1] - j.ink.y0 + j.pad) / MV_CELL_DIV
        val cx1 = (r[RIGHT] - j.ink.x0 + j.pad + MV_CELL_DIV - 1) / MV_CELL_DIV
        val cy1 = (r[BOTTOM] - j.ink.y0 + j.pad + MV_CELL_DIV - 1) / MV_CELL_DIV
        qd.add(nc, j.pages[c.page], c.x0 + cx0, c.y0 + cy0, min(c.x1, c.x0 + cx1), min(c.y1, c.y0 + cy1), tx - MV_CELL_DIV * c.x0, ty - MV_CELL_DIV * c.y0, MV_CELL_DIV, ink, qa)
    }
    for (pass in 0 until TWO) {
        val rgb = if (pass == 1) ink else halo
        for (i in 0 until ns) {
            val sp = p.spans
            val x0 = sp[i * BOX]
            val y0 = sp[i * BOX + 1]
            val x1 = sp[i * BOX + RIGHT]
            val y1 = sp[i * BOX + BOTTOM]
            if (pass == 0) {
                grow(p, ns, x0, y0, x1, y1, reach)
                val r = p.grown
                qd.strip(nc, j, ring, r[0], r[1], r[RIGHT], r[BOTTOM], tx, ty, rgb, la * sa shr A_BITS)
            } else if (!going) {
                qd.strip(nc, j, cov, x0, y0, x1, y1, tx, ty, rgb, la)
            } else {
                part(i, w0, la - fxMul(la.toLong(), wf).toInt())
                if (wf > 0) part(i, w1, fxMul(la.toLong(), wf).toInt())
            }
        }
        if (pass == 0 && mode < THREE) continue
        for (m in 0 until n) {
            if (!live(m)) continue
            val q0 = g[m]
            val t0 = (if (going) left else e) - q0.at
            val ox = if (small) rnd(fxMul(fxInt(q0.mid - cx), grow)) else 0
            val u = if (m < j.unit.size) j.unit[m] else m
            val box = if (u < j.ubox.size) j.ubox[u] else q0.box
            if (!going && (scatter || small || lead)) {
                val span = if (scatter) rnd(fxMul(lay.offsetEm, fxInt(q0.px))) else 0
                val rest = if (scatter) ONE - easeOut(fxProgress(t0, move)) else 0L
                val ga = if (scatter) (la * t0.coerceIn(0L, fadeIn) / fadeIn).toInt() else if (lead) fxMul(la.toLong(), pop(q0, t0)).toInt() else la
                val dx = ox + q0.sx * rnd(fxMul(fxInt(span), rest))
                val dy = q0.sy * rnd(fxMul(fxInt(span), rest))
                val hc = if (u < j.hcell.size) j.hcell[u] else null
                if (pass == 1) qd.strip(nc, j, cov, box.x0, box.y0, box.x1, box.y1, tx + dx, ty + dy, rgb, ga)
                else if (hc != null) qd.cellAt(nc, j, hc, f.x + s.x + box.x0 - j.pad + dx, f.y + s.y + box.y0 - j.pad + dy, rgb, ga * sa shr A_BITS)
                continue
            }
            val at0 = fxProgress(t0, move)
            var pk0 = if (going) fxMul(at0, ONE - q) else at0
            var ease = easeOut(at0)
            var mx = 0
            var my = 0
            if (scatter || small || lead) {
                pk0 = ONE - q
                ease = if (scatter) ONE * t0.coerceIn(0L, fadeIn) / fadeIn else if (small) ONE else pop(q0, t0)
                val span = if (scatter) rnd(fxMul(lay.offsetEm, fxInt(q0.px))) else 0
                val rest = if (scatter) ONE - easeOut(at0) else 0L
                mx = q0.sx * rnd(fxMul(fxInt(span), rest))
                my = q0.sy * rnd(fxMul(fxInt(span), rest))
            }
            val dx = ox + mx
            val dy = my
            val sx = f.x + s.x + box.x0 - j.pad + dx
            val sy = f.y + s.y + box.y0 - j.pad + dy
            val ga = fxMul(la.toLong(), ease).toInt()
            val b = fxMul(fxInt(mvLevels - 1), ONE - pk0)
            val l0 = if (mode == 1) rnd(b) else (b shr BITS).toInt()
            val l1 = min(l0 + 1, mvLevels - 1)
            val fr = if (mode == 1) 0L else b - fxInt(l0)
            fun level(lv: Int, qa: Int) {
                val lc = if (lv > 0 && u < j.cell[lv].size) j.cell[lv][u] else null
                if (lc == null) qd.strip(nc, j, cov, box.x0, box.y0, box.x1, box.y1, tx + dx, ty + dy, rgb, qa)
                else qd.cellAt(nc, j, lc, sx, sy, rgb, qa)
            }
            if (pass == 0) {
                level(mvLevels - 1, ga * sa shr A_BITS)
                continue
            }
            level(l0, ga - fxMul(ga.toLong(), fr).toInt())
            if (fr > 0) level(l1, fxMul(ga.toLong(), fr).toInt())
        }
    }
}

private fun old(mv: SaverMv, s: MvSlot): Boolean = s.leave >= 0 || s.plan !== mv.plan

private fun before(mv: SaverMv, x: MvSlot, y: MvSlot): Boolean = if (old(mv, x) != old(mv, y)) old(mv, x) else x.phrase < y.phrase

fun DrawScope.saverMvGround(mv: SaverMv, now: Long, shown: Float = 1f) {
    val f = mv.frame
    drawRect(Ink.bg, Offset(f.x.toFloat(), f.y.toFloat()), Size(f.w.toFloat(), f.h.toFloat()))
    if (!mv.on) return
    val pos = mv.position(now)
    val fade = (shown * full).roundToInt()
    drawIntoCanvas { c -> groundOps(c, mv, now, pos, fade) }
    val pl = mv.plan ?: return
    if (fade >= full) return
    val card = mv.open(pl, pos, mv.cardIn(now), mv.cardOn(now))
    if (card > 0) drawRect(Ink.white, Offset(f.x.toFloat(), f.y.toFloat()), Size(f.w.toFloat(), f.h.toFloat()), card / A256.toFloat())
}

fun DrawScope.saverMv(mv: SaverMv, now: Long, shown: Float = 1f) {
    val a = (shown * full).roundToInt()
    if (!mv.on || a <= 0) return
    val f = mv.frame
    val pos = mv.position(now)
    val pl = mv.plan
    if (a < full && pl != null && mv.open(pl, pos, mv.cardIn(now), mv.cardOn(now)) > 0) return
    if (pos < 0) return
    val paints = mv.paints
    val qd = paints.quads
    qd.used = if (mv.ground != null && !mv.cardUp(now, pos) && mv.lastMix > 0) TWO else 1
    val ground = qd.used
    qd.page = if (a < full) 1 else 0
    val order = paints.order
    val slots = mv.slots
    for (k in order.indices) {
        var j = k
        while (j > 0 && before(mv, slots[k], slots[order[j - 1]])) {
            order[j] = order[j - 1]
            j--
        }
        order[j] = k
    }
    drawIntoCanvas { nc ->
        mv.effects?.ops(nc, qd, pos, a, paints.white, paints.black)
        for (k in order) lineOps(nc, mv, slots[k], pos, now, a)
        ruleOps(nc, mv, pos, a)
        val inA = mv.cardFade(now)
        if (mv.cardAt >= 0) cardOps(nc, mv, mv.cardOld, a * min(mv.cardWas, full - inA) shr A_BITS)
        cardOps(nc, mv, mv.card, a * min(mv.cardA(pos), inA) shr A_BITS)
    }
    val flash = if (pl != null) mv.open(pl, pos, mv.cardIn(now), mv.cardOn(now)) * a shr A_BITS else 0
    if (flash > 0 && qd.used < MV_OPS && qd.used + qd.page < FRAME_OPS - MV_TAIL) {
        qd.used++
        drawRect(Ink.white, Offset(f.x.toFloat(), f.y.toFloat()), Size(f.w.toFloat(), f.h.toFloat()), flash / A256.toFloat())
    }
    qd.seen(ground)
}
