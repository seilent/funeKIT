package net.seilent.funekit.kit.saver.mv

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.toArgb
import net.seilent.funekit.Kit
import net.seilent.funekit.fx
import net.seilent.funekit.fxProgress
import net.seilent.funekit.gen.Tok
import net.seilent.funekit.kit.Ink
import net.seilent.funekit.kit.art.KitImage
import net.seilent.funekit.kit.saver.A256
import net.seilent.funekit.kit.saver.SUB
import net.seilent.funekit.kit.saver.SaverGlyphs
import net.seilent.funekit.kit.saver.SaverPositionAt
import net.seilent.funekit.kit.saver.SaverRect
import net.seilent.funekit.kit.saver.SaverWords
import net.seilent.funekit.kit.saver.Worker
import net.seilent.funekit.kit.saver.alpha256
import net.seilent.funekit.kit.saver.ms
import net.seilent.funekit.kit.saver.saverBreaks
import net.seilent.funekit.kit.saver.utf8
import kotlin.concurrent.Volatile
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min

internal const val MV_SLOTS = 3
private const val TWO = 2L
private const val THIRDS = 3L
private const val A_BITS = 8
private const val BYTE = 0xFFL
private const val FNV_BASIS = -0x340d631b7bdddcdbL
private const val FNV_PRIME = 0x100000001b3L
private const val GOLDEN64 = -0x61c8864680b583ebL
private const val MIX_SHIFT = 33
private const val MIX_A = -0xae502812aa7333L
private const val MIX_B = -0x3b314601e57a13adL
private const val FRAME_MS = 17L
private const val REACH = 3L

private val full = A256.toInt()
private val fadeMs = ms(fx(Tok.motion_backdropFade)).toLong()
private val halfMs = fadeMs / TWO
private val flashUp = max(1L, ms(fx(Tok.motion_mvFlashUp)).toLong())
private val flashHold = ms(fx(Tok.motion_mvFlashHold)).toLong()
private val flashDown = max(1L, ms(fx(Tok.motion_mvFlashDown)).toLong())
private val cutMs = ms(fx(Tok.motion_mvCut)).toLong()
private val openMs = ms(fx(Tok.motion_mvOpen)).toLong()
private val flashPeak = alpha256(fx(Tok.mvFlash)).toLong()
private val cardFadeMs = ms(fx(Tok.motion_mvCardFade)).toLong()
private val lyricU = fx(Tok.mvLyric)
private val subU = fx(Tok.mvSub)
private val marginU = fx(Tok.saverBottomMargin)

private val noMap = IntArray(0)

class MvGround(val image: KitImage, val map: IntArray, val lab: MvLab)

private class MvPlanJob(val w: SaverWords?, val walk: MvWalk, val landed: Long) {
    var plan = MvPlan()
    var shots: List<MvTake> = emptyList()
    var took = 0L

    @Volatile
    var gone = false

    @Volatile
    var done = false

    fun build(f: MvFrame, glyphs: SaverGlyphs, camera: MvCamera) {
        val w = this.w
        val at = Kit.host.elapsedMs()
        if (w != null) {
            var kana = false
            if (w.lines.isNotEmpty() && w.ms.size == w.lines.size) {
                val q = MvPlan()
                mvGroup(w, q)
                kana = mvKana(w, q.lines)
            }
            val st = style(f.textPx(lyricU), kana)
            val width = (f.w - TWO * f.px(marginU)).toInt()
            val n = w.lines.size
            val wide64 = IntArray(n)
            val rows = IntArray(n)
            val laid = ArrayList<MvRow>()
            for (k in 0 until n) {
                if (gone) return
                val w64 = glyphs.run(st, w.lines[k]).width64
                wide64[k] = w64
                rows[k] = if (w64 <= width * SUB) 1 else if (mvRows(glyphs, st, w.lines[k], lazyOf(saverBreaks(w.lines[k])), width, whole = false, laid)) laid.size else -1
            }
            if (gone) return
            val ladder = mvSizes(f, true)
            val pitch = IntArray(ladder.sizes.size) { pitchOf(f.textPx(ladder.sizes[it])) }
            val subPitch = pitchOf(f.textPx(subU))
            val p = mvPlan(w, f, wide64)
            for (l in p.lines) if (l.main >= 0 && l.main < n) l.tall = mvTall(f, l, w, wide64[l.main], rows[l.main], pitch, subPitch)
            plan = p
            if (gone) return
            shots = camera.shots(p, walk, landed)
            if (gone) return
        }
        took = Kit.host.elapsedMs() - at
        done = true
    }
}

private class MvTakes {
    var plan: MvPlan? = null
    var walk: MvWalk? = null
    var landed = -1L
    var shots: List<MvTake> = emptyList()

