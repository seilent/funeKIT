package net.seilent.funekit.fake

import kotlin.math.abs

internal object Gulls {
    private const val SIDE = 256
    private const val TOP = 88
    private const val FADE = 32
    private const val PERIOD = 8
    private const val PHASE = 2
    private const val STRIPE = 12
    private const val WHITE = 236
    private const val LEFT = 48
    private const val RIGHT = 208
    private const val LINE = 52
    private const val SPAN = 20
    private const val ARCH = 8
    private const val BAND = 4

    fun png(maxSide: Int): ByteArray {
        val n = maxSide.coerceIn(1, SIDE)
        val sum = IntArray(n * n)
        val count = IntArray(n * n)
        for (y in 0 until SIDE) for (x in 0 until SIDE) {
            val at = y * n / SIDE * n + x * n / SIDE
            sum[at] += gray(x, y)
            count[at]++
        }
        return Placeholder.encode(n) { x, y ->
            val at = y * n + x
            (sum[at] + count[at] / 2) / count[at]
        }
    }

    private fun gray(x: Int, y: Int): Int = when {
        gull(x - LEFT, y) || gull(x - RIGHT, y) -> WHITE
        (y + PHASE) % PERIOD < PERIOD / 2 -> TOP + y * FADE / SIDE
        else -> TOP + y * FADE / SIDE + STRIPE
    }

    private fun gull(dx: Int, y: Int): Boolean {
        val u = abs(2 * dx + 1)
        val v = 2 * (y - LINE) + 1 + u * (SPAN - u) / ARCH
        return u < SPAN && v >= -BAND && v < BAND
    }
}
