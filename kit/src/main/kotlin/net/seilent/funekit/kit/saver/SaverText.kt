package net.seilent.funekit.kit.saver

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface
import android.icu.lang.UCharacter
import android.icu.lang.UCharacterEnums.ECharacterDirection
import android.icu.text.BreakIterator
import android.util.LongSparseArray
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontSynthesis
import androidx.compose.ui.text.font.FontWeight
import net.seilent.funekit.Fonts
import net.seilent.funekit.Weight
import net.seilent.funekit.gen.FontCover
import net.seilent.funekit.gen.Tok
import net.seilent.funekit.gen.Vert
import net.seilent.funekit.kit.art.AndroidImages
import net.seilent.funekit.kit.bidiIgnorable
import net.seilent.funekit.kit.cased
import net.seilent.funekit.kit.hangs
import java.text.Bidi
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.roundToInt

private const val HAN = 4
private const val OTHER = 5
private const val HALF_KANA = 6
private const val HANGUL = 7
private const val HAN_PLAIN = 8
private const val OTHER_PLAIN = 9
private const val HANGUL_PLAIN = 10
private const val SERIF = 11
private const val V_SERIF = 12
private const val V_HAN_PLAIN = 13
private const val V_OTHER_PLAIN = 14
private const val VERT_FEATURES = "vert,vrt2,vkna"
private const val STEP_NUM = 4
private const val STEP_DEN = 5
private const val TURNED = 90f
private const val TWO = 2
private const val TCY_MAX = 2
private const val FACE_BITS = 40
private const val PX_BITS = 24
private const val GID_MASK = (1L shl PX_BITS) - 1
private const val ANGLE_BITS = 44
private const val QX_BITS = 47
private const val QY_BITS = 49
private const val FULL_TURN = 360
private const val BASE_MASK = (1L shl ANGLE_BITS) - 1
private const val ARABIC = 0x0600
private const val ARABIC_END = 0x06FF
private const val ARABIC_SUP = 0x0750
private const val ARABIC_SUP_END = 0x077F
private const val ARABIC_EXT = 0x0870
private const val ARABIC_EXT_END = 0x08FF
private const val ARABIC_FORMS_A = 0xFB50
private const val ARABIC_FORMS_A_END = 0xFDFF
private const val ARABIC_FORMS_B = 0xFE70
private const val ARABIC_FORMS_B_END = 0xFEFF
private const val ARABIC_SYMBOLS = 0x10EFD
private const val ARABIC_SYMBOLS_END = 0x10EFF

private fun px64(v: Int): Int = ((v + SUB_HALF) shr SUB_BITS) * SUB

private class Face(val type: Lazy<Typeface>, val em: Float, val rise: Float, val file: Int, val vert: Boolean = false)

private class Ink(val box: SaverRect, val h: IntArray?, val v: IntArray?)

private fun joinCp(c: Int): Boolean =
    c in ARABIC..ARABIC_END || c in ARABIC_SUP..ARABIC_SUP_END || c in ARABIC_EXT..ARABIC_EXT_END ||
        c in ARABIC_FORMS_A..ARABIC_FORMS_A_END || c in ARABIC_FORMS_B..ARABIC_FORMS_B_END || c in ARABIC_SYMBOLS..ARABIC_SYMBOLS_END

private fun tailDir(d: Int): Boolean =
    d == ECharacterDirection.WHITE_SPACE_NEUTRAL || d == ECharacterDirection.BOUNDARY_NEUTRAL ||
        d == ECharacterDirection.FIRST_STRONG_ISOLATE.toInt() || d == ECharacterDirection.LEFT_TO_RIGHT_ISOLATE.toInt() ||
        d == ECharacterDirection.RIGHT_TO_LEFT_ISOLATE.toInt() || d == ECharacterDirection.POP_DIRECTIONAL_ISOLATE.toInt()

private fun sepDir(d: Int): Boolean = d == ECharacterDirection.SEGMENT_SEPARATOR || d == ECharacterDirection.BLOCK_SEPARATOR