    fun put(p: MvPlan, w: MvWalk, l: Long, s: List<MvTake>) {
        plan = p
        walk = w
        landed = l
        shots = s
    }
}

private fun fnv(h0: Long, s: ByteArray): Long {
    var h = h0
    for (c in s) {
        h = h xor (c.toLong() and BYTE)
        h *= FNV_PRIME
    }
    return h
}

private fun mix(h0: Long): Long {
    var h = h0
    h = h xor (h ushr MIX_SHIFT)
    h *= MIX_A
    h = h xor (h ushr MIX_SHIFT)
    h *= MIX_B
    h = h xor (h ushr MIX_SHIFT)
    return h
}

private fun mvHash64(s: String, salt: Long = 0L): Long = mix(fnv(FNV_BASIS xor (salt * GOLDEN64), utf8(s)))

class SaverMv(val frame: MvFrame, internal val glyphs: SaverGlyphs, private val worker: Worker) {
    var on by mutableStateOf(false)
        private set
    var pos: SaverPositionAt? = null
    var running: (() -> Boolean)? = null
    var freed: (() -> Unit)? = null
    var log: ((String) -> Unit)? = null
    internal var plan: MvPlan? = null
    internal var words: SaverWords? = null
    private var wantWords: SaverWords? = null
    private var job: MvPlanJob? = null
    internal val slots = Array(MV_SLOTS) { MvSlot() }
    private var ahead = MvSlot()
    internal val marks = MvMarks()
    private val clock = MvClock()
    private var fresh = true
    private var pushFrom = -1L
    private var seek = -1L
    private var lastPos = -1L
    private val smooth = frame.board.mvSmooth
    internal val paints by lazy { MvPaints(Kit.parts.mvPainter(smooth)) }
    private var drewWalk: MvWalk? = null
    private var drewPos = -1L
    private var drewAt = -1L
    private var drewGap = 0L
    internal val camera = MvCamera(frame)
    private val takes = arrayOf(MvTakes(), MvTakes())
    var ground: MvGround? = null
        private set
    var groundKey = 0L
        private set
    private var laid = false
    private var awaiting = false
    internal var walk = MvWalk(IntArray(0), IntArray(0))
        private set
    private var dipAt = -1L
    private var upAt = -1L
    private var landAt = -1L
    private var openAt = -1L
    private var inAt = -1L
    private var haltAt = -1L
    private var turnAt = -1L
    private var turnMix = -1
    private val turnE = MvExpo()
    private var turnK = full
    private val turnPose = MvPose()
    private val lastPose = MvPose()
    internal var mixing = false
        private set
    internal var froze = false
        private set
    internal var lastMix = -1
        private set
    private var lastK = full
    private val lastE = MvExpo()
    private var shownLead = 0L
    private var oldPivot = -1L
    private var oldOpen = -1L
    private var oldLead = 0L
    private var oldLanded = -1L
    private var oldSeeks = 0
    private var oldGen = 0
    private var oldOk = false
    private var oldEnd = -1L
    private var oldClosed = -1L
    internal val oldPose = MvPose()
    private var nextAt = -1L
    internal val nextPose = MvPose()
    private var seeks = 0
    private var planGen = 0
    private val mixAt = MvMixAt()
    internal var effects: MvFx? = null
        private set
    private val lab: MvLab? get() = ground?.lab
    private val scratch = MvScratch()
    private val onePose = arrayListOf(MvPose())
    private val shown = ArrayList<SaverRect>(MV_SLOTS)
    private val shownAt = IntArray(MV_SLOTS)
    internal val vert = MvVertState()
    private val viewPose = MvPose()
    private val viewMap = IntArray(mvBands * mvBands)
    internal var title = ""
    internal var artist = ""
    internal var card = MvSlot()
        private set
    internal var cardOld = MvSlot()
        private set
    private var cardTitle: String? = null
    private var cardArtist: String? = null
    internal var cardAt = -1L
        private set
    private var cardReadyAt = -1L
    internal var cardWas = 0
        private set
    private var cardLab: MvLab? = null
    private val cardPose = MvPose()
    internal var restAt = -1L
        private set
    val resting: Boolean get() = restAt >= 0
    internal val restFrom = MvPose()

    fun setWords(w: SaverWords?) {
        wantWords = w
    }

