package net.seilent.funekit.screens.music.nowplaying

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.ClipOp
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.layer.CompositingStrategy
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import net.seilent.funekit.Kit
import net.seilent.funekit.Role
import net.seilent.funekit.Roles
import net.seilent.funekit.core.roundHalfUp
import net.seilent.funekit.fx
import net.seilent.funekit.gen.Glyph
import net.seilent.funekit.gen.Glyphs
import net.seilent.funekit.gen.Tok
import net.seilent.funekit.kit.BAND
import net.seilent.funekit.kit.Chrome
import net.seilent.funekit.kit.Covers
import net.seilent.funekit.kit.Edges
import net.seilent.funekit.kit.GlowText
import net.seilent.funekit.kit.RowGlow
import net.seilent.funekit.kit.pressGlow
import net.seilent.funekit.kit.rolePx
import net.seilent.funekit.kit.Ink
import net.seilent.funekit.kit.InkLine
import net.seilent.funekit.kit.InkRows
import net.seilent.funekit.kit.Metrics
import net.seilent.funekit.kit.StatusInk
import net.seilent.funekit.kit.ThumbRect
import net.seilent.funekit.kit.Word
import net.seilent.funekit.kit.arc
import net.seilent.funekit.kit.glyph
import net.seilent.funekit.kit.motion.Part
import net.seilent.funekit.kit.motion.VariantMotion
import net.seilent.funekit.kit.np.NP_BACK
import net.seilent.funekit.kit.np.NP_MARK
import net.seilent.funekit.kit.np.NpDrop
import net.seilent.funekit.kit.np.NpLayout
import net.seilent.funekit.kit.np.NpRect
import net.seilent.funekit.kit.np.NpWakeBand
import net.seilent.funekit.kit.penPx
import net.seilent.funekit.kit.ring
import net.seilent.funekit.kit.ringHalo
import net.seilent.funekit.kit.ringPress
import net.seilent.funekit.kit.inkGap
import net.seilent.funekit.kit.inkReach
import net.seilent.funekit.kit.inkRows
import net.seilent.funekit.kit.roleStyle
import net.seilent.funekit.kit.stack.DrawRecord
import net.seilent.funekit.kit.stack.NpRole
import net.seilent.funekit.kit.stack.PageKind
import net.seilent.funekit.kit.stack.PagePaint
import net.seilent.funekit.kit.stack.zoomed
import net.seilent.funekit.kit.statusRow
import net.seilent.funekit.kit.thumb
import net.seilent.funekit.kit.word
import net.seilent.funekit.px
import kotlin.math.PI
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.roundToLong
import kotlin.math.sin

private const val HALF = 2
private const val HALF_TURN = 180.0

private fun roundHalfUpL(d: Double): Long = if (d.isNaN()) 0L else d.roundToLong()

fun npFromRole(s: NpLayout): Role = Roles.sectionLabel

fun npNextRole(s: NpLayout, variant: Boolean): Role = if (variant) Roles.npCount else Roles.npViewNext(s.s.board)

fun npTimeRole(s: NpLayout): Role = Roles.npViewTime

class NpInk(val shown: NpShown, val artist: Word, val album: Word, val title: Word, val next: List<Word>, val from: Word, val g: NpLayout, val faces: Map<String, Word> = emptyMap())

class NpMeasure(val g: NpLayout, val measurer: TextMeasurer, val fonts: FontFamily.Resolver, val density: Density, val covers: Covers?) {
    fun word(t: String, r: Role): Word = measurer.word(t, r, roleStyle(r, g.s, density, Ink.white, ppu = g.p), fonts, density, covers, g.s.board.fontHanMinPx)

    private fun line(w: Word, r: Role, y: Int): InkLine = InkLine(w, roleStyle(r, g.s, density, Ink.white, ppu = g.p), penPx(g.textX64), y)

    private fun rows(l: InkLine, r: Role, x0: Int = g.textClip.x0, x1: Int = g.textClip.x1): InkRows =
        inkRows(l, max(x0, g.textClip.x0), min(x1, g.textClip.x1), r, fonts, density, covers, g.s.board.fontHanMinPx)

    private fun drop(artist: Word, album: Word, title: Word, from: Word?): NpDrop {
        val clear = Tok.markClearPx.roundToInt()
        val ar = Roles.npViewArtist
        val lr = Roles.npViewAlbum
        val a = line(artist, ar, g.artistY)
        val l = line(album, lr, g.albumY)
        fun gap(enough: Int) = inkGap(a, l, g.textClip.x0, g.textClip.x1, enough, ar, fonts, density, covers, g.s.board.fontHanMinPx)
        val rise = clear - gap(clear)
        var down = 0
        var up = 0
        var left = 0
        if (from != null && from.inked) {
            val fr = npFromRole(g)
            val f = line(from, fr, g.fromY)
            fun need(o: InkRows, u: InkRows) = clear - (a.base - rise + u.top - f.base - o.bottom)
            if (need(inkRows(from), inkRows(artist)) > 0) {
                val top = rows(a, ar)
                if (rise > 0 || top.top < inkRows(word(BAND, ar)).top) left = max(0, need(rows(f, fr), top))
            }
            if (left > 0) {
                if (rise == 0) down = gap(clear + left) - clear
                left -= down
                val room = if (g.landscape) rows(f, fr).top - g.statusClip else rows(f, fr, g.ringRect.x0, g.ringRect.x1).top - g.ringRect.y1
                up = min(left, max(0, f.base + room - clear))
                left -= up
            }
        }
        var both = 0
        var art = 0
        if (!g.landscape) {
            fun under(r: InkRows) = g.artY - clear - l.base - r.bottom
            var room = under(inkRows(album))
            if (room < left) room = under(rows(l, lr, g.artX, g.artX + g.artSide))
            if (room < left) {
                val tr = Roles.npViewTitle
                val most = g.titleY + rows(line(title, tr, g.titleY), tr).top - clear - g.timeBase - inkRows(word(npTime(0L), npTimeRole(g))).bottom
                art = min(left - room, max(0, most))
            }
            both = min(left, max(0, room + art))
        }
        return NpDrop(-up, down - rise + both, both, art, max(0, -inkRows(artist).top - Metrics.ascent(rolePx(ar, g.s, g.p))))
    }

