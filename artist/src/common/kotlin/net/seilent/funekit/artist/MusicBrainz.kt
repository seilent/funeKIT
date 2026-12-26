package net.seilent.funekit.artist

import net.seilent.funekit.core.Host
import net.seilent.funekit.core.Norm
import net.seilent.funekit.core.Script

object Names {
    private val space = Regex("\\s+")
    private val uuid = Regex("[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}")

    fun fold(s: String?): String = Host.sys.normalize(s ?: "", Norm.NFKC).trim().replace(space, " ").lowercase()

    fun kana(s: String?): String {
        val f = fold(s).map { c -> if (c in '\u3041'..'\u3096' || c == '\u309D' || c == '\u309E') c + 0x60 else c }.joinToString("")
        return Host.sys.normalize(f, Norm.NFC)
    }

    fun mbid(s: String?): String? = s?.trim()?.lowercase()?.takeIf { uuid.matches(it) }

    private val tagTail = Regex("\\s*(【[^【】]*】|\\[[^\\[\\]]*])\\s*$")
    private val channelTail = Regex("^(.*\\S)([\\s\u3000]+(official|Official|OFFICIAL|channel|Channel|公式|チャンネル)|/公式)$")

    private fun base(name: String): String {
        var base = name.trim()
        while (true) {
            val m = tagTail.find(base) ?: break
            val rest = base.substring(0, m.range.first).trim()
            if (rest.isEmpty()) break
            base = rest
        }
        return base
    }

    fun variants(name: String): List<String> {
        val plain = name.trim()
        val base = base(plain)
        val bare = bare(base)
        return (listOf(base) + listOfNotNull(bare) + split(bare ?: base)).map { it.trim() }.filter { it.isNotEmpty() && it != plain }.distinct()
    }

    fun bareOf(name: String): String? = bare(base(name))

    fun bare(s: String): String? = channelTail.find(s.trim())?.groupValues?.get(1)?.trim()

    internal const val LATIN = "A-Za-z0-9\\u00C0-\\u024F"
    private val latinChar = Regex("[$LATIN]")

    fun latin(c: Char) = latinChar.matches(c.toString())

    private fun neighbor(s: String, from: Int, step: Int): Char? {
        var i = from
        while (i in s.indices && s[i].isWhitespace()) i += step
        return s.getOrNull(i)
    }

    private fun joint(s: String, i: Int): Boolean = when (s[i]) {
        '/' -> {
            val a = s.getOrNull(i - 1)
            val b = s.getOrNull(i + 1)
            a != null && b != null && !a.isWhitespace() && !b.isWhitespace() && !(latin(a) && latin(b))
        }
        '×', 'x', 'X' -> {
            val a = neighbor(s, i - 1, -1)
            val b = neighbor(s, i + 1, 1)
            a != null && b != null && !latin(a) && !latin(b) && a !in "×xX/" && b !in "×xX/"
        }
        else -> false
    }

    private fun split(s: String): List<String> {
        val parts = ArrayList<String>()
        var start = 0
        for (i in s.indices) {
            if (joint(s, i)) {
                parts += s.substring(start, i)
                start = i + 1
            }
        }
        if (parts.isEmpty()) return emptyList()
        parts += s.substring(start)
        return parts.map { it.trim() }.filter { it.isNotEmpty() }
    }
}

class Rel(val type: String, val url: String, val ended: Boolean)

class Linked(val id: String, val name: String, val sortName: String)

class Alias(val name: String, val locale: String?, val primary: Boolean, val type: String?)

class MbAliases(val name: String, val aliases: List<Alias>)

object Aliases {
    private val NATIVE = listOf(Script.HAN, Script.HIRAGANA, Script.KATAKANA, Script.HANGUL)
    private val NAMES = setOf("Artist name", "Legal name")

    fun native(name: String, aliases: List<Alias>, query: String): String? {
        val q = Names.fold(query)
        val sys = Host.sys
        val native = NATIVE.map { sys.scriptId(it) }.toSet()
        fun ok(s: String) = Names.fold(s) != q && s.any { it.isLetter() && sys.script(it.code) in native }
        val usable = aliases.filter { it.type != "Search hint" && ok(it.name) }
        fun lang(a: Alias) = a.locale?.substringBefore('_')
        return (usable.firstOrNull { it.primary && lang(it) == "ja" }
            ?: usable.firstOrNull { it.primary && lang(it) != "en" }
            ?: usable.firstOrNull { it.type in NAMES })?.name
            ?: name.takeIf { ok(it) }
    }
}

class MbArtist(val id: String, val name: String, val country: String?, val rels: List<Rel>, val disambiguation: String = "") {
    fun rels(type: String) = rels.filter { it.type == type && !it.ended }
}

class MusicBrainz(private val api: Api, private val base: String = "https://musicbrainz.org/ws/2", log: (String) -> Unit = {}) {
    internal class Named(val id: String?, val same: List<String>)

    internal val server = serverOf(base)

    private val proofs = Proofs<String>(Sources.MUSICBRAINZ, log)