private fun markDir(d: Int): Boolean = d == ECharacterDirection.DIR_NON_SPACING_MARK

private fun rtlDir(d: Int): Boolean =
    d == ECharacterDirection.RIGHT_TO_LEFT || d == ECharacterDirection.RIGHT_TO_LEFT_ARABIC || d == ECharacterDirection.ARABIC_NUMBER ||
        d == ECharacterDirection.RIGHT_TO_LEFT_EMBEDDING || d == ECharacterDirection.RIGHT_TO_LEFT_OVERRIDE ||
        d == ECharacterDirection.RIGHT_TO_LEFT_ISOLATE.toInt()

private fun fileOf(w: Weight): Int = when (w) {
    Weight.Light -> FontCover.FILE_SELAWKL
    Weight.SemiLight -> FontCover.FILE_SELAWKSL
    Weight.Regular -> FontCover.FILE_SELAWK
    Weight.Bold -> FontCover.FILE_SELAWKB
}

private fun vertFace(face: Int): Int = when (face) {
    SERIF -> V_SERIF
    HAN_PLAIN -> V_HAN_PLAIN
    OTHER_PLAIN -> V_OTHER_PLAIN
    else -> face
}

private fun plainLtr(s: String): Boolean {
    var i = 0
    while (i < s.length) {
        val c = s.codePointAt(i)
        if (rtlDir(UCharacter.getDirection(c))) return false
        i += Character.charCount(c)
    }
    return true
}

private class Shaped(
    text: String,
    val t: String,
    val starts: IntArray,
    val bytes: IntArray,
    val face: IntArray,
    val adv: FloatArray,
    val level: ByteArray,
    val join: BooleanArray,
    val tail: BooleanArray,
    val sep: BooleanArray,
    val base: Byte,
) : SaverLayout(text) {
    fun end(k: Int): Int = if (k + 1 < starts.size) starts[k + 1] else t.length
}

class SaverText(fonts: FontFamily.Resolver, private val hanMinPx: Float) : SaverGlyphs {
    private val lock = Any()
    private val cjk = lazy { fonts.resolve(Fonts.cjk, FontWeight.Normal, FontStyle.Normal, FontSynthesis.None).value as Typeface }
    private val hangul = lazy { fonts.resolve(Fonts.hangul, FontWeight.Normal, FontStyle.Normal, FontSynthesis.None).value as Typeface }
    private val serif = lazy { fonts.resolve(Fonts.serif, FontWeight.Normal, FontStyle.Normal, FontSynthesis.None).value as Typeface }
    private val faces = Weight.entries.map {
        Face(lazyOf(fonts.resolve(Fonts.selawik, Fonts.weight(it), FontStyle.Normal, FontSynthesis.None).value as Typeface), 1f, 0f, fileOf(it))
    } + listOf(
        Face(cjk, Tok.fontHanEm * Tok.saverCjkEm, Tok.fontHanRise * Tok.saverCjkEm + Tok.saverCjkRise, FontCover.FILE_NOTOSANSHANS_DEMILIGHT),
        Face(cjk, Tok.saverCjkEm, Tok.saverCjkRise, FontCover.FILE_NOTOSANSHANS_DEMILIGHT),
        Face(cjk, Tok.saverCjkEm, Tok.saverHalfRise, FontCover.FILE_NOTOSANSHANS_DEMILIGHT),
        Face(hangul, Tok.saverHangulEm, Tok.saverHangulRise, FontCover.FILE_NANUMGOTHIC_BOLD),
        Face(cjk, Tok.fontHanEm, Tok.fontHanRise, FontCover.FILE_NOTOSANSHANS_DEMILIGHT),
        Face(cjk, 1f, 0f, FontCover.FILE_NOTOSANSHANS_DEMILIGHT),
        Face(hangul, 1f, 0f, FontCover.FILE_NANUMGOTHIC_BOLD),
        Face(serif, 1f, 0f, FontCover.FILE_NOTOSERIFJP),
        Face(serif, 1f, 0f, FontCover.FILE_NOTOSERIFJP, true),
        Face(cjk, Tok.fontHanEm, Tok.fontHanRise, FontCover.FILE_NOTOSANSHANS_DEMILIGHT, true),
        Face(cjk, 1f, 0f, FontCover.FILE_NOTOSANSHANS_DEMILIGHT, true),
    )
    private val paints = HashMap<Long, Paint>()
    private val widths = HashMap<Long, Float>()
    private val ids = HashMap<String, Int>()
    private val texts = ArrayList<String>()
    private val inks = HashMap<Long, Ink>()
    private val paths = LongSparseArray<Path>()
    private val rasters = LongSparseArray<SaverRaster>()
    private val kept = HashSet<Long>()
    private val drawn = Any()
    private val bounds = RectF()