    fun ink(n: NpShown, variant: Boolean, faces: List<String> = emptyList()): NpInk {
        val nr = npNextRole(g, variant)
        val artist = word(n.artist, Roles.npViewArtist)
        val album = word(n.album, Roles.npViewAlbum)
        val title = word(n.title, Roles.npViewTitle)
        val from = word(n.from, npFromRole(g))
        return NpInk(
            n,
            artist,
            album,
            title,
            (0 until g.nextLines).map { word(n.nextLine(it), nr) },
            from,
            g.with(drop(artist, album, title, from.takeIf { variant })),
            faces.associateWith { word(it, Roles.npRingText(g.s.board)) },
        )
    }

    fun time(t: NpTimes): NpTimeInk {
        val r = npTimeRole(g)
        return NpTimeInk(t, word(t.left, r), t.right?.let { word(it, r) })
    }
}

data class NpTimes(val left: String, val right: String?, val fill: Int, val shown: Boolean)

class NpTimeInk(val t: NpTimes, val left: Word, val right: Word?)

class NpDrawn {
    var times: NpTimes? = null
        private set
    var place = 0L
        private set

    fun set(times: NpTimes, place: Long) {
        this.times = times
        this.place = place
    }

    fun clear() {
        times = null
    }
}

internal fun npPlace(m: NowPlayingModel, now: Long, nanos: Long): Long = if (m.slideHeld(now)) m.heldPos else m.position(now, nanos)

fun npTimes(g: NpLayout, m: NowPlayingModel, now: Long, nanos: Long): NpTimes {
    val n = m.shownAt(now)
    val dur = if (m.keySeeking && !m.seeking) m.keySeekDur else n.durationMs
    val nout = m.noOutAt(now)
    if (m.variant && dur <= 0 && !nout) return NpTimes("", null, 0, false)
    val pos = npPlace(m, now, nanos)
    val w = g.bar.w
    val fill = if (dur > 0) (pos.coerceIn(0L, dur) * w / dur).toInt() else 0
    if (nout) return NpTimes(NO_AUDIO_OUTPUT, null, fill, true)
    return NpTimes(npTime(pos), if (dur > 0) npRemaining(dur, pos) else null, fill, true)
}

internal fun npTimesDue(g: NpLayout, m: NowPlayingModel, now: Long, nanos: Long): Long? {
    if (m.lyricsShown() || !m.ticking()) return null
    val tick = NowPlayingModel.TICK
    if (m.seeking || m.keySeeking || (m.phone?.speed ?: 1f) <= 0f) return now - now.mod(tick) + tick
    if (m.phone == null && !m.state.anchor.running) return null
    val at = lyricAt(m, now, nanos)
    val pos = at.pos
    val end = m.phone?.durationMs ?: m.state.anchor.durationMs
    if (end in 1L..pos) return null
    val dur = m.shownAt(now).durationMs
    fun wall(ms: Long): Long = (ms * SPEED_PCT + at.speedPct - 1) / at.speedPct
    val left = wall(SECOND - pos % SECOND)
    if (dur <= pos) return now + left + DUE_SLACK_MS
    val right = wall(min((dur - pos) % SECOND + 1, dur - pos))
    val line = max(tick, wall(px(1f, g.p) * dur / max(1, g.bar.w)))
    return now + min(left, min(right, line)) + DUE_SLACK_MS
}

private const val NANOS_PER_MS = 1000000L
private const val DUE_SLACK_MS = 1L

internal const val NO_AUDIO_OUTPUT = "NO AUDIO OUTPUT"

fun npNanosAt(at: Long): Long = Kit.host.elapsedNs() - (Kit.host.uptimeMs() - at) * NANOS_PER_MS

fun timeRight64(g: NpLayout, left: Float, right: Float, durationMs: Long): Int {
    val pair = pen(left) + g.timePair64 + pen(right)
    val edge = if (durationMs >= NP_HOUR_MS || pair > g.art64) g.timeWideRight64 else g.timeRight64
    return edge - pen(right)
}

private fun pen(w: Float): Int = (w * PEN).roundToInt()

private const val PEN = 64f

data class NpRingLook(val glyph: String, val lit: Boolean, val focused: Boolean, val press: Float, val face: String? = null, val shown: Boolean = true)

data class NpRingsLook(val rings: List<NpRingLook>)

data class NpBackLook(val hidden: Boolean, val press: Float)

data class NpMarkLook(val shown: Boolean, val press: Float)

data class NpTextLook(val shown: NpShown, val covers: List<NpCover>)

data class NpCover(val dx: Int, val art: ImageBitmap?)

fun npRingsLook(m: NowPlayingModel, now: Long, hideFocus: Boolean): NpRingsLook {
    m.revision
    return NpRingsLook(
        (0 until m.rings()).map { i ->
            val dead = m.ringDead(i)
            val focused = !dead && !hideFocus && m.knobShown(now) && !m.titleFocus && m.ring == i
            val lit = if (dead) false else if (m.variant && i == 0) focused else m.on(i)
            NpRingLook(m.glyph(i), lit, focused, m.press[i].at(now.toFloat()).lit, m.face(i), m.ringShown(i))
        },
    )
}

fun npBackLook(m: NowPlayingModel, now: Long, hideFocus: Boolean): NpBackLook {
    m.revision
    return NpBackLook(hideFocus, m.press[NP_BACK].at(now.toFloat()).lit)
}

fun npMarkLook(m: NowPlayingModel, now: Long): NpMarkLook {
    m.revision
    return NpMarkLook(m.markAt(now) && (!m.variant || m.lyrics.phoneLyrics), m.press[NP_MARK].at(now.toFloat()).factor)
}

fun npTextLook(m: NowPlayingModel, g: NpLayout, now: Long): NpTextLook {
    m.revision
    return NpTextLook(m.shownAt(now), npCovers(m, g, now))
}

fun npCovers(m: NowPlayingModel, g: NpLayout, now: Long): List<NpCover> {
    if (!m.slideBusy()) return emptyList()
    val sl = m.slide
    val o = roundHalfUp(m.slideOffset(now) * g.p)
    val w = px(g.s.w, g.p)
    sl.target?.let {
        val left = if (m.shown.track == sl.start) m.shownArt else sl.leaving
        return listOf(NpCover(o, m.coverOf(it)), NpCover(o - sl.dir * w, left))
    }
    val out = mutableListOf(NpCover(o, m.shown.track?.let(m::coverOf)))
    sl.next?.let { out += NpCover(o + w, m.coverOf(it)) }
    sl.prev?.let { out += NpCover(o - w, m.coverOf(it)) }
    return out
}

