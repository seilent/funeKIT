package net.seilent.funekit.screens.saver

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.withContext
import net.seilent.funekit.Kit
import net.seilent.funekit.api.ArtRef
import net.seilent.funekit.core.Host
import net.seilent.funekit.kit.art.KitImage
import net.seilent.funekit.kit.saver.SaverScenes
import net.seilent.funekit.kit.saver.SaverSlot
import net.seilent.funekit.screens.music.MusicSource
import kotlin.math.min

private const val OPAQUE = -0x1000000
private const val UNDECODABLE = "undecodable"

private data class SlotKey(val track: Long?, val ref: ArtRef?, val generation: Long)

internal class SlotPixels(val pixels: IntArray, val side: Int) {
    fun same(o: SlotPixels?): Boolean = o != null && o.side == side && o.pixels.contentEquals(pixels)
}

private class SlotHeld {
    var key: Any? = null
    var pixels: SlotPixels? = null
    var undecodable: Any? = null
    var thrown: Any? = null

    fun failed(k: Any?): Boolean = k != null && (k == undecodable || k == thrown)

    fun set(e: SaverScenes, r: SaverRun, p: SlotPixels?, failed: Boolean = false) {
        pixels = p
        val s = p?.let { SaverSlot(it.pixels, it.side) }
        e.setSlot(s, failed)
        r.slot = s
        r.slotFailed = failed
    }
}

private class SlotRead(val pixels: SlotPixels?, val why: String?, val same: Boolean = false)

private fun pixelsOf(b: KitImage): SlotPixels {
    val raster = Kit.host.raster
    val n = raster.width(b)
    val px = IntArray(n * n)
    raster.pixels(b, px, 0, 0, n, n)
    for (i in px.indices) px[i] = px[i] or OPAQUE
    return SlotPixels(px, n)
}

internal fun slotArt(bytes: ByteArray, side: Int): SlotPixels? {
    val raster = Kit.host.raster
    val bounds = raster.bounds(bytes)
    val m = min(bounds.w, bounds.h)
    if (m <= 0) return null
    val b = raster.decode(bytes, min(side, m)) ?: return null
    return pixelsOf(b).also { raster.free(b) }
}

internal fun phoneSlot(b: KitImage, side: Int): SlotPixels {
    val raster = Kit.host.raster
    val soft = raster.soft(b)
    val sq = raster.square(soft, min(side, min(raster.width(soft), raster.height(soft))))
    val s = pixelsOf(sq)
    if (sq !== b && sq !== soft) raster.free(sq)
    if (soft !== b) raster.free(soft)
    return s
}

private suspend fun readSlot(src: MusicSource, ref: ArtRef, side: Int, was: SlotPixels?): SlotRead {
    val bytes = src.viewed { it.art(ref, side) }
    if (bytes == null || bytes.isEmpty()) return SlotRead(null, null)
    val p = slotArt(bytes, side) ?: return SlotRead(null, UNDECODABLE)
    return SlotRead(p, null, p.same(was))
}

@Composable
internal fun SaverSlotFeed(
    e: SaverScenes,
    want: Boolean,
    track: Long?,
    ref: ArtRef?,
    generation: Long,
    phone: KitImage?,
    variant: Boolean,
    src: MusicSource?,
    log: (String) -> Unit,
    r: SaverRun,
) {
    val key: Any? = when {
        !want -> null
        variant -> phone
        else -> SlotKey(track, ref, generation)
    }
    val held = remember(e) { SlotHeld() }
    LaunchedEffect(e, r.up) {
        if (!r.up) held.thrown = null
    }
    LaunchedEffect(e, key) {
        val was = held.key
        held.key = key
        if (key == null && !r.up) held.thrown = null
        if (!(key is SlotKey && was is SlotKey && key.track == was.track && key.ref == was.ref)) held.set(e, r, null, key == null && held.failed(was))
        if (key == null) return@LaunchedEffect
        if (held.failed(key)) {
            held.set(e, r, null, failed = true)
            return@LaunchedEffect
        }
        val side = e.slotSide
        val s = src
        val old = held.pixels
        val at = Kit.host.elapsedMs()
        val read = try {
            withContext(Dispatchers.IO) {
                when {
                    key is KitImage -> try {
                        phoneSlot(key, side).let { SlotRead(it, null, it.same(old)) }
                    } catch (x: Throwable) {
                        if (!Host.sys.outOfMemory(x)) throw x
                        SlotRead(null, x.toString())
                    }
                    key is SlotKey && key.ref != null && s != null -> readSlot(s, key.ref, side, old)
                    else -> SlotRead(null, null)
                }
            }
        } catch (x: CancellationException) {
            throw x
        } catch (x: Exception) {
            SlotRead(null, x.toString())
        }
        val got = read.pixels
        val why = read.why
        when {
            got != null -> {
                if (!read.same) held.set(e, r, got)
                log("saver slot ${got.side} read in ${Kit.host.elapsedMs() - at} ms")
                r.poke()
            }
            why != null -> {
                log("saver slot ${(key as? SlotKey)?.track ?: "phone"} failed: $why")
                if (why == UNDECODABLE) held.undecodable = key else held.thrown = key
                held.set(e, r, null, failed = true)
            }
            else -> held.set(e, r, null)
        }
    }
}