    fun begin() {
        on = true
        plan = null
        words = null
        job?.gone = true
        job = null
        for (s in slots) s.clear()
        ahead.clear()
        vert.rules.clear()
        vert.cols.clear()
        fresh = true
        pushFrom = -1
        seek = -1
        lastPos = -1
        haltAt = -1
        oldLead = 0
        shownLead = 0
        turnAt = -1
        inAt = -1
        openAt = -1
        landAt = if (laid) 0L else -1L
        awaiting = !laid
        restAt = -1
        dropCards()
        clock.reset()
        if (effects == null) {
            val j = MvFx(frame)
            effects = j
            worker.execute {
                val at = Kit.host.elapsedMs()
                j.build()
                log?.invoke("saver mv fx ${frame.w}x${frame.h} built in ${Kit.host.elapsedMs() - at} ms")
            }
        }
    }

    fun drop() {
        paints.quads.said()?.let { log?.invoke(it) }
        on = false
        plan = null
        words = null
        job?.gone = true
        job = null
        for (s in slots) s.clear()
        ahead.clear()
        vert.rules.clear()
        vert.cols.clear()
        turnAt = -1
        inAt = -1
        dropCards()
        effects?.drop()
        effects = null
        if (restAt >= 0) return
        dipAt = -1
        upAt = -1
        dropGround()
    }

    fun track(now: Long) {
        paints.quads.said()?.let { log?.invoke(it) }
        turnMix = if (mixing) lastMix else -1
        turnE.set(lastE.gain, lastE.lift)
        turnK = lastK
        turnPose.set(if (froze) nextPose else lastPose)
        if (mixing) oldClosed = oldPivot
        oldLead = 0
        shownLead = 0
        turnAt = now
        inAt = now
        openAt = now
        walk.landed = if (laid && dipAt < 0) 0L else -1L
        landAt = if (walk.landed < 0) -1L else now
        leave(now)
        cardSwap(now, max(0L, lastPos))
        cardTitle = null
        awaiting = true
        lastPos = -1
        haltAt = -1
        clock.reset()
        plan = null
        vert.cols.clear()
        words = null
        job?.gone = true
        job = null
        fresh = true
    }

    fun position(now: Long): Long = clock.pos(pos, now)

    fun entries(): LongArray? {
        val p = plan ?: return null
        if (job != null || words == null || words !== wantWords) return null
        return p.lines.filter(::mvKeyed).map(MvLine::ms).toLongArray()
    }

    internal fun takes(p: MvPlan): List<MvTake> {
        for (e in takes) if (e.plan === p && e.walk === walk && e.landed == walk.landed) return e.shots
        val e = takes[if (takes[0].plan === p) 0 else if (takes[1].plan === p || takes[0].plan === plan) 1 else 0]
        e.put(p, walk, walk.landed, camera.shots(p, walk, walk.landed))
        return e.shots
    }

    internal fun takeOf(p: MvPlan, ms: Long): Int {
        val t = takes(p)
        var lo = 0
        var hi = t.size
        while (lo < hi) {
            val mid = (lo + hi) ushr 1
            if (ms < t[mid].at) hi = mid else lo = mid + 1
        }
        return lo - 1
    }

    internal fun sameShot(p: MvPlan, a: Int, b: Int): Boolean = takeOf(p, p.lines[a].ms) == takeOf(p, p.lines[b].ms)

    internal fun cutIn(p: MvPlan, i: Int): Long {
        val last = max(i, p.lines[i].pair)
        var lo = 0
        var hi = p.blocks.size
        while (lo < hi) {
            val mid = (lo + hi) ushr 1
            if (last < p.blocks[mid].line) hi = mid else lo = mid + 1
        }
        if (lo >= p.blocks.size || !p.blocks[lo].hard) return -1L
        val t = takes(p)
        val k = takeOf(p, p.blocks[lo].ms)
        return if (k >= 0 && t[k].block == lo) t[k].at else -1L
    }

    internal fun offIn(p: MvPlan, i: Int, lag: Long): Long {
        val off = mvOffAt(p, i) + lag
        val cut = cutIn(p, i)
        return if (cut >= 0 && off + mvOut(p, i) > cut) cut else off
    }

    internal fun outIn(p: MvPlan, i: Int, lag: Long): Long {
        val cut = cutIn(p, i)
        return if (cut >= 0 && mvOffAt(p, i) + lag + mvOut(p, i) > cut) 0L else mvOut(p, i)
    }

    internal fun ruleEnd(r: MvRules): Long {
        if (r.phrase < 0) return r.until
        val t = takes(r.plan)
        val k = takeOf(r.plan, r.plan.lines[r.phrase].ms)
        val hard = k >= 0 && k + 1 < t.size && t[k + 1].block >= 0
        return if (hard) min(r.until, t[k].end) else r.until
    }

    internal fun fits(g: MvGround): Boolean = Kit.host.raster.width(g.image) == frame.h && g.lab.cell == mvLabCell(frame.w)