fun npStatusAlpha(m: NowPlayingModel, now: Long): Float {
    m.revision
    return m.idleAlpha(now)
}

internal data class NpFadeLook(val held: Boolean, val frame: VariantMotion.Frame?)

internal fun npFadeLook(m: NowPlayingModel, now: Long): NpFadeLook {
    m.revision
    return NpFadeLook(m.variantHeld, m.variantFade(now))
}

internal fun npArtFade(m: NowPlayingModel, now: Long): Float {
    m.revision
    return m.artFade(now)
}

private fun glyphOf(name: String): Glyph = when (name) {
    NowPlayingModel.SHUFFLE -> Glyphs.shuffle
    NowPlayingModel.HEART -> Glyphs.heart
    NowPlayingModel.HEART_BROKEN -> Glyphs.heartBroken
    NowPlayingModel.PLAY -> Glyphs.play
    NowPlayingModel.PAUSE -> Glyphs.pause
    else -> Glyphs.repeat
}

fun DrawScope.npBackRing(g: NpLayout, l: NpBackLook, alpha: Float, rec: DrawRecord?, originClip: Boolean = true) {
    val c = Offset(g.backCx.toFloat(), g.backCy.toFloat())
    val a = (if (l.hidden) Tok.alpha_mid else Tok.alpha_full) * alpha
    if (a <= 0f) return
    val d = g.backSize.toFloat()
    val stroke = (if (l.hidden) g.backStrokeIdle else g.backStroke).toFloat()
    val draw: DrawScope.() -> Unit = {
        ringPress(g.backSize, stroke.toInt(), g.backCx, g.backCy, l.press, alpha)
        ring(c, d, stroke, Ink.white, a)
        glyph(Glyphs.back, c, g.backGlyph.toFloat(), Ink.white, a)
    }
    if (originClip) clipRect(0f, 0f, g.backClip.x1.toFloat(), g.backClip.y1.toFloat()) { draw() } else draw()
    rec?.ring("np.back", c, d, a)
    rec?.glyphs("np.back.glyph", listOf(Glyphs.back), c, g.backGlyph.toFloat(), a, d, stroke)
}

internal fun DrawScope.npBackRings(halves: List<NpHalf>, l: NpBackLook, alpha: Float) {
    halves.forEach { h -> if (NpPart.Back in h.parts) translate(h.x.toFloat(), (h.y - h.dy).toFloat()) { npBackRing(h.g, l, alpha, null, originClip = h.flat) } }
}

fun DrawScope.npTop(g: NpLayout, ink: NpInk, variant: Boolean, alpha: Float, rec: DrawRecord?, role: NpRole? = null) {
    val c = g.textClip
    val x = penPx(g.textX64)
    clipRect(c.x0.toFloat(), 0f, c.x1.toFloat(), size.height) {
        if (variant && (role == null || role == NpRole.Sub)) {
            val fr = npFromRole(g)
            word(ink.from, x, g.fromY.toFloat(), Ink.white, fr.alpha * alpha)
            rec?.word("np.from", ink.from, x, g.fromY.toFloat(), fr.alpha * alpha)
        }
        if (role != null && role != NpRole.Plane) return@clipRect
        val aa = Roles.npViewArtist.alpha * alpha
        val ba = Roles.npViewAlbum.alpha * alpha
        word(ink.artist, x, g.artistY.toFloat(), Ink.white, aa)
        word(ink.album, x, g.albumY.toFloat(), Ink.white, ba)
        rec?.word("np.artist", ink.artist, x, g.artistY.toFloat(), aa)
        rec?.word("np.album", ink.album, x, g.albumY.toFloat(), ba)
    }
}

fun DrawScope.npArt(g: NpLayout, art: ImageBitmap?, variant: Boolean, alpha: Float, fade: Float, covers: List<NpCover> = emptyList()) {
    if (alpha <= 0f) return
    val side = g.artSide
    if (variant && art == null) {
        glyph(Glyphs.bluetooth, Offset((g.artX + side / HALF).toFloat(), (g.artY + side / HALF).toFloat()), g.btGlyph.toFloat(), Ink.white, alpha)
        return
    }
    if (covers.isNotEmpty()) {
        clipRect(0f, g.artY.toFloat(), g.s.widthPx.toFloat(), (g.artY + side).toFloat()) {
            for (c in covers) {
                val img = c.art
                if (img != null && img.width == side) {
                    drawImage(img, IntOffset.Zero, IntSize(side, side), IntOffset(g.artX + c.dx, g.artY), IntSize(side, side), alpha)
                } else {
                    drawRect(Ink.tile, Offset((g.artX + c.dx).toFloat(), g.artY.toFloat()), Size(side.toFloat(), side.toFloat()), alpha)
                }
            }
        }
        return
    }
    if (art != null && art.width == side) {
        if (fade < 1f) drawRect(Ink.tile, Offset(g.artX.toFloat(), g.artY.toFloat()), Size(side.toFloat(), side.toFloat()), alpha)
        if (fade > 0f) drawImage(art, IntOffset.Zero, IntSize(side, side), IntOffset(g.artX, g.artY), IntSize(side, side), alpha * fade)
    } else {
        drawRect(Ink.tile, Offset(g.artX.toFloat(), g.artY.toFloat()), Size(side.toFloat(), side.toFloat()), alpha)
    }
}

fun DrawScope.npMark(g: NpLayout, l: NpMarkLook, alpha: Float, rec: DrawRecord?) {
    if (!l.shown) return
    val a = Tok.alpha_mid * alpha
    if (a <= 0f) return
    val c = Offset(g.markX.toFloat(), g.markY.toFloat())
    val s = g.ringD.toFloat()
    val stroke = g.ringStroke.toFloat()
    ring(c, s, stroke, Ink.white, a, l.press)
    val mic = (s.toInt() / HALF).toFloat()
    glyph(Glyphs.micHead, c, mic, Ink.white, a, l.press)
    glyph(Glyphs.micBase, c, mic, Ink.white, a, l.press)
    rec?.ring("np.mark", c, s * l.press, a)
}

