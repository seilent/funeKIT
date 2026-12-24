package net.seilent.funekit.kit.quickplay

import net.seilent.funekit.core.Digest
import net.seilent.funekit.core.Host
import net.seilent.funekit.core.longAt

enum class QpKind { Artist, Album, Song, Genre, Folder, Playlist, App }

data class QpItem(val kind: QpKind, val id: Long, val title: String, val art: Any?)

fun qpAppId(key: String): Long = Host.sys.digest(Digest.SHA1, key.encodeToByteArray()).longAt(0)

data class QpData(val playing: QpItem?, val pins: List<QpItem>, val history: List<QpItem>, val newest: List<QpItem>, val generation: Long = 0L, val paused: Boolean = false, val historyOn: Boolean = true) {
    companion object {
        val EMPTY = QpData(null, emptyList(), emptyList(), emptyList())
    }
}
