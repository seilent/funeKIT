package net.seilent.funekit.screens.music.albcol

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.Density
import net.seilent.funekit.Roles
import net.seilent.funekit.Scale
import net.seilent.funekit.core.Section
import net.seilent.funekit.gen.Glyphs
import net.seilent.funekit.gen.Tok
import net.seilent.funekit.kit.Accent
import net.seilent.funekit.kit.BoxInk
import net.seilent.funekit.kit.Chrome
import net.seilent.funekit.kit.Covers
import net.seilent.funekit.kit.Edges
import net.seilent.funekit.kit.Ink
import net.seilent.funekit.kit.groundBands
import net.seilent.funekit.kit.Word
import net.seilent.funekit.kit.artTile
import net.seilent.funekit.kit.boxInk
import net.seilent.funekit.kit.clearOf
import net.seilent.funekit.kit.glyph
import net.seilent.funekit.kit.letterGlowOf
import net.seilent.funekit.kit.letterTile
import net.seilent.funekit.kit.pen64
import net.seilent.funekit.kit.ring
import net.seilent.funekit.kit.ringPress
import net.seilent.funekit.kit.roleStyle
import net.seilent.funekit.kit.stack.DrawRecord
import net.seilent.funekit.kit.stack.NO_ALBUM
import net.seilent.funekit.kit.stack.PageKind
import net.seilent.funekit.kit.stack.PagePaint
import net.seilent.funekit.kit.stack.TileHide
import net.seilent.funekit.kit.stack.WordSide
import net.seilent.funekit.kit.stack.restRows
import net.seilent.funekit.kit.stack.shifted
import net.seilent.funekit.kit.textWidth
import net.seilent.funekit.kit.tileGlowOf
import net.seilent.funekit.kit.word
import net.seilent.funekit.kit.wrapRanges
import net.seilent.funekit.px
import net.seilent.funekit.screens.music.album.albumTile
import net.seilent.funekit.screens.music.hub.ART_PEAK
import net.seilent.funekit.screens.music.hub.GridRecord
import net.seilent.funekit.screens.music.hub.KIND_TILE
import net.seilent.funekit.screens.music.hub.TileLights
import net.seilent.funekit.screens.music.hub.glowing
import net.seilent.funekit.screens.music.hub.tileLights
import kotlin.math.max
import kotlin.math.min
import net.seilent.funekit.kit.thumb as drawThumb

class ColInk(val title: List<Word>, val artist: Word, val tracks: List<Word>, val box: BoxInk?) {
    val clear: List<Int> = (title + artist + tracks.take(1)).zipWithNext(::clearOf)
}

