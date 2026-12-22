package net.seilent.funekit.kit.overlay

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import net.seilent.funekit.Landscape
import net.seilent.funekit.Roles
import net.seilent.funekit.core.pad2
import net.seilent.funekit.gen.Tok
import net.seilent.funekit.gen.TokBoard
import net.seilent.funekit.kit.Metrics
import net.seilent.funekit.kit.motion.Curve
import net.seilent.funekit.kit.motion.Curves
import net.seilent.funekit.kit.motion.OverHud
import net.seilent.funekit.kit.motion.Press
import net.seilent.funekit.kit.motion.lerp
import net.seilent.funekit.kit.np.npDy
import net.seilent.funekit.kit.proj.TiltPose
import net.seilent.funekit.kit.proj.platePose
import net.seilent.funekit.kit.proj.tiltPoint
import net.seilent.funekit.kit.saver.alpha256
import net.seilent.funekit.kit.saver.lround
import net.seilent.funekit.kit.touch.Axis
import net.seilent.funekit.kit.touch.axisOf
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.roundToLong
import kotlin.math.sqrt

private const val HALF = 2
private const val KEY_SHIFT = 6
private const val PAD = 10
private const val PCT = 100
private const val MS_S = 1000
private const val MIN_S = 60
private const val HOUR_S = 3600
private const val HOUR_MS = 3600000L
private const val FX_ONE = 65536

class VolumeLine(val a: Float, val dx: Float)

internal class VolumeBand(val numberY: Float, val numberSize: Float, val plusY: Float)

internal fun volumeBand(board: TokBoard.Board, landscape: Landscape?): VolumeBand {
    if (landscape == null) return VolumeBand(board.vol_numberY, Roles.volNumber.size, board.vol_plusY)
    val top = board.vol_exitY + Tok.capHeight * Roles.volExit.size / HALF + Tok.statusGap
    val bottom = landscape.npFromBaselineLand + npDy(landscape) - Metrics.ascentU(Roles.sectionLabel.size) - Tok.statusGap
    val y = (top + bottom) / HALF
    return VolumeBand(y, min(Roles.volNumber.size, (bottom - top) / Tok.capHeight), y + board.vol_plusY - board.vol_numberY)
}

class VolumeLook(
    val group: Float,
    val k: Float,
    val size: Float,
    val number: Float,
    val exit: Float,
    val text: Float,
    val textDx: Float,
    val scrim: Float,
    val exitGlow: Float,
    val press: Float,
    val line: List<VolumeLine>,
    val old: List<VolumeLine>,
    val cross: Boolean,
    val seek: Float = 0f,
)

