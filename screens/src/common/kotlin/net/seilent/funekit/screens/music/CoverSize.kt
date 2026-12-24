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
        return if (was == 0 || k in art) k else ArtKey.Cover(ref, was)
    }

    fun of(art: Map<ArtKey, HeldArt?>, ref: ArtRef, px: Int): ImageBitmap? = art[key(art, ref, px)]?.draw
}
