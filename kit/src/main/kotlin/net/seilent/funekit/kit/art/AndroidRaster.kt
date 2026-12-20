package net.seilent.funekit.kit.art

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.BitmapRegionDecoder
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import android.os.Build
import android.util.LruCache
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.unit.IntRect
import net.seilent.funekit.core.ArtBound
import java.io.IOException
import java.lang.ref.WeakReference
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.WeakHashMap
import java.util.zip.CRC32
import kotlin.math.min

private const val PIX_BYTES = 4
private const val CRC_SHIFT = 32
private const val SIDE_SHIFT = 16

object AndroidImages {
    private val lock = Any()
    private val made = WeakHashMap<Bitmap, WeakReference<KitImage>>()

    fun image(b: Bitmap): KitImage = synchronized(lock) {
        made[b]?.get() ?: KitImage(b).also { made[b] = WeakReference(it) }
    }

    fun bitmap(img: KitImage): Bitmap = img.native as Bitmap
}

private val KitImage.bitmap: Bitmap get() = AndroidImages.bitmap(this)

private fun Bitmap.image(): KitImage = AndroidImages.image(this)

internal class AndroidRaster : Raster {
    override fun decode(bytes: ByteArray, px: Int): KitImage? = decodeArt(bytes, px)?.image()

    override fun bounds(bytes: ByteArray): ImageBounds {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        return ImageBounds(bounds.outWidth, bounds.outHeight, bounds.outMimeType)
    }

    override fun decodeRegion(bytes: ByteArray, box: IntRect, sample: Int): KitImage? {
        @Suppress("DEPRECATION")
        val region = BitmapRegionDecoder.newInstance(bytes, 0, bytes.size, false)
        val opts = BitmapFactory.Options().apply { inSampleSize = sample }
        return try {
            region.decodeRegion(Rect(box.left, box.top, box.right, box.bottom), opts)
        } finally {
            region.recycle()
        }?.image()
    }

    override fun square(src: KitImage, px: Int): KitImage = squareArt(src.bitmap, px).image()

    override fun large(img: KitImage): KitImage? {
        val b = img.bitmap
        val config = configFor(Build.VERSION.SDK_INT, true)
        return if (b.config == config) img else b.copy(config, false)?.image()
    }

    override fun soft(img: KitImage): KitImage {
        val b = img.bitmap
        val hard = Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && b.config == Bitmap.Config.HARDWARE
        return if (hard) b.copy(Bitmap.Config.ARGB_8888, false).image() else img
    }

    override fun fromArgb(argb: IntArray, w: Int, h: Int): KitImage = Bitmap.createBitmap(argb, w, h, Bitmap.Config.ARGB_8888).image()

    override fun argb(w: Int, h: Int): KitImage = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).image()

    override fun writeRow(img: KitImage, row: IntArray, y: Int) {
        val b = img.bitmap
        b.setPixels(row, 0, b.width, 0, y, b.width, 1)
    }

    override fun scaleInto(src: KitImage, dst: KitImage) {
        val s = src.bitmap
        val d = dst.bitmap
        Canvas(d).drawBitmap(s, Rect(0, 0, s.width, s.height), Rect(0, 0, d.width, d.height), Paint(Paint.FILTER_BITMAP_FLAG))
    }

    override fun alpha8(w: Int, h: Int): KitImage = Bitmap.createBitmap(w, h, Bitmap.Config.ALPHA_8).image()

    override fun alpha8(bytes: ByteArray, w: Int, h: Int): KitImage {
        val b = Bitmap.createBitmap(w, h, Bitmap.Config.ALPHA_8)
        val rb = b.rowBytes
        val src = if (rb == w) bytes else ByteArray(rb * h).also { for (y in 0 until h) bytes.copyInto(it, y * rb, y * w, y * w + w) }
        b.copyPixelsFromBuffer(ByteBuffer.wrap(src))
        return b.image()
    }

    override fun alpha8Bytes(img: KitImage): ByteArray {
        val b = img.bitmap
        val buf = ByteArray(b.rowBytes * b.height)
        b.copyPixelsToBuffer(ByteBuffer.wrap(buf))
        return buf
    }

    override fun stride(img: KitImage): Int = img.bitmap.rowBytes

    override fun crop(src: KitImage, box: IntRect): KitImage = Bitmap.createBitmap(src.bitmap, box.left, box.top, box.width, box.height).image()

    override fun alpha8Copy(img: KitImage): KitImage = img.bitmap.copy(Bitmap.Config.ALPHA_8, false).image()

    override fun pixels(img: KitImage, out: IntArray, x: Int, y: Int, w: Int, h: Int) {
        img.bitmap.getPixels(out, 0, w, x, y, w, h)
    }

    override fun pic(img: KitImage): Long = picOf(img.bitmap)

    override fun bytes(img: KitImage): Int = img.bitmap.byteCount

    override fun width(img: KitImage): Int = img.bitmap.width

    override fun height(img: KitImage): Int = img.bitmap.height

    override fun compose(img: KitImage): ImageBitmap = img.bitmap.asImageBitmap()

    override fun freed(img: KitImage): Boolean = img.bitmap.isRecycled

    override fun free(img: KitImage) {
        img.bitmap.recycle()
    }

    override fun cache(maxBytes: Int): ImageCache = LruImages(maxBytes, this)
}

