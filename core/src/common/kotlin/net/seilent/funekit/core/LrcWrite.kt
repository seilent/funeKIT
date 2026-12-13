package net.seilent.funekit.core

private const val SECOND = 1_000L
private const val MINUTE = 60_000L
private const val STAMP_MAX = 10_000L * MINUTE - 1
private val STAMP_FORM = Regex("[<\\[][0-9]+:[0-9]")
private val ROLE_ORDER = listOf(Lrc.RoleKind.Translit, Lrc.RoleKind.Background, Lrc.RoleKind.Translation)

fun Lrc.write(lines: List<Lrc.Line>): String? {
    if (!lines.all { writable(it) }) return null
    return shift(lines, 0).map { written(it) ?: return null }.joinToString("\n")
}

fun Lrc.cut(line: Lrc.Line): Lrc.Line {
    if (line.text.encodeToByteArray().size <= LINE_MAX) return line
    val text = cut(line.text)
    val size = text.encodeToByteArray().size
    val last = line.words.maxByOrNull { it.byte }?.end ?: -1
    val words = line.words.filter { it.byte < size }
    return line.copy(text = text, words = words, endMs = if (line.endMs >= 0) line.endMs else last)
}

private fun writable(l: Lrc.Line): Boolean {
    if (l.endMs < -1 || l.roles.distinctBy { it.kind }.size < l.roles.size) return false
    if (l.ms < 0 && (l.words + l.roles.flatMap { it.words }).any { it.end < 0 }) return false
    return placed(l.text, l.words) && l.roles.all { placed(it.text, it.words) }
}

private fun placed(text: String, words: List<Lrc.Word>): Boolean {
    if (words.size > Lrc.SYL_MAX || words.distinctBy { it.byte }.size < words.size) return false
    val b = text.encodeToByteArray()
    return words.all { w ->
        val c = if (w.byte in b.indices) b[w.byte].toInt() and 0xFF else 0
        w.ms >= 0 && w.end >= -1 && c > ' '.code && (c and 0xC0) != 0x80
    }
}

private fun written(l: Lrc.Line): String? {
    val body = body(l.text, l.words, l.ms, l.endMs) ?: return null
    val out = StringBuilder(stamp(l.ms, '[', ']') ?: return null)
    if (body.startsWith('[')) out.append(' ')
    out.append(body)
    for (kind in ROLE_ORDER) {
        val r = l.roles.firstOrNull { it.kind == kind }?.takeIf { it.text.isNotEmpty() } ?: continue
        val tag = Lrc.ROLE_TAGS.first { it.second == kind }.first
        out.append('\n').append(tag).append(body(r.text, r.words, l.ms, r.words.maxByOrNull { it.byte }?.end ?: -1) ?: return null)
    }
    return out.toString()
}

private fun body(text: String, words: List<Lrc.Word>, at: Long, trail: Int): String? {
    val b = text.replace('\r', ' ').replace('\n', ' ').replace('\t', ' ').encodeToByteArray()
    val out = StringBuilder()
    var from = 0
    var prev: Lrc.Word? = null
    for (w in words.sortedBy { it.byte }) {
        out.append(piece(b, from, w.byte) ?: return null)
        if (prev != null && prev.end >= 0 && prev.end != w.ms) out.append(stamp(at + prev.end) ?: return null)
        out.append(stamp(at + w.ms) ?: return null)
        from = w.byte
        prev = w
    }
    out.append(piece(b, from, b.size) ?: return null)
    if (trail >= 0) {
        if (prev != null && prev.end >= 0 && prev.end != trail) out.append(stamp(at + prev.end) ?: return null)
        out.append(stamp(at + trail) ?: return null)
    }
    return out.toString()
}

private fun piece(b: ByteArray, from: Int, to: Int): String? = b.decodeToString(from, to).takeIf { !STAMP_FORM.containsMatchIn(it) }

private fun stamp(ms: Long, open: Char = '<', close: Char = '>'): String? =
    if (ms > STAMP_MAX) null else "$open${pad2(ms / MINUTE)}:${pad2(ms % MINUTE / SECOND)}.${(ms % SECOND).toString().padStart(3, '0')}$close"
