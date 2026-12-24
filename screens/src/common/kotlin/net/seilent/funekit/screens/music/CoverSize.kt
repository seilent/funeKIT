package net.seilent.funekit.screens.music

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.ImageBitmap
import net.seilent.funekit.api.ArtRef
import net.seilent.funekit.kit.art.ArtKey
import net.seilent.funekit.kit.art.HeldArt

internal class CoverSize {
    private var px = 0
    var was by mutableIntStateOf(0)
        private set

    fun take(to: Int) {
        if (to == px) return
        was = px
        px = to
    }

    fun key(art: Map<ArtKey, HeldArt?>, ref: ArtRef, px: Int): ArtKey {
        val k = ArtKey.Cover(ref, px)
        if (k in art) return k
        val old = if (was == 0) k else ArtKey.Cover(ref, was)
        return if (old in art) old else other(art, ref, px) ?: old
    }

    private fun other(art: Map<ArtKey, HeldArt?>, ref: ArtRef, px: Int): ArtKey? {
        if (ref !is ArtRef.Track) return null
        return art.entries.firstOrNull { (k, held) ->
            val r = (k as? ArtKey.Cover)?.takeIf { it.px == px }?.ref as? ArtRef.Track
            held != null && r != null && r.track == ref.track && r.stamp == ref.stamp
        }?.key
    }

    fun of(art: Map<ArtKey, HeldArt?>, ref: ArtRef, px: Int): ImageBitmap? = art[key(art, ref, px)]?.draw
}
