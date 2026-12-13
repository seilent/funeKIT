package net.seilent.funekit.core

object PlaylistName {
    private const val MAX_BYTES = 64
    private const val BANNED = "/\\:*?\"<>|"
    private val DEVICES = setOf("con", "prn", "aux", "nul")

    fun ok(name: String): Boolean {
        val bytes = name.encodeToByteArray()
        if (bytes.isEmpty() || bytes.size > MAX_BYTES || !wellFormed(name)) return false
        if (name.first() == ' ' || name.first() == '.' || name.last() == ' ' || name.last() == '.') return false
        if (name.any { hidden(it) || it in BANNED }) return false
        val stem = AutoEq.foldKey(name.substringBefore('.'))
        if (stem in DEVICES) return false
        return !(stem.length == 4 && (stem.startsWith("com") || stem.startsWith("lpt")) && stem[3] in '1'..'9')
    }

    private fun hidden(c: Char): Boolean =
        c < ' ' || c in '\u007f'..'\u009f' || c == '\u200b' || c in '\u202a'..'\u202e' ||
            c in '\u2060'..'\u2069' || c == '\ufeff'
}

internal fun wellFormed(s: String): Boolean {
    var i = 0
    while (i < s.length) {
        val c = s[i]
        when {
            c.isHighSurrogate() && i + 1 < s.length && s[i + 1].isLowSurrogate() -> i += 2
            c.isSurrogate() -> return false
            else -> i++
        }
    }
    return true
}