class AlbumColDraw(
    val m: AlbumColModel,
    val geo: AlbumColGeo,
    private val inkOf: (ColEntry) -> ColInk,
    private val letterOf: (Int) -> Word,
    val headerSide: WordSide,
    val accent: Color,
    val accentOff: Boolean,
) {
    val s: Scale get() = geo.s
    private val inks = HashMap<ColEntry, ColInk>()
    private val letters = HashMap<Int, Word>()

    fun ink(e: ColEntry): ColInk = inks.getOrPut(e.copy(art = null, boxed = false, hidden = false)) { inkOf(e) }

    fun letter(l: Int): Word = letters.getOrPut(l) { letterOf(l) }

    fun keep(entries: Set<ColEntry>) {
        val keys = entries.map { it.copy(art = null, boxed = false, hidden = false) }.toSet()
        inks.keys.retainAll(keys)
    }

    fun DrawScope.row(e: ColEntry, look: ColLook, k: ColInk?, rec: DrawRecord?, name: String) {
        val sp = s.stdPpu
        if (e.letter >= 0) {
            val t = geo.letterTile()
            val bw = px(if (look.focused) Tok.letterTileBorderFocused else Tok.letterTileBorder, sp)
            val ba = if (look.focused) Tok.alpha_full else Tok.letterTileBorderAlpha
            letterTile(t, bw, ba)
            val w = letter(e.letter)
            val x = (t.x1 - px(Tok.letterInsetX, sp)) - w.width
            val base = (t.y1 - px(Tok.letterInsetBaseline, sp)).toFloat()
            clipRect(t.x0.toFloat(), t.y0.toFloat(), t.x1.toFloat(), t.y1.toFloat()) { word(w, x, base, Ink.white, Roles.letterGlyph.alpha) }
            (rec as? GridRecord)?.edges(name, KIND_TILE, t, Ink.white, ba)
            rec?.word("$name.text", w, x, base, Roles.letterGlyph.alpha)
            return
        }
        if (e.row == null) return
        val side = geo.side
        val t = Edges(0, 0, side, side)
        if (!e.hidden) {
            artTile(t, e.art, if (e.art == null && e.boxed) k?.box else null, Roles.boxCaptionLib, 0, s)
            val grid = rec as? GridRecord
            if (e.art != null) grid?.art("$name.art", t, e.art, 1f, peakOff = ART_PEAK) else if (!e.boxed) grid?.edges("$name.art", KIND_TILE, t, Ink.tile, 1f)
            val c = Offset(geo.ringX.toFloat(), geo.ringDrop.toFloat())
            val stroke = px(if (look.focused) Tok.ringStrokeFocused else Tok.ringStrokeIdle, sp)
            val ra = if (look.focused) Tok.alpha_full else Tok.alpha_mid
            ringPress(geo.ring, stroke, geo.ringX, geo.ringDrop, look.ringLit)
            ring(c, geo.ring.toFloat(), stroke.toFloat(), Ink.white, ra)
            glyph(Glyphs.play, c, geo.ring / RING_SLOT, Ink.white, ra)
        }
        if (k == null) return
        clipRect(geo.textX.toFloat(), 0f, geo.right.toFloat(), side.toFloat()) {
            val tc = if (e.accent) accent else Ink.white
            val n = k.title.size
            var line = geo.titleAt(0)
            k.title.forEachIndexed { i, w ->
                if (i > 0) line += max(geo.titleAt(i) - geo.titleAt(i - 1), k.clear[i - 1])
                word(w, geo.textX.toFloat(), line.toFloat(), tc, Roles.albcolTitle.alpha)
                rec?.word("$name.title$i", w, geo.textX.toFloat(), line.toFloat(), Roles.albcolTitle.alpha, tc)
            }
            line += max(geo.artistAt(n) - geo.titleAt(max(1, n) - 1), if (n > 0) k.clear[n - 1] else 0)
            word(k.artist, geo.textX.toFloat(), line.toFloat(), Ink.white, Roles.albcolArtist.alpha)
            rec?.word("$name.artist", k.artist, geo.textX.toFloat(), line.toFloat(), Roles.albcolArtist.alpha)
            var y = line + max(geo.trackDrop, k.clear.getOrElse(n) { 0 })
            for ((i, w) in k.tracks.withIndex()) {
                if (y + geo.tail > side) break
                word(w, geo.textX.toFloat(), y.toFloat(), Ink.white, Roles.sectionLabel.alpha)
                rec?.word("$name.track$i", w, geo.textX.toFloat(), y.toFloat(), Roles.sectionLabel.alpha)
                y += geo.trackPitch
            }
        }
    }

    internal fun glowsAt(off: Int, now: Long, focusShown: Boolean, name: String): TileLights? {
        val n = m.count
        if (n == 0 || !m.press.glowing(now)) return null
        val t = m.track
        val sp = s.stdPpu
        val side = geo.side
        val l = TileLights()
        for (r in t.first..min(n - 1, t.rowAt(off + geo.view - 1))) {
            val e = m.entry(r)
            val y = geo.boxTop + t.topOf(r) - off
            val look = m.look(r, now, focusShown)
            val level = if (look.ring > 0f) look.lit else 0f
            if (e.letter >= 0) {
                val lt = geo.letterTile()
                val bw = px(if (look.focused) Tok.letterTileBorderFocused else Tok.letterTileBorder, sp)
                if (level > 0f) l.add(letterGlowOf(Edges(lt.x0, lt.y0 + y, lt.x1, lt.y1 + y), bw, level), "$name.row$r.glow", geo.clipTop)
                continue
            }
            if (e.row == null || e.hidden) continue
            val tile = Edges(0, y, side, y + side)
            if (e.art != null) l.holes += tile
            if (level > 0f) l.add(tileGlowOf(tile, e.art == null && e.boxed, level, s), "$name.row$r.art.glow", geo.clipTop)
        }
        return l.takeIf { it.glows.isNotEmpty() }
    }

    internal fun restGlows(now: Long, focusShown: Boolean): TileLights? = glowsAt(m.track.q, now, focusShown, "")

    fun tileArt(album: Long): ImageBitmap? {
        val n = m.count
        for (r in 0 until n) {
            val a = m.row(r) ?: continue
            if (a.id == album) return a.art?.let { m.cover.of(m.art, it, geo.side) }
        }
        return null
    }
}

private const val RING_SLOT = 2f

