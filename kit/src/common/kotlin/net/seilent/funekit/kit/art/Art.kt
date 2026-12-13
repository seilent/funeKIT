package net.seilent.funekit.kit.art

import net.seilent.funekit.Kit

sealed interface ArtKey {
    data class Cover(val ref: Any, val px: Int) : ArtKey
    data class Icon(val key: String) : ArtKey
}

class Art(val maxBytes: Int) {
    private val cache = Kit.host.raster.cache(maxBytes)

    operator fun get(key: ArtKey): KitImage? = cache[key]

    fun put(key: ArtKey, img: KitImage) {
        cache.put(key, img)
    }

    fun remove(key: ArtKey) {
        cache.remove(key)
    }

    fun keys(): Set<ArtKey> = cache.snapshot()
}
