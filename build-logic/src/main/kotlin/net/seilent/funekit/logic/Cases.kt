package net.seilent.funekit.logic

import java.io.File

object Cases {
    val files = listOf("player/gfx/fontcase.h")
    private const val HEAD = "constexpr uint16_t "
    private const val TABLES = 4
    private const val PAGES = 257
    private const val PAGE = 256
    private const val PLAIN_END = 0x80
    private const val SPLIT = 0xD800
    private const val SPLIT_END = 0xDFFF
    private val row = Regex("\\{(0x[0-9A-Fa-f]{4}), (0x[0-9A-Fa-f]{4})}")
    private val space = Regex("\\s+")

    private fun fail(what: String): Nothing = throw GenException("gen: Cases ${files[0]}: $what")

    private fun body(t: String, name: String, tail: String, want: Int?): String {
        val m = Regex(Regex.escape("$HEAD$name[") + "(\\d+)" + Regex.escape("]$tail = {")).findAll(t).singleOrNull() ?: fail("want one $name")
        val end = t.indexOf("};", m.range.last)
        if (end < 0) fail("$name has no end")
        val b = t.substring(m.range.last + 1, end)
        val n = if (tail.isEmpty()) b.split(',').count { it.isNotBlank() } else row.findAll(b).count()
        if (n != m.groupValues[1].toInt() || (want != null && n != want)) fail("$name holds $n rows, not ${want ?: m.groupValues[1]}")
        return b
    }

    private fun pairs(t: String, name: String): String {
        val b = body(t, name, "[2]", null)
        if (b.replace(row, "").replace(",", "").isNotBlank()) fail("$name holds a row it cannot read")
        val rows = row.findAll(b).map { it.groupValues[1].drop(2).toInt(16) to it.groupValues[2].drop(2).toInt(16) }.toList()
        for ((k, r) in rows.withIndex()) {
            val (from, to) = r
            if (from < PLAIN_END || from == to || from in SPLIT..SPLIT_END || to in SPLIT..SPLIT_END) fail("$name row $k is no pair of letters")
            if (k > 0 && from <= rows[k - 1].first) fail("$name rows are not ascending at $k")
        }
        val pages = body(t, "${name}Page", "", PAGES).split(',').map { it.trim() }.filter { it.isNotEmpty() }
            .map { it.toIntOrNull() ?: fail("${name}Page holds $it") }
        for (p in pages.indices) if (pages[p] != rows.count { it.first < p * PAGE }) fail("${name}Page is wrong at $p")
        return rows.joinToString("") { (from, to) -> escape(from) + escape(to) }
    }

    private fun escape(c: Int): String = "\\u" + c.toString(16).uppercase().padStart(4, '0')

    fun kt(root: File): String {
        val f = File(root, files[0])
        if (!f.isFile) fail("missing")
        val t = Moves.strip(f.readText()).replace(space, " ")
        if (t.split(HEAD).size - 1 != TABLES) fail("want $TABLES tables")
        val o = StringBuilder("package ${Gen.pkg}\n\nobject Cases {\n")
        o.append("    private const val UPPER = \"${pairs(t, "kUpperCase")}\"\n")
        o.append("    private const val LOWER = \"${pairs(t, "kLowerCase")}\"\n\n")
        o.append("    fun upper(c: Char): Char = find(UPPER, c)\n\n")
        o.append("    fun lower(c: Char): Char = find(LOWER, c)\n\n")
        o.append("    private fun find(t: String, c: Char): Char {\n")
        o.append("        var lo = 0\n        var hi = t.length / 2 - 1\n")
        o.append("        while (lo <= hi) {\n            val mid = (lo + hi) ushr 1\n            val k = t[mid * 2]\n")
        o.append("            when {\n                k < c -> lo = mid + 1\n                k > c -> hi = mid - 1\n                else -> return t[mid * 2 + 1]\n            }\n        }\n")
        o.append("        return c\n    }\n}\n")
        return o.toString()
    }
}