    internal fun ground(g: MvGround?, key: Long, now: Long, up: Boolean) {
        if (g != null && !fits(g)) return
        if (laid && key == groundKey && g === ground) {
            awaiting = awaiting && dipAt >= 0
            return
        }
        if (laid && key == groundKey && ground != null && g != null) {
            awaiting = awaiting && dipAt >= 0
            ground = g
            val landed = walk.landed
            walk = mvWalk(g.map, frame)
            walk.landed = landed
            return
        }
        upAt = if (!up) -1L else if (dipAt >= 0) max(now, dipAt + halfMs) else now
        dipAt = -1
        ground = g
        walk = mvWalk(g?.map ?: noMap, frame)
        walk.landed = max(0L, position(now))
        landAt = now
        turnAt = -1
        groundKey = key
        laid = true
        awaiting = false
        val p = position(now)
        val pl = plan
        ahead.clear()
        for (s in slots) {
            if (pl == null || s.plan !== pl || s.leave >= 0 || s.phrase < 0) continue
            val l = pl.lines[s.phrase]
            val from = if (l.pair >= 0 && l.pair < s.phrase) pl.lines[l.pair].ms else l.ms
            if (p < from + s.lag) s.clear()
        }
    }

    internal fun dip(now: Long, up: Boolean) {
        if (up) {
            if (dipAt < 0) dipAt = now - (full - groundA(now)) * halfMs / full
            upAt = -1
            walk.landed = -1
            landAt = -1
            return
        }
        dropGround()
    }

    internal fun dropGround() {
        if (!laid && ground == null) return
        ground = null
        laid = false
        groundKey = 0
    }

    internal fun rest(now: Long) {
        pose(now, restFrom)
        restAt = now
    }

    internal fun restEnd() {
        if (restAt < 0) return
        restAt = -1
        if (on) return
        dipAt = -1
        upAt = -1
        dropGround()
    }

    internal fun groundA(now: Long): Int = when {
        upAt >= 0 -> if (halfMs > 0) ((now - upAt) * full / halfMs).coerceIn(0L, A256).toInt() else full
        dipAt >= 0 -> if (halfMs > 0) full - ((now - dipAt) * full / halfMs).coerceIn(0L, A256).toInt() else 0
        else -> full
    }

    internal fun cardIn(now: Long): Int {
        val half = max(1L, halfMs)
        return if (inAt < 0) full else ((now - inAt - half).coerceIn(0L, half) * full / half).toInt()
    }

    private fun calm(now: Long): Int = if (haltAt < 0) full else (full - full * (now - haltAt).coerceIn(0L, flashDown) / flashDown).toInt()

    private fun lift(): Long = if (openAt < 0 || landAt < 0) -1L else max(openAt + openMs, landAt)

    internal fun cardOn(now: Long): Int {
        val l = lift()
        return if (l < 0 || now < l) full else (full - full * min(now - l, flashDown) / flashDown).toInt()
    }

    internal fun open(p: MvPlan, pos: Long, inA: Int, onA: Int): Int {
        if (p.first < 0 || p.lines[p.first].ms < flashUp + flashHold || pos < 0) return 0
        val l = p.lines[p.first]
        val lead = if (l.cut) l.ms - max(1L, cutMs / THIRDS) else l.ms
        val lift = min(max(openMs, if (walk.landed < 0) lead else walk.landed), lead)
        val drop = l.cut && lift == lead
        val a = if (pos < lift) flashPeak else if (!drop && pos < lift + flashDown) flashPeak - flashPeak * (pos - lift) / flashDown else 0L
        return (min(a, flashPeak * onA / full) * inA / full).toInt()
    }

    internal fun cardUp(now: Long, pos: Long): Boolean {
        val p = plan ?: return false
        return pos >= 0 && open(p, pos, cardIn(now), cardOn(now)) >= flashPeak && pos < max(openMs, walk.landed)
    }

    internal fun pose(now: Long, o: MvPose) {
        if (turnAt >= 0) {
            o.set(turnPose)
            return
        }
        val p = position(now)
        val pl = if (p >= 0) plan else null
        camera.pose(pl, if (pl != null) takes(pl) else emptyList(), max(0L, p), o)
    }

    internal fun expoAt(now: Long, a: Int, out: MvExpo) {
        val p = position(now)
        val k = calm(now) * a shr A_BITS
        if (turnAt >= 0) {
            val d = ((full - (now - turnAt) * full / max(1L, halfMs)).coerceIn(0L, A256) * (if (turnK > 0) min(full, k * full / turnK) else 0) shr A_BITS).toInt()
            out.set(full + (turnE.gain - full) * d / full, turnE.lift * d / full)
            return
        }
        val pl = plan
        if (pl == null || p < 0) {
            out.set(full, 0)
            return
        }
        mvExpo(pl, p, k, out)
    }

