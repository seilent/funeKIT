package net.seilent.funekit.logic

import java.io.File

object Vert {
    val files = listOf("player/gfx/shape.cpp")
    private const val HEADER = "player/gfx/shape.h"
    private const val SCOPE = "Script::"
    private const val LIT = "0x[0-9A-Fa-f]+|[0-9]+|'(?:[^'\\\\]|\\\\.)'"
    private val enumOf = Regex("enum (\\w+) : uint8_t \\{([^}]*)};")
    private val scopedOf = Regex("enum class (\\w+) : uint8_t \\{([^}]*)};")
    private val table = Regex("constexpr OrientRange kOrient\\[] = \\{(.*?)};", RegexOption.DOT_MATCHES_ALL)
    private val range = Regex("\\{\\s*($LIT)\\s*,\\s*($LIT)\\s*,\\s*(\\w+)\\s*}")
    private val cases = Regex("^switch \\(c\\) \\{((?:\\s*case (?:$LIT):)+)\\s*return true;\\s*default:\\s*return false;\\s*}$")
    private val case = Regex("case ($LIT):")
    private val kana = Regex("^static constexpr uint32_t k\\[] = \\{([^}]*)};\\s*return (.*);$", RegexOption.DOT_MATCHES_ALL)
    private val ret = Regex("^return (.*);$", RegexOption.DOT_MATCHES_ALL)
    private val orientBody = Regex("^const OrientRange\\* r = std::upper_bound\\(std::begin\\(kOrient\\), std::end\\(kOrient\\), c, \\[\\]\\(uint32_t v, const OrientRange& o\\) \\{ return v < o\\.lo; \\}\\); return r != std::begin\\(kOrient\\) && c <= r\\[-1\\]\\.hi \\? r\\[-1\\]\\.o : (\\w+);$")
    private val step = Regex("^if \\((.*?)\\)\\s*return ((?:$SCOPE)?\\w+);", RegexOption.DOT_MATCHES_ALL)
    private val space = Regex("\\s+")
    private val token = Regex("\\s*(std::binary_search\\(std::begin\\(k\\), std::end\\(k\\), c\\)|\\w+\\(c\\)|$LIT|>=|<=|==|!=|&&|\\|\\||[()]|c)")
    private val calls = mapOf("closes(c)" to "closes(c)", "small_kana(c)" to "smallKana(c)")

    private fun fail(what: String, path: String = files[0]): Nothing = throw GenException("gen: Vert $path: $what")

    private fun quoted(t: String, i: Int): Int {
        var j = i + 1
        while (j < t.length && t[j] != t[i]) j += if (t[j] == '\\') 2 else 1
        if (j >= t.length) fail("a quote has no end")
        return j + 1
    }

    private fun body(t: String, head: String): String {
        val at = t.indexOf(head)
        if (at < 0 || t.indexOf(head, at + 1) >= 0) fail("want one $head")
        val open = t.indexOf('{', at + head.length)
        if (open < 0 || t.substring(at + head.length, open).isNotBlank()) fail("$head has no body")
        var d = 0
        var i = open
        while (i < t.length) {
            val c = t[i]
            if (c == '"' || c == '\'') { i = quoted(t, i); continue }
            if (c == '{') d++
            if (c == '}' && --d == 0) return t.substring(open + 1, i).trim()
            i++
        }
        fail("$head has no end")
    }

    private fun value(lit: String): Int = when {
        lit.startsWith("0x") -> lit.substring(2).toInt(16)
        lit.startsWith("'") -> {
            val s = lit.substring(1, lit.length - 1)
            if (s.length != 1) fail("cannot read the character $lit")
            s[0].code
        }
        else -> lit.toInt()
    }

    private fun upper(name: String): String {
        if (!name.startsWith("k") || name.length < 2 || !name[1].isUpperCase()) fail("cannot read the name $name")
        return bare(name.substring(1))
    }

    private fun bare(name: String): String = name.replace(Regex("(?<=[a-z0-9])(?=[A-Z])"), "_").uppercase()

    private fun names(t: String, name: String, of: Regex = enumOf, path: String = files[0]): List<String> {
        val m = of.findAll(t).firstOrNull { it.groupValues[1] == name } ?: fail("no enum $name", path)
        return m.groupValues[2].split(',').map { it.trim() }
            .onEach { if (!Regex("\\w+").matches(it)) fail("enum $name holds $it", path) }
    }

    private fun scoped(root: File): Map<String, String> {
        val f = File(root, HEADER)
        if (!f.isFile) fail("missing, and ${files[0]} returns $SCOPE names", HEADER)
        return names(Moves.strip(f.readText()), "Script", scopedOf, HEADER).associate {
            if (!it[0].isUpperCase()) fail("cannot read the name $it", HEADER)
            SCOPE + it to bare(it)
        }
    }

    private fun expr(src: String, where: String): String {
        val o = StringBuilder()
        var i = 0
        val s = src.trim()
        while (i < s.length) {
            val m = token.find(s, i)?.takeIf { it.range.first == i } ?: fail("$where: cannot read ${s.substring(i).take(24)}")
            val t = m.groupValues[1]
            o.append(
                when {
                    t.startsWith("std::binary_search") -> "find(smallKanaK, c) >= 0"
                    t.endsWith("(c)") -> calls[t] ?: fail("$where: calls $t")
                    t == "c" || t in setOf(">=", "<=", "==", "!=", "&&", "||", "(", ")") -> t
                    else -> value(t).toString()
                },
            ).append(if (t == "(") "" else " ")
            i = m.range.last + 1
        }
        return o.toString().replace(" )", ")").trim()
    }

