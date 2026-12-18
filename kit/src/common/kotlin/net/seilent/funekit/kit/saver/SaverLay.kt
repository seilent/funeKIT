package net.seilent.funekit.kit.saver

import androidx.compose.ui.graphics.ImageBitmap
import kotlin.concurrent.Volatile
import kotlin.math.max

class SaverSlot(pixels0: IntArray, val side: Int) {
    internal var pixels: IntArray? = pixels0
}

data class SaverTile(val art: ImageBitmap?, val w: Int, val h: Int, val angle: Int, val dx: Int = 0, val dy: Int = 0, val slot: SaverSlot? = null) {
    init {
        require((art == null) != (slot == null))
    }
}

internal class Laid(
    val first: Boolean,
    val key: Long,
    val gen: Int,
    val from: SaverScene,
    val twin: SaverScenes,
)

fun interface Worker {
    fun execute(run: () -> Unit)
}

class SaverLay(private val s: SaverScenes, private val worker: Worker, private val tiles: (SaverTile) -> Unit = {}) {
    @Volatile
    private var laid: Laid? = null
    @Volatile
    private var asked: Laid? = null
    internal var takes = 0

    init {
        s.lay = this
        s.tiles = tiles
    }

    private fun twin(now: Long, read: Long): SaverScenes = SaverScenes(s.board, s.ppu, s.widthPx, s.heightPx, s.glyphs, null).also {
        it.specs = s.specs
        it.setTrack(s.wantTitle, s.wantArtist, s.wantAlbum, s.wantPhone)
        val f = s.pos
        if (f != null) {
            val p0 = f.at(now)
            val run = f.at(now + 1) > p0
            it.pos = SaverPositionAt { t -> if (p0 >= 0 && run) max(0L, p0 + t - now) else p0 }
        }
        it.stepAt = now
        it.posAt = read
        it.wantWords = s.wantWords
        it.art = s.art
        it.trim = s.trim
        it.cjk = s.cjk
        it.redo = s.redo
        it.redoKeep = s.redoKeep
        it.timeKeep = s.timeKeep
        it.give = s.give
        it.entryHold = s.entryHold
        it.cut = s.cut
        it.pin = s.pin
        it.tiles = tiles
        it.twin = true
    }

    private fun post(l: Laid, run: (SaverScenes) -> Unit) {
        l.twin.live = { asked === l }
        asked = l
        laid = null
        worker.execute {
            run(l.twin)
            l.twin.warm { asked === l }
            if (asked === l) laid = l
        }
    }

    fun aheadFrom(due: Long): Long = due - LEAD_MS

    internal fun drop() {
        asked = null
        laid = null
    }

    internal fun laidLanes(): List<Lane>? = laid?.twin?.lanes

    fun ahead(now: Long, due: Long) {
        if (s.mvWant || s.visible(now) || now < due - LEAD_MS || now >= due) return
        val a = asked
        if (a != null && a.first && a.key == due && a.gen == s.gen) return
        val l = Laid(true, due, s.gen, s.scene, twin(now, due))
        post(l) {
            it.rng.seed(due.toInt())
            it.firstAt = due + it.rng.uniform(it.delayMin, it.delayMax)
            it.begin(it.draw(false), it.firstAt, true)
        }
    }

    internal fun ahead(e: SaverScenes, now: Long) {
        if (!e.shown || e.cutDue >= 0) return
        if (e.startAt >= 0) {
            if (e.holdAt < 0 || e.ilude) return
        } else if (e.lanes.isEmpty() || now < e.sceneEnd() - LEAD_MS) {
            return
        }
        val at = e.nextAt()
        val a = asked
        if (a != null && !a.first && a.key == at && a.gen == e.gen && a.from == e.scene) return
        val t = twin(now, e.takeAt())
        t.rng = e.rng.copy()
        t.scene = e.scene
        val other = e.startAt < 0 && !e.afterChange
        post(Laid(false, at, e.gen, e.scene, t)) { it.begin(it.draw(other), at, false) }
    }

    private fun install(e: SaverScenes, l: Laid, d: Long) {
        val t = l.twin
        e.rng = t.rng
        e.pin = t.pin
        e.take(t)
        e.scene = t.scene
        e.sceneAt = t.sceneAt + d
        e.gap = t.gap
        e.firstAt = if (l.first) t.firstAt + d else e.firstAt
        e.lanes = t.lanes
        e.crosses = t.crosses
        e.crossLeft = t.crossLeft
        e.packPasses = t.packPasses
        e.glyphSteps = t.glyphSteps
        e.redoSteps = t.redoSteps
        e.most = t.most
        e.words = t.words
        e.start = t.start
        e.startPos = t.startPos
        e.worded = t.worded
        e.wordShapes = if (l.first) t.wordShapes else e.wordShapes + t.wordShapes
        for (lane in e.lanes) lane.shift(d)
        e.tileSet?.retain(e.lanes)
        e.keepGlyphs()
        e.regrow()
        takes++
    }

    internal fun takeFirst(e: SaverScenes, now: Long, seed: Long): Boolean {
        val l = laid
        asked = null
        laid = null
        if (l == null || !l.first || l.key != seed || l.gen != e.gen) return false
        install(e, l, now - seed)
        return true
    }

    internal fun takeNext(e: SaverScenes, at: Long): Boolean {
        val l = laid
        asked = null
        laid = null
        if (l == null || l.first || l.key != at || l.gen != e.gen || l.from != e.scene) return false
        install(e, l, 0)
        return true
    }
}