fun DrawScope.npTimeBand(g: NpLayout, t: NpTimeInk, durationMs: Long, accent: Color, alpha: Float, rec: DrawRecord?) {
    if (!t.t.shown) return
    val a = alpha
    val b = g.bar
    drawRect(Ink.white, Offset(b.x0.toFloat(), b.y0.toFloat()), Size(b.w.toFloat(), b.h.toFloat()), Tok.npBarTrack * a)
    if (t.t.fill > 0) drawRect(accent, Offset(b.x0.toFloat(), b.y0.toFloat()), Size(t.t.fill.toFloat(), b.h.toFloat()), a)
    val r = npTimeRole(g)
    val ta = r.alpha * a
    val x = penPx(g.timeX64)
    word(t.left, x, g.timeBase.toFloat(), Ink.white, ta)
    rec?.word("np.time.left", t.left, x, g.timeBase.toFloat(), ta)
    val right = t.right ?: return
    val rx = timeRight64(g, t.left.width, right.width, durationMs)
    val px = penPx(rx)
    word(right, px, g.timeBase.toFloat(), Ink.white, ta)
    rec?.word("np.time.right", right, px, g.timeBase.toFloat(), ta)
}

fun npTitleGlow(m: NowPlayingModel, now: Long): Float? = m.titleGlow.level(now).takeIf { it > 0f }

fun DrawScope.npTitle(g: NpLayout, ink: NpInk, variant: Boolean, alpha: Float, rec: DrawRecord?, glow: RowGlow? = null, mark: Boolean = false, role: NpRole? = null) {
    val a = Roles.npViewTitle.alpha * alpha
    val c = g.textClip
    val x1 = if (mark) g.markClip else c.x1
    if (glow != null && (role == null || role == NpRole.Plane)) pressGlow(glow.glow, listOf(GlowText(ink.title, g.textX64, g.titleY, rolePx(Roles.npViewTitle, g.s))), Edges(c.x0, c.y0, x1, c.y1), g.s.ppu, glow.level * alpha)
    clipRect(c.x0.toFloat(), 0f, x1.toFloat(), size.height) {
        val x = penPx(g.textX64)
        if (role == null || role == NpRole.Plane) {
            word(ink.title, x, g.titleY.toFloat(), Ink.white, a)
            rec?.word("np.title", ink.title, x, g.titleY.toFloat(), a)
        }
        if (role != null && role != NpRole.Sub) return@clipRect
        val nr = npNextRole(g, variant)
        val na = nr.alpha * alpha
        val nx = penPx(g.nextX64)
        ink.next.forEachIndexed { i, w ->
            word(w, nx, g.nextBase(i).toFloat(), Ink.white, na)
            rec?.word("np.next$i", w, nx, g.nextBase(i).toFloat(), na)
        }
    }
}

fun DrawScope.npRings(g: NpLayout, l: NpRingsLook, alpha: Float, rec: DrawRecord?, faces: Map<String, Word> = emptyMap()) {
    val d = g.ringD.toFloat()
    val cy = g.ringCy.toFloat()
    l.rings.forEachIndexed { i, r ->
        if (!r.shown) return@forEachIndexed
        val c = Offset(g.ringCx(i).toFloat(), cy)
        val stroke = (if (r.focused) g.ringStrokeFocused else g.ringStroke).toFloat()
        val ringA = Tok.motion_idleAlpha * alpha
        val ga = (if (r.lit) Tok.alpha_full else Tok.alpha_mid) * alpha
        ringPress(g.ringD, stroke.toInt(), g.ringCx(i), g.ringCy, r.press, alpha)
        val one = r.face == null && r.glyph == NowPlayingModel.REPEAT_ONE
        if (one) {
            arc(c, d, stroke, Tok.ringArcStart, Tok.npRepeatOneSweep, Ink.white, ringA)
            val ang = Tok.npRepeatOneAt * PI / HALF_TURN
            val rr = Tok.npRepeatOneR * g.p
            val oc = Offset(c.x + roundHalfUpL(rr * sin(ang)).toFloat(), c.y - roundHalfUpL(rr * cos(ang)).toFloat())
            glyph(Glyphs.one, oc, g.repeatOne.toFloat(), Ink.white, ga)
        } else {
            ring(c, d, stroke, Ink.white, ringA)
        }
        val w = r.face?.let { faces[it] }
        if (w != null) {
            word(w, c.x - (w.inkLeft + w.inkRight) / HALF, c.y - (w.inkTop + w.inkBottom) / HALF, Ink.white, ringA)
            rec?.ring("np.ring$i", c, d, ringA)
            return@forEachIndexed
        }
        val gs = (d.toInt() / HALF).toFloat()
        glyph(glyphOf(r.glyph), c, gs, Ink.white, ga)
        rec?.ring("np.ring$i", c, d, ringA)
        rec?.glyphs("np.ring$i.glyph", listOf(glyphOf(r.glyph)), c, gs, ga, d, stroke)
    }
}

class NpFrame(
    val text: NpTextLook,
    val back: NpBackLook,
    val mark: NpMarkLook,
    val rings: NpRingsLook,
    val status: Float,
    val art: Float = 1f,
    val glow: RowGlow? = null,
)

fun npFrame(m: NowPlayingModel, g: NpLayout, now: Long, hideFocus: Boolean): NpFrame =
    NpFrame(npTextLook(m, g, now), npBackLook(m, now, hideFocus), npMarkLook(m, now), npRingsLook(m, now, hideFocus), npStatusAlpha(m, now), m.artIn(now), npTitleGlow(m, now)?.let { RowGlow(m.titleGlow, it) })

fun DrawScope.npPage(
    g: NpLayout,
    f: NpFrame,
    ink: NpInk,
    time: NpTimeInk,
    art: ImageBitmap?,
    status: StatusInk?,
    accent: Color,
    accentOff: Boolean,
    variant: Boolean,
    rec: DrawRecord?,
) = npParts(g, f, ink, time, art, status, accent, accentOff, variant, rec, NP_PARTS)