    private fun mixStep(now: Long, a: Int) {
        val was = mixing
        mixing = false
        froze = false
        lastMix = -1
        lastK = full
        lastE.set(full, 0)
        shownLead = 0
        val p = position(now)
        if (ground == null || cardUp(now, p)) {
            if (smooth) drewWalk = null
            return
        }
        expoAt(now, a, lastE)
        lastK = calm(now) * a shr A_BITS
        val lead = oldLead + if (haltAt >= 0 && was) max(0L, now - max(haltAt, oldOpen)) else 0L
        val pl = plan
        var mix = if (pl != null && turnAt < 0) mvShotMix(pl, p + lead, mixAt) else -1
        var pivot = if (pl != null && turnAt < 0) mixAt.pivot else -1L
        val next = if (pl != null && turnAt < 0) mixAt.next else -1L
        val until = if (pl != null && turnAt < 0) mixAt.until else -1L
        var carry = false
        if (lead > 0 && turnAt < 0 && pivot != oldPivot) {
            carry = mix >= 0 && oldPivot >= 0 && pivot > oldPivot && pivot < oldEnd
            oldClosed = oldPivot
            if (!carry) mix = -1
        }
        if (turnAt >= 0 && turnMix >= 0) {
            mix = turnMix + ((full - turnMix) * (now - turnAt).coerceIn(0L, max(1L, fadeMs)) / max(1L, fadeMs)).toInt()
            pivot = oldPivot
        }
        if (mix >= 0 && turnAt < 0 && pl != null && (pivot != oldPivot || walk.landed != oldLanded || planGen != oldGen || seeks != oldSeeks)) {
            val reach = max(drewGap, now - drewAt).coerceIn(FRAME_MS, REACH * FRAME_MS)
            val drew = smooth && pivot != oldPivot && lead == 0L && walk.landed == oldLanded && planGen == oldGen &&
                seeks == oldSeeks && drewWalk === walk && drewPos < pivot && pivot - drewPos <= reach
            if (planGen != oldGen || seeks != oldSeeks) oldClosed = -1
            oldPivot = pivot
            oldOpen = now
            oldLead = if (carry) lead else 0L
            oldLanded = walk.landed
            oldSeeks = seeks
            oldGen = planGen
            oldOk = groundA(now) >= full
            if (drew) oldPose.set(lastPose) else camera.pose(pl, takes(pl), pivot - 1, oldPose)
            nextAt = -1
        }
        if (mix >= 0 && turnAt < 0 && (!oldOk || pivot == oldClosed)) mix = -1
        if (mix >= 0 && turnAt < 0) oldEnd = until
        val fr = mix > 0 && next >= 0 && turnAt < 0 && pl != null
        if (fr && next != nextAt && pl != null) {
            nextAt = next
            camera.pose(pl, takes(pl), next - 1, nextPose)
        }
        if (mix < 0) oldLead = 0
        mixing = mix >= 0
        froze = fr
        lastMix = mix
        shownLead = if (mix >= 0 && turnAt < 0) lead else 0L
        if (smooth) {
            val w = if (turnAt < 0 && pl != null && p >= 0) walk else null
            drewGap = if (w != null && w === drewWalk) now - drewAt else 0L
            drewWalk = w
            drewPos = p
            drewAt = now
        }
    }

