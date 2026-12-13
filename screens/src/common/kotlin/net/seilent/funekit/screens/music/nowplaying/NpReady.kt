package net.seilent.funekit.screens.music.nowplaying

import net.seilent.funekit.Kit
import net.seilent.funekit.api.ArtRef
import net.seilent.funekit.api.Library
import net.seilent.funekit.kit.art.ArtKey
import net.seilent.funekit.kit.art.KitImage

private const val REFS = 64

internal class NpScope(val library: Library, val generation: Long, val revision: Long) {
    override fun equals(other: Any?): Boolean = other is NpScope && other.library === library && other.generation == generation && other.revision == revision

    override fun hashCode(): Int = generation.hashCode()
}

internal class NpReady(maxBytes: Int) {
    private val images = Kit.host.raster.cache(maxBytes)
    private val refs = LinkedHashMap<ArtKey.Cover, Long>()
    private var scope: NpScope? = null

    init {
        Kit.host.onTrim(::clear)
    }

    private fun take(s: NpScope) {
        if (s == scope) return
        refs.clear()
        scope = s
    }

    fun ready(ref: ArtRef, side: Int, s: NpScope): Pair<Long, KitImage>? {
        take(s)
        val k = ArtKey.Cover(ref, side)
        val pic = refs.remove(k) ?: return null
        val img = images[ArtKey.Cover(pic, side)] ?: return null
        refs[k] = pic
        return pic to img
    }

    fun put(ref: ArtRef, side: Int, img: KitImage, pic: Long, s: NpScope): KitImage {
        take(s)
        val key = ArtKey.Cover(pic, side)
        val drawn = images[key] ?: img.also { images.put(key, it) }
        val k = ArtKey.Cover(ref, side)
        refs.remove(k)
        refs[k] = pic
        if (refs.size > REFS) bound()
        return drawn
    }

    fun drop(ref: ArtRef, side: Int, s: NpScope) {
        take(s)
        refs.remove(ArtKey.Cover(ref, side))
    }

    fun clear() {
        for (k in images.snapshot()) images.remove(k)
        refs.clear()
    }

    fun count(): Int = images.snapshot().size

    private fun bound() {
        val held = images.snapshot()
        refs.entries.removeAll { ArtKey.Cover(it.value, it.key.px) !in held }
        val eldest = refs.keys.iterator()
        while (refs.size > REFS) {
            eldest.next()
            eldest.remove()
        }
    }
}

internal val npReady by lazy { NpReady(Kit.host.art.maxBytes) }