class VolumeHud(
    board0: TokBoard.Board = TokBoard.v1,
    var w: Float = Tok.canvasW,
    var h: Float = board0.canvasH,
    var canvasW: Float = Tok.canvasW,
    landscape0: Landscape? = null,
) : OverHud {
    enum class Hit { None, Exit, Plus, Minus, Prev, Ring, Next }
    enum class Act { None, Pass, Plus, Minus, Prev, Ring, Next, Volume, Seek, Draw, SeekEnd }
    class Pos(val on: Boolean = false, val ms: Long = 0, val dur: Long = 0, val track: Long = 0)

    private enum class Drag { Tap, Volume, Seek, Off }
    private enum class Up { Held, Acted, Idle, Cancelled }

    private var plusY = volumeBand(board0, landscape0).plusY
    var board: TokBoard.Board = board0
        set(v) {
            field = v
            plusY = volumeBand(v, landscape).plusY
        }
    var landscape: Landscape? = landscape0
        set(v) {
            field = v
            plusY = volumeBand(board, v).plusY
        }

    var revision by mutableIntStateOf(0)
        private set

    var shown = false
        private set
    var percent = 0
        private set
    var playing = false
        private set
    var artist = ""
        private set
    var title = ""
        private set
    var oldArtist = ""
        private set
    var oldTitle = ""
        private set
    var held = false
        private set
    var owns = false
        private set
    var drops = false
        private set
    var seeking = false
        private set
    var exitLit = false
        private set
    var readout = ""
        private set
    var seekTo = 0L
        private set
    var seekLeft = ""
        private set
    var seekRight = ""
        private set
    val exitPress = Press()

    private var inAt = 0L
    private var fadeAt = -1L
    private var chgAt = -1L
    private var closeAt = -1L
    private var backAt = -1L
    private var heldAt = -1L
    private var numShift = 0L
    private var crossAt = -1L
    private var backFrom = 1f
    private var scrimFrom = 1f
    private var closeFrom = 1f
    private var closeScrim = 1f
    private var numFrom = 1f
    private var closeK = 1f
    private var closeSize = 1f
    private var atRest = false
    private var crossSwap = false
    private var outFrom = listOf(VolumeLine(1f, 0f), VolumeLine(1f, 0f))
    private var row = false
    private var drag = Drag.Tap
    private var hit = Hit.None
    private var from = 0
    private var to = 0
    private var keep = -1
    private var step = Tok.volume_stepDefault.toInt()
    private var x0 = 0f
    private var y0 = 0f
    private var ax = 0f
    private var ay = 0f
    private var ly = 0f
    private var at = Pos()
    var bottomBand = true
    private var tilt = false
    private var tiltTap = false
    private var tiltFrom = 0f
    private var tiltLift = 0f
    private var rx = 0.0
    private var ry = 0.0
    private var frx = 0.0
    private var fry = 0.0
    private var tiltDown = -1L
    private var inFrom = -1L
    private var upAt = -1L
    private var upFrom = -1L
    private var press = Hit.None
    private var pressUp = -1L
    private var pressEnd = Up.Held
    private val near = intArrayOf(-1, -1, -1, -1)
    private var glyph = Hit.None
    private var glyphAt = -1L
    private var holdDir = 0
    private var holdTouch = false
    private var keyHeld = false
    private var seekDir = 0
    private var seekIn = -1L
    private var seekEnd = -1L
    private var seekOut = -1L
    private var numCut = -1L
    private var numSeek = false
    private var seekDur = 0L
    private var seekPos = -1L
    private var tx = 0f
    private var ty = 0f
    private var drawnTx = 0f
    private var drawnTy = 0f
    private var drawnK = 0f
    private var drawnKey: List<Int> = emptyList()
    private var drawnParts: VolumeParts? = null
    private var drawnBoxes: List<PlateBox>? = null
    private var drawnCorners: List<Int>? = null

    val holding: Boolean get() = holdDir != 0

    val touchHit: Hit get() = if (owns) hit else Hit.None

    internal val seekShown: Boolean get() = seekIn >= 0

    private fun bump() {
        revision++
    }

    private fun progress(e: Long, d: Long): Float = if (d <= 0) 1f else (e.toFloat() / d).coerceIn(0f, 1f)

    private fun backK(c: Curve, from: Float, e: Long, d: Long): Float {
        if (e >= d) return 1f
        var lo = 0
        var hi = FX_ONE
        while (hi - lo > 1) {
            val m = (lo + hi) / HALF
            if (c.at(m.toFloat() / FX_ONE) < from) lo = m else hi = m
        }
        return c.at(min(1f, hi.toFloat() / FX_ONE + progress(e, d)))
    }

    private fun numberBack(seek: Boolean): Long = (if (seek) Tok.motion_seekNumberBack else Tok.motion_volumeNumberBack).toLong()
    private fun endAt(): Long = inAt + Tok.motion_volumeOpenEnd.toLong()
    private fun numberAt(): Long = max(endAt(), chgAt) + numShift + Tok.motion_volumeNumberHold.toLong()
    private fun tiltHold(): Long = if (tiltTap) Tok.motion_volumeTiltTapHold.toLong() else 0L

    private fun restFrom(now: Long) {
        fadeAt = if (held || keyHeld) -1 else max(endAt(), now) + Tok.motion_volumeRestHold.toLong()
    }

    private fun holdEnd(now: Long) {
        if (heldAt >= 0) numShift += now - heldAt
        heldAt = -1
    }

    private fun tiltIn(now: Long, snap: Boolean) {
        tiltFrom = if (snap) 1f else tiltK(now)
        frx = rx
        fry = ry
        tilt = true
        upAt = -1
        tiltDown = now
        inFrom = -1
    }

    private fun tiltUp(now: Long, tap: Boolean) {
        if (!tilt || upAt >= 0) return
        val k = tiltK(now)
        if (tiltFrom > 0f && tiltFrom < 1f) {
            val p = poseAt(k)
            rx = p.rx / k
            ry = p.ry / k
        }
        tiltFrom = 0f
        tiltLift = k
        upAt = now
        upFrom = -1
        tiltTap = tap
    }

    fun show(now: Long, percent: Int, playing: Boolean, artist: String, title: String) {
        if (!visible(now)) {
            inAt = now
            chgAt = -1
            closeAt = -1
            backAt = -1
            crossAt = -1
            pressUp = -1
            heldAt = -1
            crossSwap = false
            press = Hit.None
            exitPress.reset()
            numShift = 0
            numFrom = 1f
            atRest = false
            tilt = false
            upAt = -1
            seekIn = -1
            seekEnd = -1
            seekOut = -1
            numCut = -1
            seekDir = 0
            this.artist = artist
            this.title = title
        } else {
            if (closing(now) || (fadeAt >= 0 && now >= fadeAt)) revive(now)
            if (percent != this.percent && seekDir == 0) {
                numFrom = numberK(now)
                chgAt = now
                numShift = 0
                if (held && seekIn < 0) heldAt = now
                numSeek = seekIn >= 0 || numCut >= 0
                numCut = -1
                if (seekIn >= 0 && seekOut < 0 && seekEnd >= 0) {
                    seekEnd = min(seekEnd, now - Tok.seekReadoutHold.toLong())
                } else if (seekIn >= 0 && seekOut < 0) {
                    seekOut = now
                }
            }
            setTrack(playing, artist, title, now)
        }
        exitLit = exitLit && owns
        shown = true
        this.percent = percent
        this.playing = playing
        restFrom(now)
        bump()
    }

    override fun dismiss() {
        fadeAt = -1
        closeAt = -1
        pressUp = -1
        press = Hit.None
        exitPress.reset()
        shown = false
        tilt = false
        upAt = -1
        seekIn = -1
        seekEnd = -1
        seekOut = -1
        numCut = -1
        seekDir = 0
        keyHeld = false
        dropTouch()
        bump()
    }

    fun setTrack(playing: Boolean, artist: String, title: String, now: Long = -1): Boolean {
        val flip = playing != this.playing
        this.playing = playing
        if (artist == this.artist && title == this.title) {
            if (flip) bump()
            return flip
        }
        if (now < 0 || !shown) {
            crossAt = -1
            crossSwap = false
        } else if (crossAt < 0 || now - crossAt >= Tok.motion_volumeTextInAt.toLong()) {
            var inLines = listOf(VolumeLine(1f, 0f), VolumeLine(1f, 0f))
            if (crossAt >= 0) inLines = crossLines(now - crossAt).first
            outFrom = inLines
            crossAt = now
            crossSwap = true
            oldArtist = this.artist
            oldTitle = this.title
        }
        this.artist = artist
        this.title = title
        bump()
        return true
    }

    override fun hide(now: Long) {
        if (closeAt < 0 && shown) {
            val l = look(now)
            closeFrom = rest(now)
            closeScrim = scrimK(now)
            closeK = l.k
            closeSize = l.size
            closeAt = now
        }
        if (press != Hit.None && pressUp < 0) {
            pressUp = now
            pressEnd = Up.Cancelled
        }
        tiltUp(now, drag == Drag.Tap)
        holdEnd(now)
        dropTouch()
        bump()
    }

    fun revive(now: Long) {
        backFrom = rest(now)
        scrimFrom = scrimK(now)
        backAt = now
        closeAt = -1
        atRest = true
        bump()
    }

    override fun visible(now: Long): Boolean =
        shown && !(closeAt >= 0 && now >= closeAt + closeMs()) &&
            !(fadeAt >= 0 && now >= fadeAt + Tok.motion_volumeRestSlow.toLong() + Tok.motion_volumeScrimOut.toLong())

    override fun opening(now: Long): Boolean = shown && now < endAt()

    override fun closing(now: Long): Boolean = closeAt >= 0 || (fadeAt >= 0 && now >= fadeAt + Tok.motion_volumeRestSlow.toLong())

    fun tapClosing(now: Long): Boolean = closeAt >= 0 && now < closeAt + closeMs()

    override val hiding: Boolean get() = closeAt >= 0

    fun rest(now: Long): Float {
        if (!shown) return 0f
        if (closeAt >= 0) return closeFrom * (1f - progress(now - closeAt, Tok.motion_volumeTouchClose.toLong()))
        val backMs = Tok.motion_volumeNumberBack.toLong()
        val back = if (backAt >= 0) backK(Curves.smoothStep, backFrom, now - backAt, backMs) else 1f
        if (fadeAt < 0 || now < fadeAt) return back
        val slow = Tok.motion_volumeRestSlow.toLong()
        if (now < fadeAt + slow) return lerp(back, Tok.motion_volumeRestLevel, progress(now - fadeAt, slow))
        return lerp(Tok.motion_volumeRestLevel, 0f, progress(now - fadeAt - slow, Tok.motion_volumeRestFast.toLong()))
    }

    fun scrimK(now: Long): Float {
        if (!shown) return 0f
        if (closeAt >= 0) {
            val e = now - closeAt + Tok.motion_volumeTouchScrimLead.toLong()
            return closeScrim * (1f - Curves.easeOut.at(progress(e, Tok.motion_volumeTouchScrim.toLong())))
        }
        val inK = if (backAt >= 0) {
            backK(Curves.smoothStep, scrimFrom, now - backAt, Tok.motion_volumeNumberBack.toLong())
        } else {
            progress(now - inAt + Tok.motion_volumeScrimLead.toLong(), Tok.motion_volumeOpen.toLong())
        }
        if (fadeAt < 0) return inK
        val out = fadeAt + Tok.motion_volumeRestSlow.toLong()
        return if (now < out) inK else inK * (1f - progress(now - out, Tok.motion_volumeScrimOut.toLong()))
    }

    fun numberK(now: Long): Float {
        if (!shown) return 0f
        val t = if (held && heldAt >= 0) min(now, heldAt) else now
        val hAt = numberAt()
        val fade = Tok.motion_volumeNumberFade.toLong()
        var own = if (t < hAt) 1f else 1f - Curves.easeIn.at(progress(t - hAt, fade))
        if (numCut >= 0) own = min(own, 1f - Curves.easeIn.at(progress(now - numCut, fade)))
        if (chgAt >= 0 && numFrom < 1f) own = min(own, backK(if (numSeek) Curves.expOut6 else Curves.smoothStep, numFrom, now - chgAt, numberBack(numSeek)))
        return own
    }

    fun seekK(now: Long): Float {
        if (seekIn < 0) return 0f
        val inMs = Tok.motion_seekReadoutIn.toLong()
        var k = progress(now - seekIn, inMs)
        val hold = Tok.seekReadoutHold.toLong()
        if (seekOut >= 0) {
            k = min(k, 1f - progress(now - seekOut, inMs))
        } else if (seekEnd >= 0 && now >= seekEnd + hold) {
            k = min(k, 1f - Curves.easeIn.at(progress(now - seekEnd - hold, Tok.motion_volumeNumberFade.toLong())))
        }
        return k
    }

    fun look(now: Long): VolumeLook {
        val nowF = now.toFloat()
        if (!shown) {
            val z = listOf(VolumeLine(0f, 0f), VolumeLine(0f, 0f))
            return VolumeLook(0f, 1f, 1f, 0f, 0f, 0f, 0f, 0f, exitPress.lit(nowF), pressK(now), z, z, false)
        }
        val r = rest(now)
        val e = now - inAt
        val lead = Tok.motion_volumeGroupLead.toLong()
        var k = if (atRest) 1f else Curves.powOut17.at(progress(e + lead, Tok.motion_volumeGroup.toLong()))
        var size = Tok.motion_volumeGroupScale + (1f - Tok.motion_volumeGroupScale) * k
        val slow = Tok.motion_volumeRestSlow.toLong()
        if (closeAt >= 0) {
            k = closeK
            size = closeSize
        } else if (fadeAt >= 0 && now >= fadeAt && now < fadeAt + slow) {
            k = lerp(1f, Tok.motion_volumeCloseSlowK, progress(now - fadeAt, slow))
            size = 1f
        } else if (fadeAt >= 0 && now >= fadeAt + slow) {
            val p = progress(now - fadeAt - slow, Tok.motion_volumeRestFast.toLong())
            k = lerp(Tok.motion_volumeCloseSlowK, Tok.motion_volumeCloseK, p)
            size = lerp(1f, Tok.motion_volumeCloseSize, p)
        }
        val group = Curves.cubicOut.at(progress(e + lead, Tok.motion_volumeGroupFade.toLong())) * r
        val num = Curves.powOut17.at(progress(e - Tok.motion_volumeNumberAt.toLong(), Tok.motion_volumeNumberIn.toLong()))
        val number = num * numberK(now) * r
        val exitIn = Curves.powOut17.at(progress(e - Tok.motion_volumeExitAt.toLong(), Tok.motion_volumeExitIn.toLong()))
        val text = Curves.easeOut.at(progress(e - Tok.motion_volumeTextFadeAt.toLong(), Tok.motion_volumeTextFadeIn.toLong())) * r
        val slid = Curves.easeOut.at(progress(e - Tok.motion_volumeTextAt.toLong(), Tok.motion_volumeTextSlide.toLong()))
        val textDx = Tok.motion_volumeTextShift * (1f - slid)
        var line = listOf(VolumeLine(text, textDx), VolumeLine(text, textDx))
        var old = listOf(VolumeLine(0f, 0f), VolumeLine(0f, 0f))
        val cross = crossAt >= 0
        if (cross) {
            val (inL, outL) = crossLines(now - crossAt)
            line = inL.map { VolumeLine(it.a * text, textDx + it.dx) }
            old = outL.map { VolumeLine(it.a * text, textDx + it.dx) }
        }
        return VolumeLook(group, k, size, number, exitIn * r, text, textDx, scrimK(now), exitPress.lit(nowF), pressK(now), line, old, cross, seekK(now) * r)
    }

    private fun crossLines(c: Long): Pair<List<VolumeLine>, List<VolumeLine>> {
        val atIn = Tok.motion_volumeTextInAt.toLong()
        val gone = progress(c, Tok.motion_volumeTextOut.toLong())
        val shift = Tok.motion_volumeTextOutShift * gone
        val old = listOf(
            VolumeLine(outFrom[0].a * (1f - progress(c, Tok.motion_volumeTextOutFade.toLong())), outFrom[0].dx - shift),
            VolumeLine(outFrom[1].a * (1f - Curves.easeOut.at(gone)), outFrom[1].dx - shift * Tok.motion_volumeTextTitleOut),
        )
        val come = if (c < atIn) 0f else progress(c - atIn, Tok.motion_volumeTextIn.toLong())
        val inA = if (c < atIn) 0f else progress(c - atIn, Tok.motion_volumeTextInFade.toLong())
        val left = Tok.motion_volumeTextInShift * (1f - come)
        return listOf(VolumeLine(inA, left), VolumeLine(inA, left * Tok.motion_volumeTextTitleIn)) to old
    }

    private fun dropTouch() {
        if (tilt && upAt < 0) tilt = false
        held = false
        seeking = false
        holdTouch = false
        glyph = Hit.None
        holdDir = 0
        glyphAt = -1
        drag = Drag.Tap
        if (owns) {
            owns = false
            drops = true
        }
    }

    fun touch() {
        owns = false
        drops = false
        bump()
    }

    fun cancel(now: Long) {
        if (!owns) return
        if (press != Hit.None && pressUp < 0) {
            pressUp = now
            pressEnd = Up.Cancelled
        }
        tiltUp(now, drag == Drag.Tap)
        holdEnd(now)
        dropTouch()
        exitLit = false
        exitPress.cancel(now.toFloat())
        restFrom(now)
        bump()
    }

    fun anchor(percent: Int) {
        if (drag != Drag.Volume) return
        from = percent
        to = percent
        keep = percent
        ay = ly
    }

    fun setStep(pct: Int) {
        step = pct
    }

    fun setNear(below: Int, above: Int, below2: Int, above2: Int) {
        listOf(below, above, below2, above2).forEachIndexed { i, v -> near[i] = v }
        bump()
    }

    fun near(i: Int): Int = near[i]

    val number: Int get() = to

    fun took(percent: Int) {
        keep = percent
    }

    fun keep(): Int = if (owns && drag == Drag.Volume) keep else -1

    fun pendingSeek(): Long? = if (seeking) seekTo else null

    fun seekMoved(): Boolean = seekTo != at.ms

    fun seekTrack(): Long = at.track

    fun rects(k: Float = 1f, size: Float = 1f): List<Triple<Hit, Rect, Offset>> {
        val r = Tok.vol_hit / HALF * size
        val cx = canvasW / HALF
        val ringY = board.vol_ringY
        fun box(part: Hit, gx: Float, gy: Float, half: Float) = Triple(part, Rect(gx - half, gy - half, gx + half, gy + half), Offset(gx, gy))
        return listOf(
            box(Hit.Exit, Tok.vol_exitX, board.vol_exitY, Tok.adjustExit / HALF),
            box(Hit.Plus, cx, ringY + (plusY - ringY) * k, r),
            box(Hit.Minus, cx, ringY + (board.vol_minusY - ringY) * k, r),
            box(Hit.Prev, cx - Tok.vol_skipX * k, ringY, r),
            box(Hit.Ring, cx, ringY, Tok.vol_ring / HALF * size),
            box(Hit.Next, cx + Tok.vol_skipX * k, ringY, r),
        )
    }

    fun rectsAt(now: Long): List<Triple<Hit, Rect, Offset>> {
        if (atRest || (fadeAt >= 0 && now >= fadeAt)) return rects()
        val l = look(now)
        return rects(l.k, l.size)
    }

    fun hit(x: Float, y: Float): Hit = hitIn(rects(), x, y)

    fun hitAt(now: Long, x: Float, y: Float): Hit = hitIn(rectsAt(now), x, y)

    private fun hitIn(parts: List<Triple<Hit, Rect, Offset>>, x: Float, y: Float): Hit {
        val o = Offset(x, y)
        var best = Hit.None
        var nearest = 0f
        for ((part, b, c) in parts) {
            if (!b.contains(o)) continue
            if (part == Hit.Exit) return part
            val d = (o - c).getDistanceSquared()
            if (best == Hit.None || d < nearest) {
                best = part
                nearest = d
            }
        }
        return best
    }

    private fun tap(x1: Float, y1: Float): Boolean {
        val dx = x1 - x0
        val dy = y1 - y0
        return dx * dx + dy * dy <= Tok.touchSlop * Tok.touchSlop
    }

    fun down(now: Long, x: Float, y: Float): Act {
        if (!visible(now) || closing(now) || (bottomBand && y >= h - Tok.gesture_bottom)) return Act.Pass
        val first = hitAt(now, x, y)
        if (fadeAt >= 0 && now >= fadeAt) revive(now)
        owns = true
        held = true
        drops = false
        seeking = false
        fadeAt = -1
        drag = Drag.Tap
        hit = first
        atRest = true
        press = if (hit == Hit.Exit) Hit.None else hit
        pressUp = -1
        pressEnd = Up.Held
        glyph = if (hit == Hit.Prev || hit == Hit.Next) hit else Hit.None
        glyphAt = if (glyph != Hit.None) now else -1
        heldAt = if (glyph != Hit.None) -1 else now
        holdDir = 0
        holdTouch = false
        exitLit = hit == Hit.Exit
        if (exitLit) exitPress.down(now.toFloat())
        row = y >= board.vol_ringY - Tok.vol_hit / HALF && y < board.vol_ringY + Tok.vol_hit / HALF
        x0 = x
        y0 = y
        ly = y
        if (press != Hit.None) {
            tiltIn(now, true)
            tiltAt(x, y)
        }
        bump()
        return Act.Draw
    }

    fun move(now: Long, x: Float, y: Float, percent: Int, pos: Pos): Act {
        if (!owns) return Act.None
        if (holdTouch) {
            if (tilt) tiltAt(x, y)
            val plateMoved = tilt && far(x, y) && cornersMoved()
            val g = glyphHit(x, y)
            val was = holdDir
            val from = glyph
            val lit = if (pressUp < 0) press else Hit.None
            if (holdDir != 0 && g != (if (holdDir > 0) Hit.Next else Hit.Prev)) {
                holdDir = 0
                pressUp = now
                pressEnd = Up.Cancelled
            }
            if (holdDir == 0 && g != glyph) {
                glyph = g
                glyphAt = if (g != Hit.None) now else -1
                if (g != Hit.None) {
                    press = g
                    pressUp = -1
                    pressEnd = Up.Held
                }
            }
            val r = when {
                was != 0 && holdDir == 0 -> Act.SeekEnd
                plateMoved || glyph != from || (if (pressUp < 0) press else Hit.None) != lit -> Act.Draw
                else -> Act.None
            }
            if (r != Act.None || moving(now)) bump()
            return r
        }
        if (glyph != Hit.None && !tap(x, y)) {
            glyph = Hit.None
            glyphAt = -1
            heldAt = now
        }
        val slid = seeking
        val a = slide(x, y, percent, pos)
        if (seeking && !slid && seekDir == 0 && seekIn >= 0 && seekOut < 0) seekOut = now
        if (drag != Drag.Tap && (!tilt || upAt >= 0)) tiltIn(now, false)
        if (tilt && upAt < 0) tiltAt(x, y)
        val plateMoved = tilt && upAt < 0 && far(x, y) && cornersMoved()
        val lit = exitLit
        val pressed = press != Hit.None && pressUp < 0
        exitLit = lit && drag == Drag.Tap
        if (lit && !exitLit) exitPress.cancel(now.toFloat())
        if (pressed && drag != Drag.Tap) {
            pressUp = now
            pressEnd = Up.Cancelled
        }
        val r = if (a == Act.None && (plateMoved || lit != exitLit || (pressed && pressUp >= 0))) Act.Draw else a
        if (r == Act.Draw || (r == Act.Volume && plateMoved) || moving(now)) bump()
        return r
    }

    private fun far(x: Float, y: Float): Boolean = max(abs(x - drawnTx), abs(y - drawnTy)) >= 1f

    fun up(now: Long, x: Float, y: Float): Act {
        if (!owns) return Act.None
        if (holdTouch) {
            val was = holdDir != 0
            tiltUp(now, tap(x, y))
            holdEnd(now)
            if (press != Hit.None && pressUp < 0) {
                pressUp = now
                pressEnd = Up.Cancelled
            }
            owns = false
            held = false
            holdTouch = false
            holdDir = 0
            glyph = Hit.None
            glyphAt = -1
            restFrom(now)
            bump()
            return if (was) Act.SeekEnd else Act.Draw
        }
        glyph = Hit.None
        glyphAt = -1
        val isTap = drag == Drag.Tap && tap(x, y)
        tiltUp(now, isTap)
        holdEnd(now)
        if (press != Hit.None && pressUp < 0) {
            pressUp = now
            pressEnd = if (isTap) Up.Acted else Up.Idle
        }
        owns = false
        held = false
        restFrom(now)
        val d = drag
        drag = Drag.Tap
        bump()
        if (d == Drag.Seek) {
            seeking = false
            return Act.Seek
        }
        if (!isTap) {
            if (exitLit) exitPress.tap(now.toFloat(), false)
            exitLit = false
            return Act.None
        }
        return when (hit) {
            Hit.Plus -> Act.Plus
            Hit.Minus -> Act.Minus
            Hit.Prev -> Act.Prev
            Hit.Ring -> Act.Ring
            Hit.Next -> Act.Next
            else -> {
                exitPress.reset()
                hide(now)
                Act.None
            }
        }
    }

    private fun glyphHit(x: Float, y: Float): Hit {
        val h = hit(x, y)
        return if (h == Hit.Prev || h == Hit.Next) h else Hit.None
    }

    fun holdDue(now: Long): Int {
        if (!owns || holdDir != 0 || glyph == Hit.None || glyphAt < 0 || drag != Drag.Tap || now < glyphAt + Tok.seekHoldMs.toLong()) return 0
        holdDir = if (glyph == Hit.Next) 1 else -1
        holdTouch = true
        glyphAt = -1
        bump()
        return holdDir
    }

    fun holdRefuse() {
        holdDir = 0
        holdTouch = false
    }

    private fun seekTextSet(pos: Long) {
        val t = pos.coerceIn(0, max(0L, seekDur))
        seekLeft = seekText(t, seekDur)
        seekRight = "-" + seekText(seekDur - t, seekDur)
    }

    fun seekShow(dir: Int, pos: Long, dur: Long, now: Long, opened: Boolean) {
        if (dir == seekDir && pos == seekPos && dur == seekDur) return
        if (seekDir == 0) {
            val fade = Tok.motion_volumeNumberFade.toLong()
            val k = numberK(now)
            seekIn = now - (seekK(now) * Tok.motion_seekReadoutIn.toLong()).toLong()
            if (opened) {
                numCut = now - fade
            } else if (k >= 1f) {
                numCut = now - (Tok.seekNumberJoin * fade).toLong()
            } else if (chgAt >= 0 && numFrom < 1f && now < chgAt + numberBack(numSeek)) {
                numCut = now - (fade * max(sqrt(1.0 - k), Tok.seekNumberJoin.toDouble())).roundToLong()
            }
            if (heldAt >= 0) {
                numShift += now - heldAt
                heldAt = -1
            }
            seeking = false
        }
        seekDir = dir
        seekEnd = -1
        seekOut = -1
        seekDur = dur
        seekPos = pos
        seekTextSet(pos)
        bump()
    }

    fun seekFinal(now: Long) {
        if (seekDir == 0) return
        seekDir = 0
        seekEnd = now
        bump()
    }

    fun seekDrop(now: Long) {
        if (seekDir == 0) return
        seekDir = 0
        if (seekIn >= 0 && seekOut < 0) seekOut = now
        bump()
    }

    fun seekCount(pos: Long): Boolean {
        val l = seekLeft
        val r = seekRight
        seekTextSet(pos)
        if (l == seekLeft && r == seekRight) return false
        bump()
        return true
    }

    fun lingering(now: Long): Boolean = seekEnd >= 0 && seekK(now) > 0f

    fun keyHold(on: Boolean, now: Long) {
        if (on == keyHeld) return
        keyHeld = on
        if (on) {
            if (fadeAt >= 0 && now >= fadeAt) revive(now)
            fadeAt = -1
        } else {
            restFrom(now)
        }
        bump()
    }

    fun seekFrame(now: Long) {
        val after = Tok.seekReadoutHold.toLong() + Tok.motion_volumeNumberFade.toLong()
        if (seekDir == 0 && ((seekOut >= 0 && now >= seekOut + Tok.motion_seekReadoutIn.toLong()) || (seekEnd >= 0 && now >= seekEnd + after))) {
            seekIn = -1
            seekEnd = -1
            seekOut = -1
        }
    }

    private fun slide(x: Float, y: Float, percent: Int, pos: Pos): Act {
        val was = ly
        ly = y
        if (drag == Drag.Tap) {
            if (tap(x, y)) return Act.None
            ax = x
            ay = y
            from = percent
            to = percent
            keep = percent
            if (axisOf(x - x0, y - y0) == Axis.Vertical) {
                drag = Drag.Volume
                return Act.None
            }
            drag = if (row && pos.on) Drag.Seek else Drag.Off
            if (drag == Drag.Off) return Act.None
            at = Pos(pos.on, pos.ms.coerceIn(0, pos.dur), pos.dur, pos.track)
            seekTo = at.ms
            seeking = true
            readout = seekText(seekTo, at.dur)
            return Act.Draw
        }
        if (drag == Drag.Volume) {
            if (percent != keep) {
                from = percent
                to = percent
                keep = percent
                ay = was
                return Act.None
            }
            val stride = board.vol_slideStride.toDouble()
            val d = (ay - y).toDouble() * step
            val n = (from + ((d + (if (d < 0) -stride else stride) / HALF) / stride).toInt()).coerceIn(0, PCT)
            if (n == to) return Act.None
            to = n
            return Act.Volume
        }
        if (drag != Drag.Seek) return Act.None
        val span = HALF * Tok.overlayGlyphOffset.toDouble()
        seekTo = (at.ms + ((x - ax).toDouble() * at.dur / span).toLong()).coerceIn(0, at.dur)
        val s = seekText(seekTo, at.dur)
        if (s == readout) return Act.None
        readout = s
        return Act.Draw
    }

    private fun tiltAt(x: Float, y: Float) {
        val p = platePose((x - w / HALF).toDouble(), (y - h / HALF).toDouble(), Tok.vol_tiltReach.toDouble(), Tok.vol_tilt.toDouble())
        rx = p.rx
        ry = p.ry
        tx = x
        ty = y
    }

    fun tiltK(now: Long): Float {
        if (!tilt) return 0f
        if (upAt < 0) {
            val e = now - (if (inFrom >= 0) inFrom else tiltDown) + Tok.motion_volumeTiltInLead.toLong()
            return lerp(tiltFrom, 1f, Curves.easeOut.at(progress(e, Tok.motion_volumeTiltIn.toLong())))
        }
        val start = if (upFrom >= 0) upFrom else upAt
        val k = tiltLift * (1f - progress(now - start - tiltHold(), Tok.motion_volumeTiltReturn.toLong()))
        return if (tiltTap) k * Tok.motion_volumeTiltTapLevel else k
    }

    fun tiltFrame(now: Long) {
        if (tilt && upAt >= 0 && upFrom < 0) upFrom = max(upAt, now - tiltHold())
        if (tilt && upAt < 0 && inFrom < 0) inFrom = now
    }

    internal fun poseAt(k: Float): TiltPose {
        val q = k.toDouble()
        if (tiltFrom <= 0f || tiltFrom >= 1f) return TiltPose(rx * q, ry * q)
        val k0 = tiltFrom.toDouble()
        val e = (q - k0) / (1 - k0)
        return TiltPose(frx * k0 * (1 - e) + rx * e, fry * k0 * (1 - e) + ry * e)
    }

    fun pose(now: Long): TiltPose = poseAt(tiltK(now))

    fun plate(): TiltPose = TiltPose(rx, ry)

    internal fun drawn(now: Long, v: VolumeParts, boxes: () -> List<PlateBox>) {
        drawnKey = lookKey(look(now), v.ppu)
        drawnParts = v
        val k = tiltK(now)
        drawnK = k
        if (k == 0f) return
        val b = boxes()
        drawnBoxes = b
        drawnCorners = cornersOf(b, v.plate(this, k))
        drawnTx = tx
        drawnTy = ty
    }

    private fun lookKey(l: VolumeLook, ppu: Float): List<Int> {
        fun f(v: Float): Long = lround(v.toDouble() * FX_ONE)
        fun a(v: Float): Int = alpha256(f(v))
        fun s(v: Float): Int = (f(v) shr KEY_SHIFT).toInt()
        fun d(v: Float): Int = (v * ppu).roundToInt()
        val (line0, line1) = l.line
        val (old0, old1) = l.old
        return listOf(
            a(l.group), a(l.number), a(l.exit), a(l.text), a(l.scrim), s(l.k), s(l.size), d(l.textDx),
            a(line0.a), d(line0.dx), a(line1.a), d(line1.dx),
            if (l.cross) a(old0.a) else 0, if (l.cross) d(old0.dx) else 0,
            if (l.cross) a(old1.a) else 0, if (l.cross) d(old1.dx) else 0,
            a(l.exitGlow), a(l.press), a(l.seek),
        )
    }

    private fun cornersOf(boxes: List<PlateBox>, m: DoubleArray): List<Int> {
        val out = ArrayList<Int>()
        for (b in boxes) {
            val (x0, y0, x1, y1) = b.r
            for (y in intArrayOf(y0, y1)) for (x in intArrayOf(x0, x1)) {
                val (sx, sy) = if (b.flat) x.toDouble() to y.toDouble() else tiltPoint(m, x.toDouble(), y.toDouble())
                out += lround(sx).toInt()
                out += lround(sy).toInt()
            }
        }
        return out
    }

    private fun cornersMoved(): Boolean {
        val c = drawnCorners ?: return true
        val v = drawnParts ?: return true
        val b = drawnBoxes ?: return true
        return cornersOf(b, v.plate(this, 1f)) != c
    }

    fun pressed(): Hit = press

    fun pressK(now: Long): Float {
        if (press == Hit.None) return 0f
        if (pressUp < 0) return 1f
        return when (pressEnd) {
            Up.Acted, Up.Idle -> if (now < pressEnd()) 1f else 0f
            Up.Cancelled -> 1f - progress(now - pressUp, Tok.motion_volumePressOff.toLong())
            Up.Held -> 1f
        }
    }

    private fun pressEnd(): Long {
        if (press == Hit.None || pressUp < 0) return -1
        val d = when (pressEnd) {
            Up.Idle -> Tok.motion_touchReturnDelay
            Up.Acted -> Tok.motion_volumeTiltTapHold
            else -> Tok.motion_volumePressOff
        }
        return pressUp + d.toLong()
    }

    fun moving(now: Long): Boolean {
        if (!shown) return false
        val out = Tok.motion_volumeRestSlow.toLong() + max(Tok.motion_volumeRestFast.toLong(), Tok.motion_volumeScrimOut.toLong())
        val back = Tok.motion_volumeNumberBack.toLong()
        val inMs = Tok.motion_seekReadoutIn.toLong()
        val seekLegs = seekIn >= 0 && seekK(now) > 0f &&
            (now < seekIn + inMs || (seekOut >= 0 && now < seekOut + inMs) || (seekEnd >= 0 && now >= seekEnd + Tok.seekReadoutHold.toLong()))
        val legs = (closeAt >= 0 && now < closeAt + closeMs()) ||
            (fadeAt >= 0 && now >= fadeAt && now < fadeAt + out) ||
            (!held && now >= numberAt() && now < numberAt() + Tok.motion_volumeNumberFade.toLong()) ||
            (chgAt >= 0 && numFrom < 1f && now < chgAt + numberBack(numSeek)) ||
            (backAt >= 0 && now < backAt + back) || (pressEnd == Up.Cancelled && now < pressEnd()) ||
            (numCut >= 0 && now < numCut + Tok.motion_volumeNumberFade.toLong()) || seekLegs
        val key = drawnParts?.let { lookKey(look(now), it.ppu) != drawnKey } ?: true
        return now < endAt() || legs || key || exitPress.moving(now.toFloat()) || (crossAt >= 0 && now < crossAt + crossMs()) ||
            tiltK(now) != drawnK || (tilt && upAt >= 0 && now >= upAt + tiltHold() && drawnK != 0f) || (tilt && upAt < 0 && drawnK != 1f)
    }

    override fun wakeAt(now: Long): Long? {
        val r = if (tilt && upAt >= 0) upAt + tiltHold() else -1
        val fast = if (fadeAt >= 0) fadeAt + Tok.motion_volumeRestSlow.toLong() else -1
        val gone = if (fadeAt >= 0) fast + Tok.motion_volumeScrimOut.toLong() else -1
        val cross = if (crossAt >= 0) crossAt + crossMs() else -1
        val exitDue = exitPress.due(now.toFloat())?.toLong() ?: -1
        val glyphDue = if (owns && glyphAt >= 0) glyphAt + Tok.seekHoldMs.toLong() else -1
        val linger = if (seekEnd >= 0) seekEnd + Tok.seekReadoutHold.toLong() else -1
        var w: Long? = null
        for (c in listOf(r, endAt(), if (shown && !held) numberAt() else -1, fadeAt, fast, gone, cross, pressEnd(), exitDue, glyphDue, linger)) {
            if (c > now && (w == null || c < w)) w = c
        }
        return w
    }

    companion object {
        fun closeMs(): Long =
            max(Tok.motion_volumeTouchClose.toLong(), Tok.motion_volumeTouchScrim.toLong() - Tok.motion_volumeTouchScrimLead.toLong())

        fun crossMs(): Long = maxOf(
            Tok.motion_volumeTextOutFade.toLong(),
            Tok.motion_volumeTextOut.toLong(),
            Tok.motion_volumeTextInAt.toLong() + max(Tok.motion_volumeTextIn.toLong(), Tok.motion_volumeTextInFade.toLong()),
        )

        fun numberText(percent: Int): String = (if (percent < PAD) "0" else "") + percent

        fun seekText(t: Long, dur: Long): String {
            val s = max(0L, t / MS_S)
            return if (dur >= HOUR_MS) {
                "${s / HOUR_S}:${pad2(s / MIN_S % MIN_S)}:${pad2(s % MIN_S)}"
            } else {
                "${s / MIN_S}:${pad2(s % MIN_S)}"
            }
        }
    }
}