    fun step(now: Long, a: Int = full) {
        if (!on) return
        if (openAt < 0) openAt = now
        val sought = clock.step(pos, now)
        val raw = clock.lastRaw
        if (dipAt >= 0 && now >= dipAt + halfMs) {
            val held = ground != null
            dropGround()
            if (held) freed?.invoke()
        }
        if (upAt >= 0 && now >= upAt + halfMs) upAt = -1
        if (turnAt >= 0 && now >= turnAt + fadeMs) turnAt = -1
        val p = clock.pos(pos, now)
        if (sought) {
            leave(now)
            seek = p
            seeks++
            oldLead = 0
            shownLead = 0
        }
        lastPos = p
        val run = running
        val stopped = raw >= 0 && run != null && !run()
        if (!stopped && !sought && turnAt < 0 && haltAt >= 0 && mixing) oldLead = shownLead
        haltAt = if (!stopped) -1L else if (haltAt < 0) now else haltAt
        val asked = job
        if (wantWords !== words && !(asked != null && asked.w === wantWords)) {
            asked?.gone = true
            val j = MvPlanJob(wantWords, walk, walk.landed)
            job = j
            worker.execute { j.build(frame, glyphs, camera) }
        } else if (asked != null && asked.w !== wantWords) {
            asked.gone = true
            job = null
        }
        val ready = job
        if (ready != null && ready.done) {
            val push = !fresh && plan != null
            for (s in slots) {
                val sp = s.plan
                val begun = s.leave >= 0 || (push && sp != null && s.phrase >= 0 && s.g.isNotEmpty() && p >= 0 && p >= sp.lines[s.phrase].ms + s.lag)
                if (!begun) s.clear()
            }
            pushFrom = if (push) p else -1L
            val e = takes[if (takes[0].plan === plan) 1 else 0]
            plan = ready.plan
            log?.invoke("saver mv plan of ${ready.plan.lines.size} lines laid in ${ready.took} ms")
            if (ready.walk === walk && ready.landed == walk.landed) e.put(ready.plan, walk, walk.landed, ready.shots)
            planGen++
            vert.cols.clear()
            words = ready.w
            job = null
            fresh = false
        }
        for (o in slots) {
            if (o.phrase < 0 || (o.plan === plan && o.leave < 0)) continue
            val op = o.plan
            if (op == null || (if (o.leave >= 0) now >= o.leave + mvOut(op, o.phrase) else p < 0 || p >= offIn(op, o.phrase, o.lag) + outIn(op, o.phrase, o.lag))) o.clear()
        }
        want(now)
        mixStep(now, a)
        pose(now, lastPose)
    }

    fun keep() {
        for (s in slots) for (g in s.g) glyphs.keep(g.face, g.px, g.gid)
        for (g in ahead.g) glyphs.keep(g.face, g.px, g.gid)
        for (g in card.g) glyphs.keep(g.face, g.px, g.gid)
    }

    internal fun find(k: Int): MvSlot? = slots.firstOrNull { it.phrase == k && it.plan != null && it.plan === plan && it.leave < 0 }

    private fun dropCards() {
        card.clear()
        cardOld.clear()
        cardTitle = null
        cardArtist = null
        cardAt = -1
        cardReadyAt = -1
    }

    internal fun cardA(pos: Long): Int {
        val p = plan
        if (p == null || p.first < 0) return if (job != null || pos <= 0) full else 0
        val first = p.lines[p.first].ms
        val tail = offIn(p, p.last, 0L) + outIn(p, p.last, 0L)
        return if (pos < tail) full - alpha256(fxProgress(pos - first, cardFadeMs)) else alpha256(fxProgress(pos - tail, cardFadeMs))
    }

    internal fun cardFade(now: Long): Int = when {
        cardAt < 0 -> full
        cardReadyAt < 0 -> 0
        else -> alpha256(fxProgress(now - max(cardAt, cardReadyAt), max(1L, cardFadeMs)))
    }

    private fun cardSwap(now: Long, pos: Long) {
        cardWas = if (card.ready) min(cardA(pos), cardFade(now)) else 0
        val o = cardOld
        o.clear()
        cardOld = card
        card = o
        cardAt = now
        cardReadyAt = -1
    }

    private fun boxes(s: MvSlot, run: Int): List<SaverRect> {
        val v = ArrayList<SaverRect>(s.g.size)
        for (g in s.g) if (run < 0 || g.run == run) v += SaverRect(g.box.x0 + s.x, g.box.y0 + s.y, g.box.x1 + s.x, g.box.y1 + s.y)
        if (v.isEmpty()) v += s.ink
        return v
    }

    private fun cardPick(run: Int, ps: MvPose): MvPick {
        onePose[0].set(ps)
        return mvPick(frame, lab, boxes(card, run), onePose, emptyList(), 1, Ink.bg.toArgb(), scratch)
    }

    private fun rings(s: MvSlot) {
        val p = s.pick ?: return
        val low = s.lower ?: p
        for (j in listOfNotNull(s.job, s.wide)) {
            j.ring0 = p.ring0
            j.ring1 = p.ring1
            j.low0 = low.ring0
            j.low1 = low.ring1
            j.shade = max(1, ceil(p.ring1).toInt())
        }
    }

    private fun hold(s: MvSlot) {
        val j = s.job ?: return
        if (s.posted) return
        if (s.pick == null) {
            val pl = s.plan ?: return
            if (!takePick(pl, s)) return
        }
        s.posted = true
        val w = s.wide
        val k = s.phrase
        val mate = if (s.kind == MvKind.Vert && j.rules.isNotEmpty()) ArrayList(s.mate) else null
        worker.execute {
            val r = mvCovs(j.g, glyphs)
            if (r != null) {
                mvBuild(j, r)
            } else {
                j.failed = true
                log?.invoke("saver mv atlas $k not built: a glyph has no raster")
            }
            if (r != null && mate != null) mvInk(j, r, mate, glyphs)
            j.done = true
            if (w != null) {
                if (r != null) mvBuild(w, r) else w.failed = true
                w.done = true
            }
        }
    }