    private fun key(face: Int, px: Int, gid: Int): Long = (face.toLong() shl FACE_BITS) or (px.toLong() shl PX_BITS) or gid.toLong()

    private fun paint(face: Int, px: Int): Paint = paints.getOrPut(key(face, px, 0)) {
        val f = faces[face]
        Paint().also {
            it.isAntiAlias = true
            it.isLinearText = true
            it.isSubpixelText = true
            it.typeface = f.type.value
            it.textSize = px * f.em
            if (f.vert) it.fontFeatureSettings = VERT_FEATURES
        }
    }

    private fun faceOf(st: SaverStyle, c: Int): Int = if (st.serif && FontCover.serif(c)) SERIF else when (FontCover.face(c)) {
        FontCover.NOTO -> when {
            st.px < hanMinPx -> OTHER_PLAIN
            st.saver -> when {
                hanCp(c) -> HAN
                halfKanaCp(c) -> HALF_KANA
                cjkCp(c) -> OTHER
                else -> OTHER_PLAIN
            }
            hanCp(c) -> HAN_PLAIN
            else -> OTHER_PLAIN
        }
        FontCover.NANUM -> if (st.px >= hanMinPx && st.saver && hangulCp(c)) HANGUL else HANGUL_PLAIN
        else -> st.weight.ordinal
    }

    private fun shape(st: SaverStyle, s: String): Shaped {
        val up = cased(s, st.case)
        val bidi = if (plainLtr(up)) null else Bidi(up, Bidi.DIRECTION_DEFAULT_LEFT_TO_RIGHT)
        val lv = bidi?.let { b -> ByteArray(up.length) { b.getLevelAt(it).toByte() } } ?: ByteArray(up.length)
        val t = if (bidi == null) up else buildString(up.length) {
            var i = 0
            while (i < up.length) {
                val c = up.codePointAt(i)
                appendCodePoint(if (lv[i].toInt() and 1 == 1) UCharacter.getMirror(c) else c)
                i += Character.charCount(c)
            }
        }
        val bi = BreakIterator.getCharacterInstance()
        bi.setText(up)
        val at = ArrayList<Int>()
        var b = bi.first()
        while (b != BreakIterator.DONE && b < up.length) {
            if (b == 0 || !hangs(up, b)) at += b
            b = bi.next()
        }
        val n = at.size
        val starts = at.toIntArray()
        val bytes = IntArray(n + 1)
        for (k in 0 until n) bytes[k + 1] = bytes[k] + utf8(s.substring(starts[k], if (k + 1 < n) starts[k + 1] else s.length)).size
        val face = IntArray(n) { k -> faceOf(st, t.codePointAt(starts[k])) }
        val level = ByteArray(n) { k -> lv[starts[k]] }
        val dir = IntArray(n) { k -> UCharacter.getDirection(up.codePointAt(starts[k])) }
        val adv = FloatArray(n)
        var k = 0
        while (k < n) {
            var e = k + 1
            while (e < n && face[e] == face[k] && level[e] == level[k]) e++
            val a = starts[k]
            val z = if (e < n) starts[e] else t.length
            val p = paint(face[k], st.px)
            val rtl = level[k].toInt() and 1 == 1
            var x = 0f
            for (j in k until e) {
                val to = p.getRunAdvance(t, a, z, a, z, rtl, if (j + 1 < n) starts[j + 1] else t.length)
                adv[j] = to - x
                x = to
            }
            k = e
        }
        return Shaped(
            s, t, starts, bytes, face, adv, level, BooleanArray(n) { joinCp(up.codePointAt(starts[it])) },
            BooleanArray(n) { tailDir(dir[it]) }, BooleanArray(n) { sepDir(dir[it]) }, bidi?.baseLevel?.toByte() ?: 0.toByte(),
        )
    }