    internal fun named(name: String, skip: Set<String>, run: HttpRun?): Named? {
        val want = Names.fold(name)
        if (want.isEmpty()) return null
        val r = api.json(query(name), run) ?: return null
        val all = r["artists"].list.filter { Names.mbid(it["id"].str) !in skip }
        val top = all.firstOrNull()?.takeIf { it["score"].long == 100L && Names.fold(it["sort-name"].str?.replace(", ", " ")) == want }
        val kana = Names.kana(name)
        val folded = all.filter { matches(it, Names::fold, want) }
        val same = folded.firstOrNull { matches(it, { s -> s?.trim() ?: "" }, name.trim()) }
        val first = same ?: folded.firstOrNull() ?: top ?: all.filter { matches(it, Names::kana, kana) }.singleOrNull()
        return Named(Names.mbid(first?.get("id")?.str), folded.mapNotNull { Names.mbid(it["id"].str) })
    }

    internal fun sole(
        name: String, same: List<String>, titles: List<String>, skip: Set<String>, run: HttpRun?, both: Boolean = false,
    ): String? {
        val want = Names.fold(name)
        fun any(l: List<String>) = l.joinToString(" OR ", "(", ")") { "\"${escape(it)}\"" }
        fun ours(a: J): String? = Names.mbid(a["id"].str)?.takeIf { it !in skip && (it in same || Names.fold(a["name"].str) == want) }
        val q = "recording:${any(titles)} AND (arid:${any(same)} OR artistname:${any(listOf(name.trim()))})"
        val url = "$base/recording/?query=${Api.enc(q)}&fmt=json&limit=100"
        return proofs.of(Triple(url, skip, both), titles.size) {
            val r = api.json(url, run)
            val all = r?.get("recordings")?.list.orEmpty()
            if ((r?.get("count")?.long ?: 0L) > all.size) {
                null
            } else {
                Namesake.sole(titles.map { t ->
                    all.filter { Namesake.key(it["title"].str) == Namesake.key(t) }.flatMap { it["artist-credit"].list }.mapNotNull { ours(it["artist"]) }.toSet()
                }, both)
            }
        }
    }

    fun unique(name: String, skip: Set<String> = emptySet(), run: HttpRun?): String? {
        val want = Names.fold(name)
        if (want.isEmpty()) return null
        val r = api.json(query(name), run) ?: return null
        val all = r["artists"].list.filter { Names.mbid(it["id"].str) !in skip }
        val folded = all.filter { matches(it, Names::fold, want) }
        val one = if (folded.isNotEmpty()) folded.singleOrNull() else all.filter { matches(it, Names::kana, Names.kana(name)) }.singleOrNull()
        return one?.get("id")?.str?.let { Names.mbid(it) }
    }

    fun aliases(id: String, run: HttpRun?): MbAliases? {
        val r = api.json("$base/artist/$id?inc=aliases&fmt=json", run) ?: return null
        return MbAliases(r["name"].str ?: "", r["aliases"].list.mapNotNull { x ->
            val n = x["name"].str ?: return@mapNotNull null
            Alias(n, x["locale"].str, x["primary"].bool == true, x["type"].str)
        })
    }

    fun byUrl(url: String, run: HttpRun?): List<Linked> {
        val r = api.json("$base/url?resource=${Api.enc(url)}&inc=artist-rels&fmt=json", run) ?: return emptyList()
        return r["relations"].list.filter { it["ended"].bool != true }.mapNotNull { x ->
            val a = x["artist"]
            val id = Names.mbid(a["id"].str) ?: return@mapNotNull null
            Linked(id, a["name"].str ?: "", a["sort-name"].str ?: "")
        }.distinctBy { it.id }
    }

    fun searchAll(name: String, run: HttpRun?): List<String> {
        val want = Names.fold(name)
        if (want.isEmpty()) return emptyList()
        val r = api.json(query(name), run) ?: return emptyList()
        return r["artists"].list.filter { matches(it, Names::fold, want) }.mapNotNull { Names.mbid(it["id"].str) }
    }

    private fun query(name: String) = "$base/artist/?query=${Api.enc(escape(name.trim()))}&fmt=json&limit=10"

    private fun matches(a: J, f: (String?) -> String, w: String) =
        f(a["name"].str) == w || f(a["sort-name"].str) == w || a["aliases"].list.any { f(it["name"].str) == w }

    fun artist(id: String, run: HttpRun?): MbArtist? {
        val r = api.json("$base/artist/$id?inc=url-rels&fmt=json", run) ?: return null
        val rels = r["relations"].list.mapNotNull { x ->
            val url = x["url"]["resource"].str ?: return@mapNotNull null
            Rel(x["type"].str ?: "", url, x["ended"].bool == true)
        }
        return MbArtist(id, r["name"].str ?: "", r["country"].str, rels, r["disambiguation"].str ?: "")
    }

    private fun escape(s: String) = buildString {
        for (c in s) {
            if (c in "+-&|!(){}[]^\"~*?:\\/") append('\\')
            append(c)
        }
    }
}