    private fun ready(s: MvSlot) {
        val j = s.job ?: return
        if (s.posted && !s.ready && j.done && !j.failed) s.ready = true
    }

    private fun wantCard(now: Long, q: Long) {
        val same = cardTitle == title && cardArtist == artist
        var flip = false
        val j = lab
        val up = card.pick
        val low = card.lower
        if (up != null && low != null && j != null && j !== cardLab) {
            cardLab = j
            cardPose.set(if (mixing && lastMix < full / TWO) oldPose else if (froze) nextPose else lastPose)
            flip = cardPick(0, cardPose).dark != up.dark || cardPick(1, cardPose).dark != low.dark
        }
        if (!same || (card.job != null && flip)) {
            if (card.job != null) cardSwap(now, q)
            cardTitle = title
            cardArtist = artist
            card.clear()
            if (mvLayCard(frame, glyphs, title, artist, card)) {
                card.pick = cardPick(0, lastPose)
                card.lower = cardPick(1, lastPose)
                cardLab = lab
                rings(card)
            }
        }
        hold(card)
        for (s in slots) ready(s)
        ready(ahead)
        ready(card)
        if (card.ready && cardReadyAt < 0) cardReadyAt = now
        if (card.job != null && !card.ready && cardAt < 0 && cardA(q) > 0) cardAt = now
        if (cardAt >= 0 && cardReadyAt >= 0 && now >= max(cardAt, cardReadyAt) + cardFadeMs) {
            cardOld.clear()
            cardAt = -1
        }
    }

    private fun want(now: Long) {
        val q = max(0L, clock.pos(pos, now))
        wantCard(now, q)
        val pl = plan ?: return
        val ws = words ?: return
        val i = mvLineAt(pl, q)
        val n = pl.lines.size
        for (s in slots) if (s.plan != null && s.phrase >= 0 && s.leave < 0 && (s.plan !== pl || s.phrase < i - 1)) hold(s)
        var top = i + 1
        while (top + 1 < n && pl.lines[top + 1].ms <= pl.lines[i + 1].ms) top++
        if (ahead.phrase >= 0 && (ahead.plan !== pl || ahead.phrase < i - 1 || ahead.phrase > top)) ahead.clear()
        var laid = false
        for (k in max(0, i - 1)..min(top, n - 1)) {
            val l = pl.lines[k]
            if (l.blank || (pushFrom >= 0 && l.ms <= pushFrom) || (seek >= 0 && l.ms < seek - mvOverlapMs)) continue
            var s = find(k)
            if (s == null) {
                val lag = if (seek >= 0 && l.ms <= seek) seek - l.ms else 0L
                val gone = q >= offIn(pl, k, lag) + outIn(pl, k, lag)
                if (gone && ahead.phrase == k) ahead.clear()
                if ((awaiting && l.ms - q >= mvOverlapMs) || gone) continue
                fun free(o: MvSlot): Boolean =
                    o.phrase < 0 || (o.plan === pl && o.leave < 0 && o.phrase < k && q >= offIn(pl, o.phrase, o.lag) + outIn(pl, o.phrase, o.lag))
                val at = if (free(slots[k % MV_SLOTS])) k % MV_SLOTS else slots.indexOfFirst { free(it) }
                val early = ahead.phrase == k
                if (at >= 0 && early) {
                    val o = slots[at]
                    slots[at] = ahead
                    o.clear()
                    ahead = o
                    hold(slots[at])
                    continue
                }
                if (early) {
                    hold(ahead)
                    continue
                }
                if (laid || (at < 0 && ahead.phrase >= 0)) continue
                val o = if (at >= 0) slots[at] else ahead
                laid = true
                o.clear()
                shown.clear()
                var ns = 0
                for (r in slots) {
                    if (r === o || r.phrase < 0 || r.leave >= 0 || r.ink.empty) continue
                    val rp = r.plan ?: continue
                    if (rp === pl && r.phrase >= k - TWO.toInt() && r.phrase < k && offIn(pl, r.phrase, 0L) > l.ms) {
                        shown += r.ink
                        shownAt[ns++] = r.phrase
                    }
                    if (rp !== pl && offIn(rp, r.phrase, r.lag) > l.ms) {
                        shown += r.ink
                        shownAt[ns++] = -1
                    }
                }
                camera.pose(pl, takes(pl), l.ms, viewPose)
                val v = mvView(frame, ground?.map ?: noMap, viewPose, viewMap, scratch.uv)
                vert.seed = mvHash64(title, mvHash64(artist)).toInt()
                if (!mvLay(frame, glyphs, pl, ws, o, k, v, shown, shownAt, this, lag)) continue
                o.lag = lag
                s = o
            }
            hold(s)
        }
        for (s in slots) {
            val sp = s.plan ?: continue
            val j = s.job ?: continue
            if (s.phrase < 0 || s.leave >= 0) continue
            val at = sp.lines[s.phrase].ms + s.lag
            if (!j.done && q >= at + s.wait) s.wait = q - at
            if (s.ready && s.inAt < 0 && q >= at + s.wait) {
                s.inAt = now
                s.inPos = q
            } else if (s.inPos >= 0 && q != s.inPos) {
                s.lift = max(0L, now - s.inAt - (q - at - s.wait))
                s.inPos = -1
            }
            for (i in vert.rules.indices) {
                val r = vert.rules[i]
                if (r.plan === sp && r.phrase == s.phrase) {
                    r.from = at + s.wait + r.at - s.lift
                    if (s.inPos >= 0 && now - s.inAt >= r.at) r.from = min(r.from, q)
                    r.job = if (r.on) null else j
                    r.x = s.x
                    r.y = s.y
                } else if (s.held && s.ready && !r.on && r.plan === sp && r.phrase < s.phrase && sameShot(sp, r.phrase, s.phrase) && find(r.phrase) == null) {
                    r.on = true
                    r.job = null
                }
            }
        }
        for (i in vert.rules.indices) {
            val r = vert.rules[i]
            val j = r.job ?: continue
            if (r.on || !snap(r, j)) continue
            r.on = true
            r.job = null
        }
    }