fun DrawScope.npParts(
    g: NpLayout,
    f: NpFrame,
    ink: NpInk,
    time: NpTimeInk,
    art: ImageBitmap?,
    status: StatusInk?,
    accent: Color,
    accentOff: Boolean,
    variant: Boolean,
    rec: DrawRecord?,
    parts: Set<NpPart>,
    role: NpRole? = null,
) {
    fun on(r: NpRole) = role == null || role == r
    fun drawArt() { if (NpPart.Art in parts && on(NpRole.Tile)) npArt(g, art, variant, 1f, f.art, f.text.covers) }
    if (NpPart.Back in parts && role == null) npBackRing(g, f.back, 1f, rec)
    if (g.landscape) drawArt()
    if (NpPart.Top in parts) npTop(g, ink, variant, 1f, rec, role)
    if (!g.landscape) drawArt()
    if (NpPart.Mark in parts && on(NpRole.Plane)) npMark(g, f.mark, 1f, rec)
    if (NpPart.Times in parts && on(NpRole.Sub)) npTimeBand(g, time, f.text.shown.durationMs, accent, 1f, rec)
    if (NpPart.Title in parts) npTitle(g, ink, variant, 1f, rec, f.glow, f.mark.shown, role)
    if (NpPart.Rings in parts && on(NpRole.Row)) npRings(g, f.rings, 1f, rec, ink.faces)
    if (status != null && NpPart.Status in parts && on(NpRole.Plane)) statusRow(status, accent, accentOff, f.status)
}

internal val NP_LYRIC_HIDES: Set<NpPart> = setOf(NpPart.Top, NpPart.Art, NpPart.Mark, NpPart.Times, NpPart.Title)

private class RoleBox(val role: NpRole, val x0: Int, val y0: Int, val x1: Int, val y1: Int) {
    fun meets(r: NpRect): Boolean = x0 < r.x1 && r.x0 < x1 && y0 < r.y1 && r.y0 < y1
}

private fun roleBoxes(g: NpLayout, f: NpFrame, ink: NpInk, time: NpTimeInk, art: ImageBitmap?, variant: Boolean, parts: Set<NpPart>): List<RoleBox> {
    val out = ArrayList<RoleBox>()
    fun box(r: NpRole, x0: Int, y0: Int, x1: Int, y1: Int) {
        if (x1 > x0 && y1 > y0) out += RoleBox(r, x0, y0, x1, y1)
    }
    fun text(r: NpRole, w: Word, x: Float, base: Int, c0: Int = Int.MIN_VALUE, c1: Int = Int.MAX_VALUE) {
        if (w.inked) box(r, max(c0, floor(x + w.inkLeft).toInt()), floor(base + w.inkTop).toInt(), min(c1, ceil(x + w.inkRight).toInt()), ceil(base + w.inkBottom).toInt())
    }
    fun disc(r: NpRole, cx: Int, cy: Int, d: Int) {
        val h = d - d / HALF
        box(r, cx - h, cy - h, cx + h, cy + h)
    }
    fun slot(r: NpRole, cx: Int, cy: Int, d: Int) = box(r, cx - (d shr 1), cy - (d shr 1), cx - (d shr 1) + d, cy - (d shr 1) + d)
    val c = g.textClip
    val tx = penPx(g.textX64)
    if (NpPart.Top in parts) {
        if (variant) text(NpRole.Sub, ink.from, tx, g.fromY, c.x0, c.x1)
        text(NpRole.Plane, ink.artist, tx, g.artistY, c.x0, c.x1)
        text(NpRole.Plane, ink.album, tx, g.albumY, c.x0, c.x1)
    }
    if (NpPart.Art in parts) {
        val side = g.artSide
        val covers = f.text.covers
        if (covers.isEmpty() || (variant && art == null)) box(NpRole.Tile, g.artX, g.artY, g.artX + side, g.artY + side)
        else for (k in covers) box(NpRole.Tile, g.artX + k.dx, g.artY, g.artX + k.dx + side, g.artY + side)
    }
    if (NpPart.Mark in parts && f.mark.shown) disc(NpRole.Plane, g.markX, g.markY, g.ringD)
    if (NpPart.Times in parts && time.t.shown) {
        val b = g.bar
        box(NpRole.Sub, b.x0, b.y0, b.x1, b.y1)
        text(NpRole.Sub, time.left, penPx(g.timeX64), g.timeBase)
        val right = time.right
        if (right != null) text(NpRole.Sub, right, penPx(timeRight64(g, time.left.width, right.width, f.text.shown.durationMs)), g.timeBase)
    }
    if (NpPart.Title in parts) {
        val x1 = if (f.mark.shown) g.markClip else c.x1
        text(NpRole.Plane, ink.title, tx, g.titleY, c.x0, x1)
        val gl = f.glow
        val w = ink.title
        if (gl != null && w.inked) {
            val r = px(gl.glow.dilate, g.s.ppu) + px(gl.glow.blur, g.s.ppu)
            box(NpRole.Plane, max(c.x0 - r, floor(tx + w.inkLeft).toInt() - r), floor(g.titleY + w.inkTop).toInt() - r, min(x1, ceil(tx + w.inkRight).toInt() + r), ceil(g.titleY + w.inkBottom).toInt() + r)
        }
        val nx = penPx(g.nextX64)
        ink.next.forEachIndexed { i, w -> text(NpRole.Sub, w, nx, g.nextBase(i), c.x0, x1) }
    }
    if (NpPart.Rings in parts) {
        val halo = ringHalo(g.ringD)
        f.rings.rings.forEachIndexed { i, r ->
            if (!r.shown) return@forEachIndexed
            val cx = g.ringCx(i)
            disc(NpRole.Row, cx, g.ringCy, g.ringD)
            if (r.press > 0f) slot(NpRole.Row, cx, g.ringCy, g.ringD + HALF * halo)
            if (r.face == null && r.glyph == NowPlayingModel.REPEAT_ONE) {
                val ang = Tok.npRepeatOneAt * PI / HALF_TURN
                val rr = Tok.npRepeatOneR * g.p
                slot(NpRole.Row, cx + roundHalfUpL(rr * sin(ang)).toInt(), g.ringCy - roundHalfUpL(rr * cos(ang)).toInt(), g.repeatOne)
            }
        }
    }
    return out
}

class NpZoom(val k: Float, val x: Float, val y: Float)

private fun DrawScope.zoomCut(z: NpZoom, c: NpRect, block: DrawScope.() -> Unit) =
    clipRect(ceil(c.x0 * z.k + (z.x - z.x * z.k)), ceil(c.y0 * z.k + (z.y - z.y * z.k)), floor(c.x1 * z.k + (z.x - z.x * z.k)), floor(c.y1 * z.k + (z.y - z.y * z.k)), block = block)

private data class NpViewKey(val shown: NpShown, val playing: Boolean, val variant: Boolean, val halves: List<NpHalf>)