    private fun scaled(face: Int): Boolean = faces[face].em != 1f

    private fun adv64(face: Int, adv: Float): Int = if (scaled(face)) px64((adv * SUB).roundToInt()) else (adv * SUB).toInt()

    override fun layout(st: SaverStyle, s: String): SaverLayout = synchronized(lock) { shape(st, s) }

    override fun run(st: SaverStyle, s: String): GlyphRun = synchronized(lock) {
        val sh = shape(st, s)
        place(st, sh, 0, sh.bytes[sh.starts.size])
    }

    override fun run(st: SaverStyle, l: SaverLayout, b0: Int, b1: Int): GlyphRun = synchronized(lock) {
        val sh = l as Shaped
        place(st, sh, b0, b1)
    }

    private fun gid(text: String): Int = ids.getOrPut(text) { texts.size.also { texts += text } }

    private fun place(st: SaverStyle, sh: Shaped, b0: Int, b1: Int): GlyphRun {
        val t = sh.t
        var k0 = 0
        while (k0 < sh.starts.size && sh.bytes[k0] < b0) k0++
        var k1 = k0
        while (k1 < sh.starts.size && sh.bytes[k1] < b1) k1++
        val lv = sh.level.copyOfRange(k0, k1)
        var tail = true
        for (k in k1 - 1 downTo k0) {
            if (sh.sep[k]) {
                lv[k - k0] = sh.base
                tail = true
            } else if (tail && sh.tail[k]) {
                lv[k - k0] = sh.base
            } else {
                tail = false
            }
        }
        val first = ArrayList<Int>()
        val last = ArrayList<Int>()
        var k = k0
        while (k < k1) {
            var e = k + 1
            if (sh.join[k]) while (e < k1 && sh.join[e] && sh.level[e] == sh.level[k] && sh.face[e] == sh.face[k]) e++
            first += k
            last += e
            k = e
        }
        if (first.isEmpty()) return GlyphRun(emptyList(), 0)
        val levels = ByteArray(first.size) { lv[first[it] - k0] }
        val order = Array(levels.size) { it }
        Bidi.reorderVisually(levels, 0, order, 0, order.size)
        val out = ArrayList<RunGlyph>(order.size)
        var pen = 0
        var track = 0
        var x = 0
        var w = 0
        for (j in order.indices) {
            val a = first[order[j]]
            val z = last[order[j]]
            val f = sh.face[a]
            val text = t.substring(sh.starts[a], sh.end(z - 1))
            val gid = gid(text)
            if (j > 0) track += st.track64
            w = if (sh.join[a]) adv64(f, joined(f, st.px, gid, text, sh.level[a].toInt() and 1 == 1)) else adv64(f, sh.adv[a])
            if (scaled(f)) pen = px64(pen + track) - track
            x = pen + track
            out += RunGlyph(f, gid, x, 0, 0, sh.bytes[a])
            pen += w
        }
        return GlyphRun(out, x + w)
    }

    private fun joined(face: Int, px: Int, gid: Int, text: String, rtl: Boolean): Float =
        widths.getOrPut(key(face, px, gid)) { paint(face, px).getRunAdvance(text, 0, text.length, 0, text.length, rtl, text.length) }

    override fun width64(st: SaverStyle, s: String): Int = synchronized(lock) {
        val sh = shape(st, s)
        var pen = 0
        for (j in sh.face.indices) {
            if (scaled(sh.face[j])) pen = px64(pen)
            pen += adv64(sh.face[j], sh.adv[j]) + st.track64
        }
        pen
    }

