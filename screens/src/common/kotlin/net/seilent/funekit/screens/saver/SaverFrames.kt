package net.seilent.funekit.screens.saver

import kotlinx.atomicfu.locks.SynchronizedObject
import kotlinx.atomicfu.locks.synchronized
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelChildren
import kotlinx.coroutines.launch
import net.seilent.funekit.Kit
import net.seilent.funekit.Scale
import net.seilent.funekit.screens.host.Bleed
import net.seilent.funekit.screens.music.nowplaying.CoverBlur
import net.seilent.funekit.screens.music.nowplaying.NpPicture
import net.seilent.funekit.screens.music.nowplaying.npSource
import kotlin.coroutines.CoroutineContext

private const val OPAQUE = 0xFF000000.toInt()

internal class SaverFrame(val picture: NpPicture, val texels: Bleed, val pad: Bleed)

internal fun saverFrame(p: NpPicture, w: Int, h: Int, pad: Bleed, s: Scale): SaverFrame? {
    val (at, size) = npSource(p, w, h) ?: return null
    val px = IntArray(size.width * size.height)
    p.image.readPixels(px, at.x, at.y, size.width, size.height)
    val g = CoverBlur.sample(px, size.width, size.height, w, h) ?: return null
    val pl = ((pad.left.toLong() * g.w + w - 1) / w).toInt()
    val pr = ((pad.right.toLong() * g.w + w - 1) / w).toInt()
    val pt = ((pad.top.toLong() * g.h + h - 1) / h).toInt()
    val pb = ((pad.bottom.toLong() * g.h + h - 1) / h).toInt()
    val pw = g.w + pl + pr
    val ph = g.h + pt + pb
    val out = if (pl == 0 && pr == 0 && pt == 0 && pb == 0) {
        g.px
    } else {
        IntArray(pw * ph).also { o ->
            for (y in 0 until ph) {
                val row = (y - pt).coerceIn(0, g.h - 1) * g.w
                for (x in 0 until pw) o[y * pw + x] = g.px[row + (x - pl).coerceIn(0, g.w - 1)]
            }
        }
    }
    CoverBlur.blur(out, pw, ph, CoverBlur.radius(CoverBlur.sigma(s)))
    for (i in out.indices) out[i] = out[i] or OPAQUE
    val raster = Kit.host.raster
    return SaverFrame(NpPicture(raster.compose(raster.fromArgb(out, pw, ph)), whole = true), Bleed(pl, pt, pr, pb), pad)
}

internal class SaverFrames(private val onMade: () -> Unit, private val build: (NpPicture, Int, Int, Bleed, Scale) -> SaverFrame? = ::saverFrame) : SynchronizedObject() {
    private data class Key(val photo: NpPicture, val w: Int, val h: Int, val ppu: Float, val pad: Bleed)

    private val job = SupervisorJob()
    private var asked: Key? = null
    private var held: Key? = null
    private var made: SaverFrame? = null

    var asks = 0
        private set

    fun of(photo: NpPicture?): NpPicture? = frameOf(photo)?.picture

    fun frameOf(photo: NpPicture?): SaverFrame? = synchronized(this) { made?.takeIf { photo != null && held?.photo == photo } }

    fun tick(photo: NpPicture?, w: Int, h: Int, pad: Bleed, ask: Boolean, s: Scale, work: CoroutineContext) {
        val want = photo?.let { Key(it, w, h, s.stdPpu, pad) }
        val k = synchronized(this) {
            if (asked != null && asked != want) {
                asked = null
                job.cancelChildren()
            }
            if (held != want) {
                held = null
                made = null
            }
            if (want == null || held != null || asked == want || !ask) return
            asked = want
            asks++
            want
        }
        CoroutineScope(work + job).launch {
            val f = build(k.photo, k.w, k.h, k.pad, s)
            val kept = synchronized(this@SaverFrames) {
                (asked == k).also {
                    if (it) {
                        asked = null
                        held = k
                        made = f
                    }
                }
            }
            if (kept) onMade()
        }
    }

    fun drop() {
        synchronized(this) {
            asked = null
            held = null
            made = null
        }
        job.cancelChildren()
    }
}