    fun kt(root: File): String {
        val f = File(root, files[0])
        if (!f.isFile) fail("missing")
        val t = Moves.strip(f.readText())
        val orients = names(t, "Orient")
        var rest = body(t, "Script script_of(uint32_t c)")
        val scripts = if (SCOPE in rest) scoped(root) else names(t, "Script").associateWith { upper(it) }
        val rows = table.find(t)?.groupValues?.get(1) ?: fail("no kOrient table")
        val found = range.findAll(rows).toList()
        if (rows.replace(range, "").replace(",", "").isNotBlank()) fail("kOrient holds a row it cannot read")
        val lo = found.map { value(it.groupValues[1]) }
        val hi = found.map { value(it.groupValues[2]) }
        val of = found.map { orients.indexOf(it.groupValues[3]).also { k -> if (k < 0) fail("kOrient names ${it.groupValues[3]}") } }
        for (k in lo.indices) if (hi[k] < lo[k] || (k > 0 && lo[k] <= hi[k - 1])) fail("kOrient rows are not ascending at ${lo[k]}")
        fun switched(head: String): List<Int> {
            val m = cases.find(body(t, head)) ?: fail("$head is not one switch of cases")
            return case.findAll(m.groupValues[1]).map { value(it.groupValues[1]) }.toList()
        }
        val miss = orientBody.find(body(t, "Orient orient(uint32_t c)").replace(space, " "))?.groupValues?.get(1) ?: fail("orient is not the upper_bound over kOrient")
        if (miss !in orients) fail("orient's default is $miss")
        val opens = switched("bool opens(uint32_t c)")
        val closes = switched("bool closes(uint32_t c)")
        val km = kana.find(body(t, "bool small_kana(uint32_t c)")) ?: fail("small_kana is not one table and one return")
        val small = km.groupValues[1].split(',').map { it.trim() }.filter { it.isNotEmpty() }.map {
            if (!Regex(LIT).matches(it)) fail("small_kana holds $it")
            value(it)
        }
        if (small != small.sorted()) fail("small_kana's table is not sorted")
        val kanaExpr = expr(km.groupValues[2], "small_kana")
        fun returned(head: String): String = expr(ret.find(body(t, head))?.groupValues?.get(1) ?: fail("$head is not one return"), head)
        val blank = returned("bool blank(uint32_t c)")
        val sticks = returned("bool sticks(uint32_t c)")
        val steps = ArrayList<Pair<String, String>>()
        while (true) {
            val m = step.find(rest) ?: break
            if (m.range.first != 0) fail("script_of holds a step it cannot read")
            val sc = scripts[m.groupValues[2]] ?: fail("script_of returns ${m.groupValues[2]}")
            steps += expr(m.groupValues[1], "script_of") to sc
            rest = rest.substring(m.range.last + 1).trim()
        }
        val last = ret.find(rest)?.groupValues?.get(1)?.trim() ?: fail("script_of has no last return")
        val other = scripts[last]
        if (other == null || steps.isEmpty()) fail("script_of ends on $last")
        val o = StringBuilder("package ${Gen.pkg}\n\nobject Vert {\n")
        orients.forEachIndexed { k, n -> o.append("    const val ${upper(n)} = $k\n") }
        scripts.values.forEachIndexed { k, n -> o.append("    const val $n = $k\n") }
        o.append("    private val orientLo = intArrayOf(${lo.joinToString(", ")})\n")
        o.append("    private val orientHi = intArrayOf(${hi.joinToString(", ")})\n")
        o.append("    private val orientOf = intArrayOf(${of.joinToString(", ")})\n")
        o.append("    private val smallKanaK = intArrayOf(${small.joinToString(", ")})\n\n")
        o.append("    fun orient(c: Int): Int {\n")
        o.append("        var lo = 0\n        var hi = orientLo.size - 1\n        var at = -1\n")
        o.append("        while (lo <= hi) {\n            val mid = (lo + hi) ushr 1\n")
        o.append("            if (orientLo[mid] <= c) { at = mid; lo = mid + 1 } else hi = mid - 1\n        }\n")
        o.append("        return if (at >= 0 && c <= orientHi[at]) orientOf[at] else ${upper(miss)}\n    }\n\n")
        o.append("    fun blank(c: Int): Boolean = $blank\n\n")
        o.append("    fun opens(c: Int): Boolean = when (c) {\n        ${opens.joinToString(", ")} -> true\n        else -> false\n    }\n\n")
        o.append("    fun closes(c: Int): Boolean = when (c) {\n        ${closes.joinToString(", ")} -> true\n        else -> false\n    }\n\n")
        o.append("    fun smallKana(c: Int): Boolean = $kanaExpr\n\n")
        o.append("    fun sticks(c: Int): Boolean = $sticks\n\n")
        o.append("    fun script(c: Int): Int {\n")
        for ((e, sc) in steps) o.append("        if ($e) return $sc\n")
        o.append("        return $other\n    }\n\n")
        o.append("    private fun find(a: IntArray, v: Int): Int {\n")
        o.append("        var lo = 0\n        var hi = a.size - 1\n")
        o.append("        while (lo <= hi) {\n            val mid = (lo + hi) ushr 1\n")
        o.append("            when {\n                a[mid] < v -> lo = mid + 1\n                a[mid] > v -> hi = mid - 1\n                else -> return mid\n            }\n        }\n")
        o.append("        return -(lo + 1)\n    }\n}\n")
        return o.toString()
    }
}