    private fun rasterKey(face: Int, px: Int, gid: Int, angle: Int, qx: Int, qy: Int): Long =
        key(face, px, gid) or ((wrap(angle, FULL_TURN) / DIAG).toLong() shl ANGLE_BITS) or (qx.toLong() shl QX_BITS) or (qy.toLong() shl QY_BITS)

    private fun pathOf(face: Int, px: Int, gid: Int): Path? {
        val k = key(face, px, gid)
        synchronized(drawn) { paths[k] }?.let { return it }
        ink(face, px, gid)
        return synchronized(drawn) { paths[k] }
    }

    override fun raster(face: Int, px: Int, gid: Int, angle: Int, qx: Int, qy: Int): SaverRaster? {
        val k = rasterKey(face, px, gid, angle, qx, qy)
        synchronized(drawn) { rasters[k] }?.let { return it }
        val r = draw(face, px, gid, turn(angle), qx, qy) ?: return null
        synchronized(drawn) { rasters.put(k, r) }
        return r
    }

    override fun rasterOnce(face: Int, px: Int, gid: Int, turned: Boolean): SaverRaster? = draw(face, px, gid, if (turned) TURNED else 0f, 0, 0)

    private fun draw(face: Int, px: Int, gid: Int, deg: Float, qx: Int, qy: Int): SaverRaster? {
        val path = pathOf(face, px, gid) ?: return null
        val m = Matrix()
        m.setRotate(deg)
        m.postTranslate(qx / PHASES.toFloat(), qy / PHASES.toFloat())
        val p = Path()
        path.transform(m, p)
        val b = RectF()
        p.computeBounds(b, true)
        if (b.width() <= 0f || b.height() <= 0f) return null
        val x = floor(b.left).toInt()
        val y = floor(b.top).toInt()
        val bits = Bitmap.createBitmap(ceil(b.right).toInt() - x, ceil(b.bottom).toInt() - y, Bitmap.Config.ALPHA_8)
        val c = Canvas(bits)
        c.translate(-x.toFloat(), -y.toFloat())
        c.drawPath(p, Paint(Paint.ANTI_ALIAS_FLAG))
        return SaverRaster(AndroidImages.image(bits), x, y)
    }

    internal fun hasRaster(face: Int, px: Int, gid: Int, angle: Int, qx: Int, qy: Int): Boolean =
        synchronized(drawn) { rasters[rasterKey(face, px, gid, angle, qx, qy)] != null }

    internal fun rasterCount(): Int = synchronized(drawn) { rasters.size() }

    override fun keep(face: Int, px: Int, gid: Int) {
        synchronized(lock) { kept += key(face, px, gid) }
    }

    override fun sweep() {
        synchronized(lock) {
            inks.keys.retainAll(kept)
            widths.keys.retainAll(kept)
            synchronized(drawn) {
                for (i in paths.size() - 1 downTo 0) if (paths.keyAt(i) !in kept) paths.removeAt(i)
                for (i in rasters.size() - 1 downTo 0) if ((rasters.keyAt(i) and BASE_MASK) !in kept) rasters.removeAt(i)
            }
            kept.clear()
        }
    }

    internal fun holds(text: String): Boolean {
        synchronized(lock) {
            val gid = ids[text] ?: return false
            if (inks.keys.any { (it and GID_MASK).toInt() == gid }) return true
            synchronized(drawn) {
                for (i in 0 until rasters.size()) if ((rasters.keyAt(i) and GID_MASK).toInt() == gid) return true
            }
            return false
        }
    }

    override fun drop() {
        synchronized(lock) {
            inks.clear()
            widths.clear()
            synchronized(drawn) {
                paths.clear()
                rasters.clear()
            }
            kept.clear()
        }
    }