private class LruImages(maxBytes: Int, private val raster: Raster) : ImageCache {
    private val cache = object : LruCache<ArtKey, KitImage>(maxBytes) {
        override fun sizeOf(key: ArtKey, value: KitImage) = raster.bytes(value)
    }

    override fun get(key: ArtKey): KitImage? = cache.get(key)

    override fun put(key: ArtKey, img: KitImage) {
        cache.put(key, img)
    }

    override fun remove(key: ArtKey) {
        cache.remove(key)
    }

    override fun snapshot(): Set<ArtKey> = cache.snapshot().keys
}

private fun picOf(b: Bitmap): Long {
    val w = b.width
    val h = b.height
    val row = IntArray(w)
    val buf = ByteBuffer.allocate(w * PIX_BYTES).order(ByteOrder.LITTLE_ENDIAN)
    val ints = buf.asIntBuffer()
    val crc = CRC32()
    for (y in 0 until h) {
        b.getPixels(row, 0, w, 0, y, w, 1)
        ints.clear()
        ints.put(row)
        crc.update(buf.array())
    }
    return (crc.value shl CRC_SHIFT) or (w.toLong() shl SIDE_SHIFT) or h.toLong()
}

fun configFor(sdk: Int, large: Boolean): Bitmap.Config =
    if (large && sdk >= Build.VERSION_CODES.P && Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
        Bitmap.Config.HARDWARE
    } else {
        Bitmap.Config.ARGB_8888
    }

fun decodeArt(bytes: ByteArray, px: Int): Bitmap? {
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
    val w = bounds.outWidth
    val h = bounds.outHeight
    if (min(w, h) <= 0 || px <= 0) return null
    val mime = bounds.outMimeType
    val sample = sampleOf(w, h, px)
    val src = when {
        ArtBound.refused(w, h, mime, bytes) -> null
        ArtBound.pixels(w, h, sample) > ArtBound.most(px) && mime in ArtBound.REGIONS -> squareOf(bytes, w, h, sample)
        else -> BitmapFactory.decodeByteArray(bytes, 0, bytes.size, BitmapFactory.Options().apply { inSampleSize = sample })
    } ?: return null
    val out = squareArt(src, px)
    if (src !== out) src.recycle()
    return out
}

@Suppress("DEPRECATION")
private fun squareOf(bytes: ByteArray, w: Int, h: Int, sample: Int): Bitmap? {
    val c = min(w, h)
    val x0 = (w - c) shr 1
    val y0 = (h - c) shr 1
    val region = try {
        BitmapRegionDecoder.newInstance(bytes, 0, bytes.size, false)
    } catch (_: IOException) {
        return null
    }
    return try {
        region.decodeRegion(Rect(x0, y0, x0 + c, y0 + c), BitmapFactory.Options().apply { inSampleSize = sample })
    } finally {
        region.recycle()
    }
}

fun squareArt(src: Bitmap, px: Int): Bitmap {
    val c = min(src.width, src.height)
    val crop = Bitmap.createBitmap(src, (src.width - c) shr 1, (src.height - c) shr 1, c, c)
    val out = Bitmap.createScaledBitmap(crop, px, px, true)
    if (crop !== src && crop !== out) crop.recycle()
    return out
}