class NpInks(private val measure: NpMeasure, private val m: NowPlayingModel, private val lyricHalf: Boolean = true) {
    private var key: NpShown? = null
    private var keyVariant = false
    private var keyFaces: List<String> = emptyList()
    private var held: NpInk? = null
    private var half: NpHalf? = null
    private var times: NpTimes? = null
    private var timeInk: NpTimeInk? = null
    private val table by lazy { LyricTable.of(measure.g.s) }
    private var lyricsKey: Triple<Int, String, String>? = null
    private var lyricsInk: LyricsInk? = null
    private var tallTexts: List<String> = emptyList()
    private var tallVoices: List<String> = emptyList()
    private var tallTable: LyricTable? = null

    private fun tableOf(texts: List<String>, voices: List<String>): LyricTable = tallTable?.takeIf { tallTexts == texts && tallVoices == voices } ?: run {
        val g = measure.g
        fun reach(of: List<String>) = inkReach(of, roleStyle(table.plain, g.s, measure.density, Ink.white, ppu = g.p), measure.fonts, measure.density)
        table.holding(reach(texts), reach(voices), fx(g.p))
    }.also {
        tallTexts = texts
        tallVoices = voices
        tallTable = it
    }

    fun lyrics(): LyricsInk {
        val l = m.lyrics
        val n = m.shown
        val k = Triple(l.gen, n.title, n.next)
        val h = lyricsInk
        if (h != null && lyricsKey == k) return h
        val lines = l.lines.map { it.text }
        val t = tableOf(if (l.has(n.track)) lines.ifEmpty { l.plain } else listOf(n.title, n.next), l.lines.flatMap { s -> s.roles.map { it.text } })
        return LyricsInk(t, measure.g, measure.measurer, measure.fonts, measure.density, measure.covers, lines, l.lines, n.title, n.next, l.plain, h, l.gen).also {
            lyricsKey = k
            lyricsInk = it
        }
    }

    fun ink(now: Long): NpInk {
        val n = m.shownAt(now)
        val h = held
        val f = m.faces()
        if (h != null && key == n && keyVariant == m.variant && keyFaces == f) return h
        return measure.ink(n, m.variant, f).also {
            keyFaces = f
            key = n
            keyVariant = m.variant
            held = it
        }
    }

    internal fun wrapLyrics(now: Long): Boolean {
        val l = m.lyrics
        if (!lyricHalf || !m.lyricsShown() || !l.has(m.shown.track)) return false
        val k = lyrics()
        if (l.lines.isNotEmpty()) {
            val line = l.index(lyricAt(m, now))
            return line != LYRIC_NONE && k.makeSome(line, l.after(line))
        }
        if (k.plainWhole) return false
        k.wrapSome()
        l.wrapped()
        return !k.plainWhole
    }

    fun prime(now: Long, lyrics: Boolean = true) {
        ink(now)
        time(now, npNanosAt(now))
        if (lyrics && lyricHalf && m.lyricsShown()) primeLyrics(now)
    }

    private fun primeLyrics(now: Long) {
        val k = lyrics()
        when (val v = m.lyrics.shownView(now, lyricAt(m, now))) {
            LyricView.Blank -> Unit
            LyricView.Plain -> {
                val p = lyricPlain(measure.g, k.t)
                k.plain(p.spec, p.ahead(m.lyrics.plainTrack.q))
            }
            is LyricView.Column -> k.column(v.lit(m, k, now)).draws.forEach { d ->
                listOfNotNull(d.old, d.new).forEach { k.words(it.block.line, it.block.kind) }
            }
        }
    }

    fun shownInk(now: Long): NpInk = held ?: ink(now)

    internal fun placed(h: NpHalf, now: Long): NpHalf {
        val g = shownInk(now).g
        return half?.takeIf { it.g === g } ?: h.placed(g).also { half = it }
    }

    fun shownTime(now: Long): NpTimeInk = timeInk ?: time(now, npNanosAt(now))

    fun time(now: Long, nanos: Long): NpTimeInk {
        val t = npTimes(measure.g, m, now, nanos)
        val h = timeInk
        if (h != null && times == t) return h
        return measure.time(t).also {
            times = t
            timeInk = it
        }
    }
}

