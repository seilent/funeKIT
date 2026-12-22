package net.seilent.funekit.drive

import net.seilent.funekit.kit.touch.Hit
import net.seilent.funekit.kit.touch.idWord
import net.seilent.funekit.screens.music.PageId
import net.seilent.funekit.screens.host.screenId as kitScreenId

internal const val OWN = "own"
internal const val FREE = "free"
internal const val EDGE = "edge:"
internal const val BAND = "band:"
internal const val NONE = "none"
private const val PAGE = "page."
internal const val HIT_NONE = "hit none"

internal class TagScope(val page: String, val layers: Set<String>)

@Volatile
internal var tagScope = TagScope(OWN, emptySet())

fun screenId(page: PageId): String = kitScreenId(page) ?: PAGE + idWord(page::class.simpleName ?: UNKNOWN).lowercase()

internal fun hitId(h: Hit): String = h.part?.let { "${h.target}/$it" } ?: h.target

internal fun hitWord(h: Hit?, list: String?): String = if (h != null) "hit ${hitId(h)}" else "$FREE ${list ?: NONE}"

internal fun tagId(tag: String): String {
    val s = tagScope
    val l = tag.substringBefore('.')
    return when {
        l !in s.layers -> "${s.page}/$tag"
        l == tag -> "$OWN.$tag"
        else -> "$OWN.$l/" + tag.substringAfter('.').replace('.', '/')
    }
}
