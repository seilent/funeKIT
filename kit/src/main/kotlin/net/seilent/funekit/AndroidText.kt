package net.seilent.funekit

import android.icu.lang.UCharacter
import android.icu.text.BreakIterator
import android.icu.util.ULocale
import java.text.Bidi

internal class AndroidText : KitText {
    private val clusterBreaks = ThreadLocal<BreakIterator>()
    private val wrapBreaks = ThreadLocal<BreakIterator>()

    private fun all(b: BreakIterator, t: String): IntArray {
        b.setText(t)
        val out = IntArray(t.length + 1)
        var n = 0
        var at = b.first()
        while (at != BreakIterator.DONE) {
            out[n++] = at
            at = b.next()
        }
        return out.copyOf(n)
    }

    override fun direction(cp: Int): Int = UCharacter.getDirection(cp)

    override fun clusters(t: String): IntArray =
        all(clusterBreaks.get() ?: BreakIterator.getCharacterInstance().also(clusterBreaks::set), t)

    override fun lineBreaks(t: String): IntArray =
        all(wrapBreaks.get() ?: BreakIterator.getLineInstance(ULocale.ROOT).also(wrapBreaks::set), t)

    override fun needsBidi(t: String): Boolean = Bidi.requiresBidi(t.toCharArray(), 0, t.length)

    override fun para(t: String, base: Int): Para {
        val bidi = Bidi(t, base)
        return object : Para {
            override val runCount: Int get() = bidi.runCount
            override fun runLevel(i: Int): Int = bidi.getRunLevel(i)
            override fun runStart(i: Int): Int = bidi.getRunStart(i)
            override fun runLimit(i: Int): Int = bidi.getRunLimit(i)
            override fun levelAt(i: Int): Int = bidi.getLevelAt(i)
            override fun baseLtr(): Boolean = bidi.baseIsLeftToRight()
        }
    }

    override fun reorder(levels: ByteArray): IntArray {
        val order = Array<Any>(levels.size) { it }
        Bidi.reorderVisually(levels, 0, order, 0, order.size)
        return IntArray(order.size) { order[it] as Int }
    }
}
