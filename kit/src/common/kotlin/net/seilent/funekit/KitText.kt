package net.seilent.funekit

interface KitText {
    fun direction(cp: Int): Int
    fun clusters(t: String): IntArray
    fun lineBreaks(t: String): IntArray
    fun needsBidi(t: String): Boolean
    fun para(t: String, base: Int): Para
    fun reorder(levels: ByteArray): IntArray
}

interface Para {
    val runCount: Int
    fun runLevel(i: Int): Int
    fun runStart(i: Int): Int
    fun runLimit(i: Int): Int
    fun levelAt(i: Int): Int
    fun baseLtr(): Boolean
}

object BidiBase {
    const val DEFAULT_LTR = -2
    const val LTR = 0
    const val RTL = 1
}

object CharDir {
    const val LEFT_TO_RIGHT = 0
    const val RIGHT_TO_LEFT = 1
    const val ARABIC_NUMBER = 5
    const val RIGHT_TO_LEFT_ARABIC = 13
    const val FIRST_STRONG_ISOLATE = 19
    const val LEFT_TO_RIGHT_ISOLATE = 20
    const val RIGHT_TO_LEFT_ISOLATE = 21
    const val POP_DIRECTIONAL_ISOLATE = 22
}
