package net.seilent.funekit.kit

import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect as PxRect
import android.graphics.RectF
import android.graphics.Typeface
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontSynthesis
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.isSpecified
import net.seilent.funekit.Kit
import java.text.Bidi

private const val HALF = 2f

private class PaintFace(val paint: Paint) : WordFace

private val WordFace.paint: Paint get() = (this as PaintFace).paint

private fun inkOf(p: Paint, s: String, start: Int, end: Int): RectF {
    val path = Path()
    p.getTextPath(s, start, end, 0f, 0f, path)
    return RectF().also { path.computeBounds(it, true) }
}

private fun inkOf(p: Paint, s: String): RectF = inkOf(p, s, 0, s.length)

private fun ltr(t: String): Boolean = !Bidi.requiresBidi(t.toCharArray(), 0, t.length) || Bidi(t, Bidi.DIRECTION_DEFAULT_LEFT_TO_RIGHT).baseIsLeftToRight()

private fun RectF.rect(): Rect = Rect(left, top, right, bottom)

private fun boxOf(p: Paint, s: String): Rect {
    val b = PxRect()
    p.getTextBounds(s, 0, s.length, b)
    return Rect(b.left.toFloat(), b.top.toFloat(), b.right.toFloat(), b.bottom.toFloat())
}

private fun markShift(p: Paint, mark: String): Float = inkOf(p, LRM.toChar() + mark).left - inkOf(p, mark).left

private fun mayPicture(c: Char): Boolean = c == '\u00A9' || c == '\u00AE' || c >= '\u203C' && (
    c in '\uD83C'..'\uD83E' || c == '\uFE0F' || c == '\u20E3' || c == '\u203C' || c == '\u2049' || c == '\u2122' || c == '\u2139' ||
        c in '\u2190'..'\u21FF' || c in '\u2300'..'\u23FF' || c == '\u24C2' || c in '\u25A0'..'\u27BF' || c == '\u2934' || c == '\u2935' ||
        c in '\u2B00'..'\u2BFF' || c == '\u3030' || c == '\u303D' || c == '\u3297' || c == '\u3299'
    )

private fun picturesIn(p: Paint, s: String): List<Rect> {
    if (s.none(::mayPicture)) return emptyList()
    val b = Kit.host.text.clusters(s)
    return (0 until b.size - 1).mapNotNull { k ->
        val c = s.substring(b[k], b[k + 1])
        if (c.none(::mayPicture)) return@mapNotNull null
        val box = boxOf(p, c)
        val ink = inkOf(p, c).rect()
        box.takeIf { !it.isEmpty && (ink.isEmpty || maxOf(ink.left - it.left, ink.top - it.top, it.right - ink.right, it.bottom - ink.bottom) > p.textSize / HALF) }
    }
}

internal class AndroidWords : WordMetrics {
    override fun face(style: TextStyle, fonts: FontFamily.Resolver, d: Density): WordFace {
        val face = fonts.resolve(style.fontFamily, style.fontWeight ?: FontWeight.Normal, FontStyle.Normal, FontSynthesis.None).value as Typeface
        val size = with(d) { style.fontSize.toPx() }
        val track = if (style.letterSpacing.isSpecified) with(d) { style.letterSpacing.toPx() } else 0f
        return PaintFace(Paint().also {
            it.isAntiAlias = true
            it.isLinearText = true
            it.isSubpixelText = true
            it.typeface = face
            it.textSize = size
            it.letterSpacing = track / size
        })
    }

    override fun flat(f: WordFace): WordFace = PaintFace(Paint(f.paint).also { it.letterSpacing = 0f })

    override fun spaced(f: WordFace, letterSpacing: Float): WordFace = PaintFace(Paint(f.paint).also { it.letterSpacing = letterSpacing })

    override fun scaled(f: WordFace, em: Float): WordFace {
        val p = f.paint
        return PaintFace(Paint(p).also {
            it.textSize = p.textSize * em
            it.letterSpacing = p.letterSpacing * p.textSize / it.textSize
        })
    }

    override fun size(f: WordFace): Float = f.paint.textSize

    override fun letterSpacing(f: WordFace): Float = f.paint.letterSpacing

    override fun key(f: WordFace): Any = f.paint.typeface

    override fun ink(f: WordFace, s: String, start: Int, end: Int): Rect = inkOf(f.paint, s, start, end).rect()

    override fun markInk(f: WordFace, s: String, rtl: Boolean, mark: String): Rect {
        val p = f.paint
        if (rtl) return inkOf(p, RLM.toChar() + s).rect()
        if (ltr(s)) return inkOf(p, s).rect()
        return inkOf(p, LRM.toChar() + s).also { it.offset(-markShift(p, mark), 0f) }.rect()
    }

    override fun picture(f: WordFace, s: String, letters: Rect, rtl: Boolean?, mark: String): Rect {
        val p = f.paint
        val own = picturesIn(p, s)
        if (own.isEmpty()) return Rect.Zero
        val all = when {
            rtl == true -> boxOf(p, RLM.toChar() + s)
            rtl == null || ltr(s) -> boxOf(p, s)
            else -> boxOf(p, LRM.toChar() + s).translate(-markShift(p, mark), 0f)
        }
        val half = own.minOf { it.width } / HALF
        return Rect(
            if (letters.isEmpty || letters.left - all.left > half) all.left else letters.left,
            own.minOf { it.top },
            if (letters.isEmpty || all.right - letters.right > half) all.right else letters.right,
            own.maxOf { it.bottom },
        )
    }

    override fun advance(f: WordFace, s: String, start: Int, end: Int, ctxStart: Int, ctxEnd: Int, rtl: Boolean, offset: Int): Float =
        f.paint.getRunAdvance(s, start, end, ctxStart, ctxEnd, rtl, offset)

    override fun measure(f: WordFace, s: String): Float = f.paint.measureText(s)
}