class NpPaint(
    private val g: NpLayout,
    private val m: NowPlayingModel,
    private val halves: List<Pair<NpHalf, NpInks>>,
    private val art: () -> ImageBitmap?,
    private val accent: Color,
    private val hideFocus: () -> Boolean = { true },
    private val status: () -> StatusInk? = { null },
    private val accentOff: Boolean = false,
    private val drawTimes: Boolean = false,
) : PagePaint {
    override val nowPlaying: Boolean = true

    override val chrome: Chrome? = null
    override val header: Word? = null
    override val item = -1
    override val grounded = false
    override val kind = PageKind.Plain
    override val top = 0
    override val bottom = g.s.heightPx
    override val count = 0

    override fun rowY(i: Int) = 0

    override fun DrawScope.ground(leave: Float, arrive: Float) = Unit

    override fun DrawScope.row(i: Int, y: Int, now: Long, rec: DrawRecord?, name: String) = Unit

    override fun DrawScope.rest(now: Long, rec: DrawRecord?, name: String) = page(now, rec) { it }

    override fun npRing(): Edges {
        val h = halves.map { it.first }.holding(NpPart.Back)
        val r = h.g.ringRect
        val y = h.y - h.dy
        return Edges(r.x0 + h.x, r.y0 + y, r.x1 + h.x, r.y1 + y)
    }

    internal var corner: IntOffset = IntOffset.Zero

    internal val variant: Boolean get() = m.variant

    private val fade = Paint()
    private var bandsLayer: GraphicsLayer? = null
    private var bandsOwner: Any? = null
    private var bandsAt = -1L
    private var bandsFrom = -1L
    private var bandsKey: NpViewKey? = null
    private var bandsSize = IntSize.Zero
    private var bandsCorner = IntOffset.Zero

    private var rolesAt = Long.MIN_VALUE
    private var rolesRev = -1
    private var rolesVariant = false
    private var roles: Map<Part, Set<NpRole>> = emptyMap()

    override fun npRoles(part: Part, now: Long): Set<NpRole> {
        if (rolesAt != now || rolesRev != m.revision || rolesVariant != m.variant) {
            roles = rolesOf(now)
            rolesAt = now
            rolesRev = m.revision
            rolesVariant = m.variant
        }
        return roles[part] ?: emptySet()
    }

    private fun timesOf(k: NpInks, now: Long): NpTimeInk = if (drawTimes) k.time(now, npNanosAt(now)) else k.shownTime(now)

    private fun rolesOf(now: Long): Map<Part, Set<NpRole>> {
        val out = HashMap<Part, MutableSet<NpRole>>()
        val a = art()
        val lyr = m.lyricsShown()
        for ((half, k) in halves) {
            val h = k.placed(half, now)
            val shown = h.parts - NpPart.Back
            val drawn = if (lyr) shown - NP_LYRIC_HIDES else shown
            val boxes = roleBoxes(h.g, npFrame(m, h.g, now, hideFocus()), k.shownInk(now), timesOf(k, now), a, m.variant, drawn)
            val rows = if (lyr && NpPart.Art in shown) lyricBoxes(h, k, now) else emptyList()
            (boxes + rows).forEach { out.getOrPut(Part.NpOut) { mutableSetOf() } += it.role }
            for ((part, r) in h.g.partRects(m.variant, lyr)) {
                if (r.w <= 0 || r.h <= 0) continue
                val set = out.getOrPut(part) { mutableSetOf() }
                for (b in boxes) if (b.meets(r)) set += b.role
                if (part == Part.NpTitle) rows.forEach { set += it.role }
                if (part == Part.NpStatus && NpPart.Status in shown && status() != null) set += NpRole.Plane
            }
        }
        return out
    }

    private class LyricFrame(val rows: List<Pair<NpRole, LyricRowDraw>>, val bar: ThumbRect?, val at: Long = LYRIC_WHOLE)

    private var lyricKey: Triple<Long, Int, Int>? = null
    private val lyricFrames = HashMap<NpHalf, LyricFrame>()

    private fun lyricFrame(h: NpHalf, k: NpInks, now: Long): LyricFrame {
        val key = Triple(now, m.revision, m.lyrics.revision)
        if (lyricKey != key) {
            lyricFrames.clear()
            lyricKey = key
        }
        return lyricFrames.getOrPut(h) { lyricRowsOf(h.g, k, now) }
    }

    private fun lyricRowsOf(g: NpLayout, k: NpInks, now: Long): LyricFrame {
        val l = m.lyrics
        val ink = k.lyrics()
        return when (val v = l.shownView(now, lyricAt(m, now))) {
            LyricView.Blank -> LyricFrame(emptyList(), null)
            LyricView.Plain -> {
                val track = l.plainTrack
                val p = lyricPlain(g, ink.t)
                val rows = lyricPlainRows(g, ink.t, ink.plain(p.spec, p.ahead(track.q)), track.drawn, ink.plainWhole && track.drawn >= track.max, ink.rtl)
                LyricFrame(rows.map { NpRole.Plane to it }, if (ink.plainWhole) lyricPlainBar(g, p, l) else null)
            }
            is LyricView.Column -> {
                val lit = v.lit(m, ink, now)
                val c = ink.column(lit)
                val big = lyricColumnRows(g, ink, c) { it.big }
                val small = lyricColumnRows(g, ink, c) { !it.big }
                LyricFrame(big.map { NpRole.Plane to it } + small.map { NpRole.Sub to it }, null, lit.at)
            }
        }
    }

    private fun lyricBoxes(h: NpHalf, k: NpInks, now: Long): List<RoleBox> {
        val f = lyricFrame(h, k, now)
        val bar = f.bar
        val rows = f.rows.filter { (_, d) -> d.x1 > d.x0 && d.y1 > d.y0 }.map { (r, d) -> RoleBox(r, d.x0, d.y0, d.x1, d.y1) }
        return if (bar == null) rows else rows + RoleBox(NpRole.Plane, bar.x0, bar.y0, bar.x1, bar.y1)
    }

    private fun DrawScope.lyricView(h: NpHalf, k: NpInks, now: Long, role: NpRole?) {
        val f = lyricFrame(h, k, now)
        lyricRows(f.rows.filter { role == null || it.first == role }.map { it.second }, 1f, f.at)
        val bar = f.bar
        if (bar != null && (role == null || role == NpRole.Plane)) thumb(bar, m.lyrics.plainFade.at(now))
    }

    override fun DrawScope.npPart(part: Part, now: Long, rec: DrawRecord?, role: NpRole?) = partAt(part, 1f, null, now, rec, role, part == Part.NpTitle)

    override fun DrawScope.npStillRing(now: Long, rec: DrawRecord?) {
        val h = halves.map { it.first }.holding(NpPart.Back)
        val r = h.g.ringRect
        translate(h.x.toFloat(), (h.y - h.dy).toFloat()) {
            clipRect(r.x0.toFloat(), r.y0.toFloat(), r.x1.toFloat(), r.y1.toFloat()) {
                npBackRing(h.g, NpBackLook(false, 0f), 1f, rec, originClip = false)
            }
        }
    }

    fun DrawScope.npPartZoom(part: Part, a: Float, zoom: (NpLayout) -> NpZoom, now: Long, rec: DrawRecord?) {
        if (a > 0f) partAt(part, a, zoom, now, rec)
    }

    fun DrawScope.npBands(owner: Any?, at: Long, from: Long, fresh: Boolean, now: Long, layer: GraphicsLayer) {
        val k = corner
        val s = IntSize(size.width.roundToInt() + k.x, size.height.roundToInt() + k.y)
        if (s.width <= 0 || s.height <= 0) return
        val held = bandsLayer != null && bandsOwner === owner && bandsAt == at && bandsFrom == from && bandsSize == s && bandsCorner == k
        if (held && !fresh) return
        val key = NpViewKey(m.shown, m.phone?.playing ?: m.state.playing, m.variant, halves.map { (h, ink) -> ink.placed(h, now) })
        if (held && bandsKey == key) return
        layer.compositingStrategy = CompositingStrategy.Offscreen
        layer.record(s) { translate(k.x.toFloat(), k.y.toFloat()) { page(now, null) { it - NpPart.Status } } }
        bandsLayer = layer
        bandsOwner = owner
        bandsAt = at
        bandsFrom = from
        bandsKey = key
        bandsSize = s
        bandsCorner = k
    }

    fun dropBands() {
        bandsLayer = null
        bandsOwner = null
        bandsKey = null
    }

    fun DrawScope.npBandZoom(band: NpWakeBand, a: Float, zoom: (NpLayout) -> NpZoom) {
        val lay = bandsLayer ?: return
        val key = bandsKey ?: return
        if (a <= 0f) return
        val k = bandsCorner
        val open = k.x > 0 || k.y > 0
        for (h in key.halves) {
            val shown = h.parts - NpPart.Status
            if (shown.isEmpty()) continue
            val r = h.g.wakeBands(m.variant)[band] ?: continue
            if (r.w <= 0 || r.h <= 0) continue
            val z = zoom(h.g)
            val at = Offset(-h.x.toFloat() - k.x, -(h.y - h.dy).toFloat() - k.y)
            val blit: DrawScope.(NpRect) -> Unit = { c ->
                zoomCut(z, c) {
                    zoomed(null, z.k, z.x, z.y) {
                        clipRect(c.x0.toFloat(), c.y0.toFloat(), c.x1.toFloat(), c.y1.toFloat()) {
                            faded(null, a, c) { translate(at.x, at.y) { drawLayer(lay) } }
                        }
                    }
                }
            }
            if (!h.flat && NpPart.Back in shown) {
                val c = NpRect(if (r.x0 > 0) r.x0 else minOf(r.x0, h.g.ringRect.x0), if (r.y0 > 0) r.y0 else minOf(r.y0, h.g.ringRect.y0), r.x1, r.y1)
                translate(h.x.toFloat(), (h.y - h.dy).toFloat()) {
                    clipRect(0f, h.dy.toFloat(), h.g.s.widthPx.toFloat(), (h.clip + h.dy).toFloat(), ClipOp.Difference) { blit(c) }
                }
            }
            if (h.flat && open) {
                blit(NpRect(if (r.x0 <= 0 && k.x > 0) -k.x else r.x0, if (r.y0 <= 0 && k.y > 0) -k.y else r.y0, r.x1, r.y1))
            } else {
                npHalf(h) { blit(r) }
            }
        }
    }

    private fun DrawScope.partAt(part: Part, a: Float, zoom: ((NpLayout) -> NpZoom)?, now: Long, rec: DrawRecord?, role: NpRole? = null, rows: Boolean? = null) {
        if (part == Part.NpOut) {
            page(now, rec, null, zoom, a, role) { it - NpPart.Back - NpPart.Status }
            return
        }
        page(now, rec, { h -> if (part == Part.NpRing) h.g.ringRect else h.g.partRects(m.variant, m.lyricsShown())[part] }, zoom, a, role, rows) {
            if (part == Part.NpRing) it intersect setOf(NpPart.Back) else it - NpPart.Back
        }
    }

    private fun DrawScope.faded(rec: DrawRecord?, a: Float, r: NpRect?, block: DrawScope.() -> Unit) {
        val d = this
        val body = { if (rec == null) d.block() else rec.fade(a) { d.block() } }
        if (a >= 1f) {
            body()
            return
        }
        fade.alpha = a
        val b = if (r == null) Rect(0f, 0f, size.width, size.height) else Rect(r.x0.toFloat(), r.y0.toFloat(), r.x1.toFloat(), r.y1.toFloat())
        drawContext.canvas.saveLayer(b, fade)
        body()
        drawContext.canvas.restore()
    }

    private fun DrawScope.page(
        now: Long,
        rec: DrawRecord?,
        clip: ((NpHalf) -> NpRect?)? = null,
        zoom: ((NpLayout) -> NpZoom)? = null,
        a: Float = 1f,
        role: NpRole? = null,
        rows: Boolean? = null,
        parts: (Set<NpPart>) -> Set<NpPart>,
    ) {
        val o = corner
        val open = o.x > 0 || o.y > 0
        for ((half, k) in halves) {
            val h = k.placed(half, now)
            val shown = parts(h.parts)
            if (shown.isEmpty()) continue
            val r = if (clip == null) null else clip(h) ?: continue
            if (r != null && (r.w <= 0 || r.h <= 0)) continue
            val whole = (!h.flat || open) && NpPart.Back in shown
            val inHalf = if (whole) shown - NpPart.Back else shown
            val dy = h.y - h.dy
            val edge = NpRect(-o.x - h.x, -o.y - dy, size.width.roundToInt() - h.x, size.height.roundToInt() - dy)
            val body: DrawScope.(Boolean) -> Unit = { ring ->
                val lyr = !ring && m.lyricsShown()
                val lines = lyr && NpPart.Art in inHalf
                val wide = if (ring && r != null) NpRect(if (r.x0 > 0) r.x0 else minOf(r.x0, h.g.ringRect.x0), if (r.y0 > 0) r.y0 else minOf(r.y0, h.g.ringRect.y0), r.x1, r.y1) else r
                val c = if (!ring || !open) wide else if (wide == null) edge else NpRect(max(wide.x0, edge.x0), max(wide.y0, edge.y0), wide.x1, wide.y1)
                val apart = lines && rows == true && c != null
                val draw: DrawScope.() -> Unit = {
                    val a = art()
                    val f = npFrame(m, h.g, now, hideFocus())
                    if (ring) npBackRing(h.g, f.back, 1f, rec, originClip = false) else npParts(h.g, f, k.shownInk(now), timesOf(k, now), a, status(), accent, accentOff, m.variant, rec, if (lyr) inHalf - NP_LYRIC_HIDES else inHalf, role)
                    if (lines && rows != false && !apart) lyricView(h, k, now, role)
                }
                val cut: DrawScope.() -> Unit = {
                    if (c == null) {
                        faded(rec, a, null, draw)
                    } else {
                        clipRect(c.x0.toFloat(), c.y0.toFloat(), c.x1.toFloat(), c.y1.toFloat()) { faded(rec, a, c, draw) }
                        if (apart) faded(rec, a, null) { lyricView(h, k, now, role) }
                    }
                }
                val z = zoom?.invoke(h.g)
                if (z == null) cut() else if (c == null) zoomed(rec, z.k, z.x, z.y, cut) else zoomCut(z, c) { zoomed(rec, z.k, z.x, z.y, cut) }
            }
            if (whole) {
                translate(h.x.toFloat(), (h.y - h.dy).toFloat()) {
                    body(true)
                }
            }
            if (inHalf.isNotEmpty()) npHalf(h) { body(false) }
        }
    }
}
