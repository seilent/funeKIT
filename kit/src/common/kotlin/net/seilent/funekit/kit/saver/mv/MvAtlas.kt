package net.seilent.funekit.kit.saver.mv

import net.seilent.funekit.Kit
import net.seilent.funekit.fx
import net.seilent.funekit.gen.Tok
import net.seilent.funekit.kit.art.KitImage
import net.seilent.funekit.kit.saver.BITS
import net.seilent.funekit.kit.saver.SaverGlyphs
import net.seilent.funekit.kit.saver.SaverRect
import kotlin.concurrent.Volatile
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToLong

private const val Q = 32
private const val D = 45
private const val TOP = 255
private const val UNREACHED = 0xFFFF
private const val BYTE = 0xFF
private const val TWO = 2
private const val MID = 0.5
private const val CAP_MIN = 64
private const val DIV_BITS = 24
private const val PAGE = 4096
private const val HALF_COV = 128

internal const val MV_CELL_DIV = 2
internal val mvLevels = max(TWO, (fx(Tok.mvBlurLevels) shr BITS).toInt())

internal class MvPlace(val page: Int, val x0: Int, val y0: Int, val x1: Int, val y1: Int)

internal class MvAtlas(val g: List<MvGlyph>, val ink: SaverRect) {
    var pill = SaverRect.NONE
    var line = 0
    var cut = 0
    var pad = 0
    var shade = 0
    var ring0 = 0.0
    var ring1 = 0.0
    var low0 = 0.0
    var low1 = 0.0
    val rad = IntArray(mvLevels)
    var cells = true
    var unit = IntArray(0)
    var ubox: List<SaverRect> = emptyList()
    var rules: List<SaverRect> = emptyList()
    var inkX0 = Int.MAX_VALUE
    var inkX1 = Int.MIN_VALUE
    var boxX0 = Int.MAX_VALUE
    var boxX1 = Int.MIN_VALUE
    var snapped = false
    var failed = false
    var pages: List<KitImage> = emptyList()
    var lw = 0
    var lh = 0
    var cov: MvPlace? = null
    var ring: MvPlace? = null
    val cell = Array(mvLevels) { arrayOfNulls<MvPlace>(0) }
    var hcell = arrayOfNulls<MvPlace>(0)
    val whole = arrayOfNulls<MvPlace>(mvLevels)

    @Volatile
    var done = false
}

internal class MvCov(val a: ByteArray, val w: Int, val h: Int, val stride: Int, val x: Int, val y: Int)

private class MvCell(val px: ByteArray, val w: Int, val h: Int)

private fun ub(b: Byte): Int = b.toInt() and BYTE

internal fun mvRing(a: ByteArray, w: Int, h: Int, r0: Double, r1: Double): ByteArray {
    val d = CharArray(a.size) { (if (a[it].toInt() != 0) (TOP - ub(a[it])) * Q / TOP else UNREACHED).toChar() }
    fun relax(i: Int, j: Int, c: Int) {
        val v = d[j].code + c
        if (v < d[i].code) d[i] = v.toChar()
    }
    for (y in 0 until h) for (x in 0 until w) {
        val i = y * w + x
        if (x > 0) relax(i, i - 1, Q)
        if (y > 0) {
            relax(i, i - w, Q)
            if (x > 0) relax(i, i - w - 1, D)
            if (x + 1 < w) relax(i, i - w + 1, D)
        }
    }
    for (y in h - 1 downTo 0) for (x in w - 1 downTo 0) {
        val i = y * w + x
        if (x + 1 < w) relax(i, i + 1, Q)
        if (y + 1 < h) {
            relax(i, i + w, Q)
            if (x + 1 < w) relax(i, i + w + 1, D)
            if (x > 0) relax(i, i + w - 1, D)
        }
    }
    val out = ByteArray(a.size)
    for (i in out.indices) {
        val t = d[i].code / Q.toDouble()
        val v = if (t <= r0) TOP.toDouble() else if (t >= r1) 0.0 else TOP * (r1 - t) / (r1 - r0)
        out[i] = max(ub(a[i]).toLong(), v.roundToLong()).toByte()
    }
    return out
}