    private fun ink(face: Int, px: Int, gid: Int): Ink = synchronized(lock) {
        inks.getOrPut(key(face, px, gid)) {
            val text = texts[gid]
            val rise = faces[face].rise * px
            val path = Path()
            paint(face, px).getTextPath(text, 0, text.length, 0f, -rise, path)
            path.computeBounds(bounds, true)
            synchronized(drawn) { paths.put(key(face, px, gid), path) }
            val box = if (bounds.width() <= 0f || bounds.height() <= 0f) SaverRect.NONE
            else SaverRect(floor(bounds.left).toInt(), floor(bounds.top).toInt(), ceil(bounds.right).toInt(), ceil(bounds.bottom).toInt())
            val h = if (bounds.right > bounds.left) intArrayOf((bounds.left * SUB).roundToInt(), (bounds.right * SUB).roundToInt()) else null
            val v = if (bounds.bottom > bounds.top) intArrayOf((bounds.top * SUB).roundToInt() - 1, (bounds.bottom * SUB).roundToInt() + 1) else null
            Ink(box, h, v)
        }
    }

    private fun advance(face: Int, px: Int, gid: Int): Int {
        val t = texts[gid]
        return adv64(face, joined(face, px, gid, t, false))
    }

    private fun vmetrics(face: Int, px: Int): IntArray {
        val m = paint(face, px).fontMetrics
        return intArrayOf((-m.ascent * SUB).toInt(), (m.descent * SUB).toInt())
    }