    private fun snap(r: MvRules, j: MvAtlas): Boolean {
        if (!j.done || j.failed) return false
        if (!j.snapped) {
            j.snapped = true
            val x0 = j.inkX0
            val x1 = j.inkX1
            val b0 = j.boxX0
            val b1 = j.boxX1
            j.rules = j.rules.map {
                val d = if (x0 >= x1 || b0 >= b1) 0 else if (it.x1 <= (x0 + x1) / TWO.toInt()) x0 - b0 else x1 - b1
                SaverRect(it.x0 + d, it.y0, it.x1 + d, it.y1)
            }
        }
        if (j.rules.size == TWO.toInt()) {
            for (k in 0 until TWO.toInt()) r.rule[k] = SaverRect(j.rules[k].x0 + r.x, j.rules[k].y0 + r.y, j.rules[k].x1 + r.x, j.rules[k].y1 + r.y)
        }
        return true
    }

    private fun takePick(pl: MvPlan, s: MvSlot): Boolean {
        val l = if (s.phrase in pl.lines.indices) pl.lines[s.phrase] else null
        var own: MvRules? = null
        var from: MvRules? = null
        for (r in vert.rules) {
            if (r.plan !== s.plan) continue
            if (r.phrase == s.phrase) own = r
            else if (s.held && r.phrase < s.phrase && sameShot(pl, r.phrase, s.phrase)) from = r
            else if (l != null && s.kind == MvKind.Vert && l.pair >= 0 && l.pair < s.phrase && r.phrase == l.pair) from = r
        }
        val n = mvPath(pl, s, this, lastPose, scratch)
        val pk = mvPick(frame, lab, boxes(s, -1), scratch.poses, scratch.ex, n, Ink.bg.toArgb(), scratch)
        val kept = if (from != null && own == null) mvOn(from.pick, pk) else 0.0
        if (from != null && kept >= mvContrastFloor) {
            val fp = from.pick
            pk.ink = fp.ink
            pk.halo = fp.halo
            pk.haloA = fp.haloA
            pk.dark = fp.dark
            pk.ring0 = fp.ring0
            pk.ring1 = fp.ring1
            pk.contrast = kept
        }
        s.pick = pk
        s.lower = pk
        if (own != null) {
            own.pick = pk
            own.picked = true
        }
        rings(s)
        return true
    }

    private fun leave(now: Long) {
        val q = lastPos
        ahead.clear()
        for (s in slots) {
            if (s.leave >= 0) continue
            var shown = false
            val sp = s.plan
            val j = s.job
            if (sp != null && s.phrase >= 0 && j != null && q >= 0) {
                val l = sp.lines[s.phrase]
                shown = j.done && q >= l.ms + s.lag && q < offIn(sp, s.phrase, s.lag) + outIn(sp, s.phrase, s.lag)
                s.cutE = q - l.ms - s.lag
                s.leave = now
            }
            if (!shown) s.clear()
        }
        vert.rules.clear()
        seek = -1
        pushFrom = -1
    }
}