internal fun mvBlur(p: ByteArray, w: Int, h: Int, r: Int) {
    if (r <= 0 || w <= 0 || h <= 0) return
    val t = ByteArray(p.size)
    val col = LongArray(w)
    val inv = (1L shl DIV_BITS) / (TWO * r + 1) + 1
    fun div(sum: Long): Byte = (sum * inv shr DIV_BITS).toByte()
    for (pass in 0 until TWO) {
        for (y in 0 until h) {
            val o = y * w
            var sum = 0L
            for (i in 0 until min(r, w)) sum += ub(p[o + i])
            for (i in 0 until w) {
                if (i + r < w) sum += ub(p[o + i + r])
                if (i - r - 1 >= 0) sum -= ub(p[o + i - r - 1])
                t[o + i] = div(sum)
            }
        }
        col.fill(0L)
        for (i in 0 until min(r, h)) for (x in 0 until w) col[x] += ub(t[i * w + x]).toLong()
        for (y in 0 until h) {
            if (y + r < h) for (x in 0 until w) col[x] += ub(t[(y + r) * w + x]).toLong()
            if (y - r - 1 >= 0) for (x in 0 until w) col[x] -= ub(t[(y - r - 1) * w + x]).toLong()
            for (x in 0 until w) p[y * w + x] = div(col[x])
        }
    }
}

private fun put(p: ByteArray, w: Int, h: Int, c: MvCov, x0: Int, y0: Int) {
    for (y in 0 until c.h) for (x in 0 until c.w) {
        val v = ub(c.a[y * c.stride + x])
        val px = x0 + x
        val py = y0 + y
        if (v == 0 || px < 0 || py < 0 || px >= w || py >= h) continue
        val i = py * w + px
        if (v > ub(p[i])) p[i] = v.toByte()
    }
}

private fun half(t: ByteArray, cw: Int, ch: Int, r: Int): MvCell {
    val w = (cw + MV_CELL_DIV - 1) / MV_CELL_DIV
    val h = (ch + MV_CELL_DIV - 1) / MV_CELL_DIV
    val px = ByteArray(w * h)
    for (y in 0 until h) for (x in 0 until w) {
        var sum = 0
        for (dy in 0 until MV_CELL_DIV) for (dx in 0 until MV_CELL_DIV) {
            val u = x * MV_CELL_DIV + dx
            val v = y * MV_CELL_DIV + dy
            if (u < cw && v < ch) sum += ub(t[v * cw + u])
        }
        px[y * w + x] = (sum / (MV_CELL_DIV * MV_CELL_DIV)).toByte()
    }
    if (r > 0) mvBlur(px, w, h, max(1, r / MV_CELL_DIV))
    return MvCell(px, w, h)
}

private fun covOf(glyphs: SaverGlyphs, q: MvGlyph): MvCov? {
    val g = glyphs.rasterOnce(q.face, q.px, q.gid, q.angle != 0) ?: return null
    val raster = Kit.host.raster
    val b = g.image
    val buf = raster.alpha8Bytes(b)
    val c = MvCov(buf, raster.width(b), raster.height(b), raster.stride(b), g.x, g.y)
    raster.free(b)
    return c
}

internal fun mvCovs(g: List<MvGlyph>, glyphs: SaverGlyphs): List<MvCov>? {
    val r = ArrayList<MvCov>(g.size)
    for (q in g) r += covOf(glyphs, q) ?: return null
    return r
}

internal fun mvInk(j: MvAtlas, r: List<MvCov>, mate: List<MvGlyph>, glyphs: SaverGlyphs) {
    fun ink(q: MvGlyph, c: MvCov) {
        j.boxX0 = min(j.boxX0, q.box.x0)
        j.boxX1 = max(j.boxX1, q.box.x1)
        for (y in 0 until c.h) for (x in 0 until c.w) {
            if (ub(c.a[y * c.stride + x]) < HALF_COV) continue
            j.inkX0 = min(j.inkX0, q.ox + c.x + x)
            j.inkX1 = max(j.inkX1, q.ox + c.x + x + 1)
        }
    }
    for (k in j.g.indices) if (k < r.size) ink(j.g[k], r[k])
    for (q in mate) ink(q, covOf(glyphs, q) ?: continue)
}