    override fun units(st: SaverStyle, s: String): SaverUnits = synchronized(lock) {
        val text = cased(s, st.case)
        val cp = ArrayList<Int>()
        val at = ArrayList<Int>()
        val ch = ArrayList<Int>()
        var i = 0
        var b = 0
        while (i < text.length) {
            val c = text.codePointAt(i)
            at += b
            ch += i
            cp += c
            val next = i + Character.charCount(c)
            b += utf8(s.substring(i, next)).size
            i = next
        }
        at += b
        ch += text.length
        val n = cp.size
        val px = st.px
        val em = px * SUB
        val step = em * STEP_NUM / STEP_DEN
        val g = ArrayList<VertGlyph>()
        val units = ArrayList<VertUnit>()
        fun last(i0: Int, j0: Int): Int {
            var k = j0 - 1
            while (k > i0 && markDir(UCharacter.getDirection(cp[k]))) k--
            return cp[k]
        }
        fun unit(g0: Int, i0: Int, j0: Int, len: Int, space: Boolean) {
            val c1 = last(i0, j0)
            units += VertUnit(g0, g.size, at[i0], at[j0], cp[i0], c1, len, Vert.script(cp[i0]), Vert.script(c1), space)
        }
        fun upright(face: Int, gid: Int, byte: Int): Int {
            val f = faces[face]
            val upem = FontCover.upem(f.file)
            val a = FontCover.typoAscender(f.file)
            val d = FontCover.typoDescender(f.file)
            val top = if (a > d) (a.toLong() * upem / (a - d)).toInt() else a
            val scale = px * SUB * f.em
            val adv = (paint(face, px).measureText(texts[gid]) * SUB).toInt()
            g += VertGlyph(face, 0, gid, byte, -adv / TWO, (em - scale.toInt()) / TWO + (top * scale / upem).toInt() + (f.rise * px * SUB).toInt())
            return em
        }
        fun mark(face: Int, gid: Int, byte: Int): Int {
            val v = checkNotNull(ink(face, px, gid).v)
            g += VertGlyph(face, TURNED.toInt(), gid, byte, (v[0] + v[1]) / TWO, 0)
            return advance(face, px, gid)
        }
        fun letter(face: Int, gid: Int, byte: Int, y: Int) {
            val k = ink(face, px, gid)
            val h = k.h
            val v = k.v
            if (h != null && v != null) {
                g += VertGlyph(face, 0, gid, byte, -(h[0] + h[1]) / TWO, y + step / TWO - (v[0] + v[1]) / TWO)
            } else {
                g += VertGlyph(face, 0, gid, byte, -advance(face, px, gid) / TWO, y + step / TWO + (faces[face].rise * px * SUB).toInt())
            }
        }
        var roman = -1
        i = 0
        while (i < n) {
            if (bidiIgnorable(cp[i])) {
                i++
                continue
            }
            val g0 = g.size
            var j = i + 1
            if (Vert.blank(cp[i]) || Vert.orient(cp[i]) == Vert.TURN) {
                val space = Vert.blank(cp[i])
                while (j < n && Vert.blank(cp[j]) == space && (space || Vert.orient(cp[j]) == Vert.TURN)) j++
                val tcy = !space && j - i <= TCY_MAX && (i until j).all { cp[it] in '0'.code..'9'.code }
                if (space && roman == units.size && j < n && Vert.script(cp[j]) == Vert.LATIN) {
                    unit(g0, i, j, em / TWO, true)
                    i = j
                    continue
                }
                if (!space && !tcy && (i until j).any { Vert.script(cp[it]) == Vert.LATIN }) {
                    var len = 0
                    for (k in i until j) {
                        if (bidiIgnorable(cp[k])) continue
                        letter(faceOf(st, cp[k]), gid(text.substring(ch[k], ch[k + 1])), at[k], len)
                        len += step
                    }
                    unit(g0, i, j, len, false)
                    roman = units.size
                    i = j
                    continue
                }
                val r = run(st, s.substring(ch[i], ch[j]))
                var asc = 0
                var desc = 0
                if (r.g.isNotEmpty()) {
                    val m = vmetrics(r.g[0].face, px)
                    asc = m[0]
                    desc = m[1]
                }
                if (!space) for (q in r.g) {
                    val byte = at[i] + q.byte
                    if (tcy) g += VertGlyph(q.face, 0, q.gid, byte, q.x64 + q.dx64 - r.width64 / TWO, (em - asc - desc) / TWO + asc + q.dy64)
                    else g += VertGlyph(q.face, TURNED.toInt(), q.gid, byte, (desc - asc) / TWO - q.dy64, q.x64 + q.dx64)
                }
                unit(g0, i, j, if (tcy) em else r.width64, space)
                i = j
                continue
            }
            while (j < n && !Vert.blank(cp[j]) && (Vert.orient(cp[j]) != Vert.TURN || bidiIgnorable(cp[j]))) j++
            var o0 = i
            while (o0 < j) {
                val own = faces[faceOf(st, cp[o0])].file
                var o1 = o0 + 1
                while (o1 < j && (bidiIgnorable(cp[o1]) || faces[faceOf(st, cp[o1])].file == own)) o1++
                val run = text.substring(ch[o0], ch[o1])
                val bi = BreakIterator.getCharacterInstance()
                bi.setText(run)
                var c0 = bi.first()
                while (c0 != BreakIterator.DONE && c0 < run.length) {
                    val c1 = bi.next().let { if (it == BreakIterator.DONE) run.length else it }
                    var k = o0
                    while (ch[k] - ch[o0] < c0) k++
                    var e = k
                    while (e < o1 && ch[e] - ch[o0] < c1) e++
                    if (!bidiIgnorable(cp[k])) {
                        val face = faceOf(st, cp[k])
                        val gid = gid(run.substring(c0, c1))
                        val vf = vertFace(face)
                        val turn = Vert.orient(cp[k]) == Vert.UP_OR_TURN && !FontCover.alt(faces[face].file, cp[k])
                        val gs = g.size
                        unit(gs, k, e, if (turn) mark(face, gid, at[k]) else upright(vf, gid, at[k]), false)
                    } else {
                        val u = units[units.size - 1]
                        val c = last(at.binarySearch(u.b), e)
                        units[units.size - 1] = VertUnit(u.g0, u.g1, u.b, at[e], u.c0, c, u.len, u.s0, Vert.script(c), u.blank)
                    }
                    c0 = c1
                }
                o0 = o1
            }
            i = j
        }
        SaverUnits(g, units)
    }

    override fun box(face: Int, px: Int, gid: Int): SaverRect = ink(face, px, gid).box

    override fun hbox(face: Int, px: Int, gid: Int): IntArray? = ink(face, px, gid).h

    override fun vbox(face: Int, px: Int, gid: Int): IntArray? = ink(face, px, gid).v
}