fun albumColDraw(m: AlbumColModel, s: Scale, measurer: TextMeasurer, fonts: FontFamily.Resolver, density: Density, covers: Covers?, header: WordSide, accent: Color, accentOff: Boolean): AlbumColDraw {
    val geo = AlbumColGeo(s)
    val sp = s.stdPpu
    val ts = roleStyle(Roles.albcolTitle, s, density, Ink.white, ppu = sp)
    val tw = textWidth(Roles.albcolTitle, ts, fonts, density, covers, s.board.fontHanMinPx)
    val us = Accent.bold(ts, accentOff)
    val asStyle = roleStyle(Roles.albcolArtist, s, density, Ink.white, ppu = sp)
    val ks = roleStyle(Roles.sectionLabel, s, density, Ink.white, ppu = sp)
    val box = Roles.boxCaptionLib
    val bs = roleStyle(box, s, density, Ink.white, ppu = sp)
    val ls = roleStyle(Roles.letterGlyph, s, density, Ink.white, ppu = sp)
    val width64 = pen64((geo.right - geo.textX).toFloat())
    fun ink(e: ColEntry): ColInk {
        val a = e.row ?: return ColInk(emptyList(), Word.none, emptyList(), null)
        val title = a.title
        val rows = wrapRanges(title, width64, geo.titleLines) { b, en -> if (en > b) pen64(tw(title.substring(b, en))) else 0 }
        val lines = rows.map { (b, en) -> measurer.word(title.substring(b, en), Roles.albcolTitle, if (e.accent) us else ts, fonts, density, covers, s.board.fontHanMinPx) }
        return ColInk(
            lines,
            measurer.word(a.sub, Roles.albcolArtist, asStyle, fonts, density, covers, s.board.fontHanMinPx),
            e.tracks.map { measurer.word(it, Roles.sectionLabel, ks, fonts, density, covers, s.board.fontHanMinPx) },
            boxInk(measurer, fonts, title, box, bs, Edges(0, 0, geo.side, geo.side), Tok.boxLines.toInt(), sp, density, covers, s.board.fontHanMinPx),
        )
    }
    return AlbumColDraw(
        m,
        geo,
        ::ink,
        { l -> measurer.word(Section.letter(l), Roles.letterGlyph, ls, fonts, density, covers, s.board.fontHanMinPx) },
        header,
        accent,
        accentOff,
    )
}

class AlbumColPaint(
    private val d: AlbumColDraw,
    override val chrome: Chrome,
    private val accent: Color,
) : PagePaint {
    private val m = d.m
    private val geo = d.geo
    override val header: Word = chrome.header
    override val item: Int = -1
    override val grounded: Boolean = false
    override val kind: PageKind = PageKind.Plain
    override val albumCol: Boolean = true
    override val top: Int = geo.clipTop
    override val bottom: Int = geo.bottom
    override val count: Int get() = m.count
    override val scroll: Int get() = m.track.drawn

    override fun rowY(i: Int): Int = geo.boxTop + m.track.topOf(i)

    override fun DrawScope.ground(leave: Float, arrive: Float) = Unit

    override fun DrawScope.row(i: Int, y: Int, now: Long, rec: DrawRecord?, name: String) {
        val e = m.entry(i)
        val look = m.look(i, now, true)
        shifted(rec, 0f, y.toFloat()) { with(d) { row(e, look, ink(e), rec, "$name.row$i") } }
    }

    override fun DrawScope.rest(now: Long, rec: DrawRecord?, name: String) {
        restRows(this@AlbumColPaint, now, rec, name)
        d.glowsAt(m.track.drawn, now, true, name)?.let { tileLights(it, geo.bottom, d.s, rec) }
    }

    override fun wordSide(pivot: Boolean): WordSide? = d.headerSide

    override fun tileRect(album: Long): Edges? = m.rectOf(album)

    override fun DrawScope.tile(album: Long, side: Float, cx: Float, cy: Float, alpha: Float, rec: DrawRecord?) = albumTile(d.tileArt(album), side, cx, cy, alpha, rec)

    override fun hide(h: TileHide?) {
        m.hidden = h?.album ?: NO_ALBUM
    }

    override fun thumbFade(at: Long): Float = m.fade.at(at)

    override fun DrawScope.thumb(fade: Float, rec: DrawRecord?, name: String) {
        val r = geo.thumb(m.track) ?: return
        drawThumb(r, fade)
        rec?.thumbParts("$name.thumb", r, Tok.scrollbar_alpha * fade, groundBands(geo.s.heightPx, true), accent)
    }
}