internal fun mvBuild(j: MvAtlas, r: List<MvCov>) {
    val pad = j.pad
    val lw = j.ink.x1 - j.ink.x0 + TWO * pad
    val lh = j.ink.y1 - j.ink.y0 + TWO * pad
    if (lw <= 0 || lh <= 0 || r.size != j.g.size) return
    val ox = pad - j.ink.x0
    val oy = pad - j.ink.y0
    val a = ByteArray(lw * lh)
    for (k in j.g.indices) {
        val c = r[k]
        put(a, lw, lh, c, j.g[k].ox + c.x + ox, j.g[k].oy + c.y + oy)
    }
    val p = j.pill
    if (!p.empty) {
        val x0 = (p.x0 + ox).toDouble()
        val x1 = (p.x1 + ox).toDouble()
        val cy = (p.y0 + p.y1) / TWO.toDouble() + oy
        val rad = (p.y1 - p.y0) / TWO.toDouble()
        val half = j.line / TWO.toDouble()
        for (y in max(0, p.y0 + oy) until min(lh, p.y1 + oy)) for (x in max(0, p.x0 + ox) until min(lw, p.x1 + ox)) {
            val sx = x + MID
            val sy = y + MID
            val qx = min(max(sx, x0 + rad), x1 - rad)
            val d = hypot(sx - qx, sy - cy) - (rad - half)
            val v = ((half + MID - abs(d)).coerceIn(0.0, 1.0) * TOP).roundToLong().toInt()
            val i = y * lw + x
            if (v > ub(a[i])) a[i] = v.toByte()
        }
    }
    val b = mvRing(a, lw, lh, j.ring0, j.ring1)
    if (j.cut in 1 until lh && (j.low0 != j.ring0 || j.low1 != j.ring1)) {
        val o = mvRing(a, lw, lh, j.low0, j.low1)
        o.copyInto(b, j.cut * lw, j.cut * lw)
    }
    val cells = ArrayList<MvCell>()
    val n = if (j.cells) j.ubox.size else 0
    val lead = if (j.cells) mvLevels - 1 else 0
    val of = Array(n) { ArrayList<Int>() }
    for (k in j.g.indices) if (k < j.unit.size && j.unit[k] < n) of[j.unit[k]].add(k)
    if (j.cells) for (lv in 1 until mvLevels) cells += half(a, lw, lh, j.rad[lv])
    for (lv in 1..mvLevels) for (u in 0 until n) {
        val ubx = j.ubox[u]
        val cw = ubx.x1 - ubx.x0 + TWO * pad
        val ch = ubx.y1 - ubx.y0 + TWO * pad
        var t = ByteArray(cw * ch)
        for (k in of[u]) {
            val c = r[k]
            put(t, cw, ch, c, j.g[k].ox + c.x - ubx.x0 + pad, j.g[k].oy + c.y - ubx.y0 + pad)
        }
        if (lv == mvLevels) t = mvRing(t, cw, ch, j.ring0, j.ring1)
        cells += half(t, cw, ch, if (lv < mvLevels) j.rad[lv] else 0)
    }
    val heights = arrayListOf(lh)
    var page = 0
    var y = lh
    if (y + lh > PAGE) {
        page++
        heights += 0
        y = 0
    }
    val cov = MvPlace(0, 0, 0, lw, lh)
    val ring = MvPlace(page, 0, y, lw, y + lh)
    y += lh
    heights[page] = max(heights[page], y)
    val cap = max(lw, CAP_MIN)
    var x = 0
    var row = 0
    var wide = lw
    val at = arrayOfNulls<MvPlace>(cells.size)
    for (k in cells.indices) {
        val c = cells[k]
        if (x > 0 && x + c.w > cap) {
            x = 0
            y += row
            row = 0
        }
        if (y + c.h > PAGE) {
            page++
            heights += 0
            x = 0
            y = 0
            row = 0
        }
        at[k] = MvPlace(page, x, y, x + c.w, y + c.h)
        heights[page] = max(heights[page], y + c.h)
        x += c.w
        row = max(row, c.h)
        wide = max(wide, x)
    }
    val bufs = Array(heights.size) { ByteArray(wide * heights[it]) }
    fun copy(to: MvPlace, s: ByteArray, sw: Int, sh: Int) {
        val d = bufs[to.page]
        for (yy in 0 until sh) s.copyInto(d, (to.y0 + yy) * wide + to.x0, yy * sw, yy * sw + sw)
    }
    copy(cov, a, lw, lh)
    copy(ring, b, lw, lh)
    for (lv in 1 until mvLevels) j.cell[lv] = arrayOfNulls(n)
    j.hcell = arrayOfNulls(n)
    for (k in cells.indices) {
        val c = at[k] ?: continue
        copy(c, cells[k].px, cells[k].w, cells[k].h)
        val lv = if (k < lead) 0 else 1 + (k - lead) / n
        when {
            k < lead -> j.whole[1 + k] = c
            lv < mvLevels -> j.cell[lv][(k - lead) % n] = c
            else -> j.hcell[(k - lead) % n] = c
        }
    }
    j.lw = lw
    j.lh = lh
    j.cov = cov
    j.ring = ring
    j.pages = List(bufs.size) { Kit.host.raster.alpha8(bufs[it], wide, heights[it]) }
}
