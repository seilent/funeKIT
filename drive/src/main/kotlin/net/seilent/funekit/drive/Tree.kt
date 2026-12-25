package net.seilent.funekit.drive

import android.os.Process
import android.util.JsonWriter
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.node.RootForTest
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import net.seilent.funekit.kit.Menu
import net.seilent.funekit.kit.motion.OverKind
import net.seilent.funekit.kit.sheetItemId
import net.seilent.funekit.kit.touch.Arbiter
import net.seilent.funekit.kit.touch.Hit
import net.seilent.funekit.kit.touch.Target
import net.seilent.funekit.screens.AndroidScreens
import net.seilent.funekit.screens.host.MusicHost
import net.seilent.funekit.screens.host.MusicRead
import net.seilent.funekit.screens.host.describe
import androidx.core.graphics.Insets as SysInsets

internal const val PAGE_CHARS = 96 * 1024
private const val NODE_CHARS = 160
private const val SHEET_ITEM = "sheet/item/"
private const val NO_ROW = -1
private const val ART_BROWSE = "art.browse"
private const val PASTE_MAX = 512
internal const val SCROLL = "scroll"
internal const val SCROLL_END = "end"
internal const val SCROLL_START = "start"
internal const val SCROLL_FITS = "fits"

internal class Node(
    val id: String,
    val kind: String,
    val layer: Int,
    val rank: Int,
    val rect: Rect,
    var hit: Boolean,
    val modal: Boolean,
    val list: Boolean = false,
    val scroll: String? = null,
    val pass: Boolean = false,
    val under: List<String> = emptyList(),
    var drawn: Boolean = hit,
)

internal class SheetRead(
    val title: String,
    val items: List<String>,
    val mark: String?,
    val lines: List<DriveLine> = emptyList(),
    val values: List<String> = emptyList(),
    val focus: Int? = null,
    val valueBytes: List<Int> = emptyList(),
)

internal class Frame(root: View) {
    private val excluded = ArrayList<Rect>()
    val bounds: Rect
    private val bars: SysInsets
    val gestures: SysInsets
    private val mandatory: SysInsets
    private val ime: SysInsets
    val imeShown: Boolean

    init {
        val at = IntArray(2)
        root.getLocationOnScreen(at)
        bounds = Rect(at[0].toFloat(), at[1].toFloat(), (at[0] + root.width).toFloat(), (at[1] + root.height).toFloat())
        val w = ViewCompat.getRootWindowInsets(root)
        bars = w?.getInsets(WindowInsetsCompat.Type.systemBars()) ?: SysInsets.NONE
        gestures = w?.getInsets(WindowInsetsCompat.Type.systemGestures()) ?: SysInsets.NONE
        mandatory = w?.getInsets(WindowInsetsCompat.Type.mandatorySystemGestures()) ?: SysInsets.NONE
        ime = w?.getInsets(WindowInsetsCompat.Type.ime()) ?: SysInsets.NONE
        imeShown = w?.isVisible(WindowInsetsCompat.Type.ime()) == true
        exclusions(root)
    }

    private fun exclusions(v: View) {
        val at = IntArray(2)
        v.getLocationOnScreen(at)
        for (r in ViewCompat.getSystemGestureExclusionRects(v)) {
            excluded += Rect((at[0] + r.left).toFloat(), (at[1] + r.top).toFloat(), (at[0] + r.right).toFloat(), (at[1] + r.bottom).toFloat())
        }
        if (v is ViewGroup) for (i in 0 until v.childCount) exclusions(v.getChildAt(i))
    }

    private fun side(p: Offset, i: SysInsets): String? = when {
        p.x < bounds.left + i.left -> LEFT
        p.x >= bounds.right - i.right -> RIGHT
        p.y < bounds.top + i.top -> TOP
        p.y >= bounds.bottom - i.bottom -> BOTTOM
        else -> null
    }

    fun excluded(p: Offset): Boolean = excluded.any { it.contains(p) }

    fun mandatory(p: Offset): Boolean = side(p, mandatory) != null

    fun system(p: Offset): String? = side(p, mandatory) ?: side(p, gestures)?.takeIf { !excluded(p) }

    fun inIme(p: Offset): Boolean = imeShown && p.y >= bounds.bottom - ime.bottom

    fun inBars(p: Offset): Boolean = side(p, bars) != null

    fun check(p: Offset) {
        if (!bounds.contains(p)) throw Refusal(NOT_SHOWN)
        system(p)?.let { throw Refusal("$SYSTEM_GESTURE $it") }
        if (inIme(p)) throw Refusal(IME)
    }

    fun aimable(p: Offset): Boolean = bounds.contains(p) && system(p) == null && !inIme(p) && !inBars(p)

    companion object {
        const val LEFT = "left"
        const val RIGHT = "right"
        const val TOP = "top"
        const val BOTTOM = "bottom"
    }
}

@Suppress("UNCHECKED_CAST")
internal fun read(m: MusicHost<*>): MusicRead = (m as MusicHost<Any>).describe()

internal fun nodes(b: Bound): List<Node> {
    val out = ArrayList<Node>()
    val a = arbiterOf(b)
    val at = a?.rootOnScreen
    val over = b.host.hostOverlay()
    if (a != null && at != null) {
        val modal = a.modal
        for (t in a.targets()) out += Node(t.name, t.kind, t.layer, t.rank, t.rect.translate(at), t.hit, over || t.layer < modal)
        b.host.music?.let { m ->
            val r = read(m)
            for (p in r.np + r.volume + r.adjust) {
                val h = a.resolve(p.rect.center)
                out += Node(p.name, Target.PART, h?.layer ?: 0, h?.rank ?: 0, p.rect.translate(at), h?.let(::hitId) == p.name, over)
            }
        }
    }
    val kit = kitOver(b)
    val root = b.host.arbiter?.rootOnScreen
    if (kit != null && root != null) {
        b.host.music?.let { m ->
            for (p in read(m).volume) out += Node(p.name, Target.PART, 0, 0, p.rect.translate(root), false, false)
        }
    }
    val wins = ownCounts(b)
    val passes = b.host.passes()
    val own = b.own().mapNotNull { n -> n.rect?.let { Node(n.id, OWN, 0, 0, it, false, false, n.list, n.state[SCROLL], passing(n, passes), n.under) } }
    for (n in own) {
        n.hit = wins && kit == null && !n.pass && ownAt(own, n.rect.center)?.let { holds(n, it) } == true
        n.drawn = n.hit || n.pass && wins && kit == null && ownAt(own, n.rect.center, true)?.let { holds(n, it) } == true
        out += n
    }
    return out
}

internal fun ownAt(ns: List<Node>, p: Offset, all: Boolean = false): Node? = ns.lastOrNull { it.kind == OWN && (all || !it.pass) && it.rect.contains(p) }

internal fun passing(n: DriveNode, p: Set<String>): Boolean = n.tag in p || n.layer in p

internal fun ownCounts(b: Bound): Boolean = arbiterOf(b) == null || b.host.hostOverlay()

internal fun kitOver(b: Bound): String? = b.host.stack?.overlay?.kind?.name?.lowercase()?.takeIf { b.host.ownTop() && !b.host.hostOverlay() }

internal fun hitOf(id: String): Hit = Hit(id, NO_ROW, null, 0, 0)

internal fun holds(n: Node, top: Node): Boolean = top.id == n.id || n.id in top.under

internal fun shown(f: Frame, ns: List<Node>, id: String): Boolean =
    ns.any { it.id == id && it.drawn && !it.modal && it.rect.intersect(f.bounds).let { r -> !r.isEmpty && f.aimable(r.center) } }

internal fun marks(b: Bound): List<Pair<String, Rect>> = nodes(b).map { it.id to it.rect }

internal fun menuShown(b: Bound): Menu? {
    val menu = b.host.menu ?: return null
    val form = b.host.music?.menuOpen ?: return null
    return menu.takeIf { it.form == form }
}

internal fun sheetOf(b: Bound): SheetRead? {
    b.host.sheet()?.let { s -> return if (s.shown) SheetRead(s.kind.ifEmpty { s.title }, s.items, null, s.lines, s.values, s.focus.takeIf { it >= 0 }) else null }
    val m = menuShown(b) ?: return null
    val keys = m.items.indices.map { sheetItemId(m, it).removePrefix(SHEET_ITEM) }
    val lines = when {
        m.status.isNotEmpty() && m.items.isEmpty() -> listOf(DriveLine(m.status, false))
        m.readLead -> (0 until m.lead).map { DriveLine(m.items[it], m.mixedAt(it)) }
        else -> emptyList()
    }
    val bytes = m.items.indices.map { m.values.getOrElse(it) { "" }.encodeToByteArray().size }
    val focus = m.focus.row.takeIf { !m.readOnly && it in m.items.indices }
    return SheetRead(m.kind.ifEmpty { m.title }, keys, keys.getOrNull(m.mark), lines, focus = focus, valueBytes = bytes)
}

internal fun <T> paged(items: List<T>, size: (T) -> Int): List<List<T>> {
    val out = ArrayList<List<T>>()
    var cur = ArrayList<T>()
    var n = 0
    for (x in items) {
        val s = size(x)
        if (cur.isNotEmpty() && n + s > PAGE_CHARS) {
            out += cur
            cur = ArrayList()
            n = 0
        }
        cur += x
        n += s
    }
    out += cur
    return out
}

internal fun JsonWriter.rect(r: Rect) {
    beginArray()
    value(r.left.toDouble())
    value(r.top.toDouble())
    value(r.right.toDouble())
    value(r.bottom.toDouble())
    endArray()
}

private fun JsonWriter.band(side: String, armed: Boolean, r: Rect) {
    name(side)
    beginObject()
    name("armed").value(armed)
    name("rect")
    rect(r)
    endObject()
}

internal fun pageOf(words: String): Int = words.trim().ifEmpty { "0" }.toIntOrNull()?.takeIf { it >= 0 } ?: throw Refusal("$UNKNOWN $words")

internal fun tree(c: Call, b: Bound, words: String): String {
    val page = pageOf(words)
    val all = paged(nodes(b)) { NODE_CHARS + it.id.length }
    val nodes = all.getOrNull(page) ?: throw Refusal("$UNKNOWN page $page")
    return json {
        epoch(c)
        name("page").value(page)
        name("pages").value(all.size)
        name("nodes")
        beginArray()
        for (n in nodes) {
            beginObject()
            name("id").value(n.id)
            name("kind").value(n.kind)
            name("layer").value(n.layer)
            name("rank").value(n.rank)
            name("rect")
            rect(n.rect)
            name("hit").value(n.hit)
            name("modal").value(n.modal)
            endObject()
        }
        endArray()
    }
}

internal fun describeReply(c: Call, b: Bound): String {
    val h = b.host
    val m = h.music?.let(::read)
    val home = h.home?.describe()
    val sheet = sheetOf(b)
    val toast = h.toast().ifEmpty { m?.toast.orEmpty() }
    return json {
        epoch(c)
        name("screen").value(h.screen(h.stack?.top))
        name("page").value(m?.page)
        name("pivot").value(m?.pivot)
        name("rows")
        beginArray()
        for (r in m?.rows.orEmpty()) {
            beginObject()
            name("id").value(r.id)
            name("text").value(r.text)
            name("sub").value(r.sub)
            name("value").value(r.value)
            name("kind").value(r.kind)
            name("focused").value(r.focused)
            name("lit").value(r.lit)
            name("dimmed").value(r.dimmed)
            endObject()
        }
        endArray()
        name("npHasTrack").value(m?.npHasTrack == true)
        name("npTrack").value(m?.npTrack)
        name("npLyrics").value(m?.npLyrics)
        name("npArt").value(m?.npArt)
        name("saverGround").value(m?.saverGround)
        name("saverScene").value(m?.saverScene)
        name("saverStage").value(m?.saverStage)
        name("saverSlotWant").value(m?.saverSlotWant == true)
        name("saverSlot").value(m?.saverSlot == true)
        name("saverSceneAt").value(m?.saverSceneAt)
        name("saverSceneMs").value(m?.saverSceneMs)
        name("saverPin").value(m?.saverPin)
        name("saverTook").value(m?.saverTook)
        name("focusRow").value(m?.focusRow)
        name("focusCell").value(m?.focusCell)
        name("focusRing").value(m?.focusRing)
        name("jumpFocus").value(m?.jumpFocus)
        name("npRing").value(m?.npRing)
        name("npTitleFocus").value(m?.npTitleFocus == true)
        name("npKnob").value(m?.npKnob == true)
        name("npRings")
        beginArray()
        for (r in m?.npRings.orEmpty()) {
            beginObject()
            name("id").value(r.id)
            name("glyph").value(r.glyph)
            name("lit").value(r.lit)
            endObject()
        }
        endArray()
        name("npPlace").value(m?.npPlace)
        name("npLeft").value(m?.npLeft)
        name("npRight").value(m?.npRight)
        name("hostFocus").value(h.hostFocus())
        name("bands")
        val ab = arbiterOf(b)
        val bands = ab?.bands()
        val abOn = ab?.rootOnScreen
        if (bands == null || abOn == null) {
            nullValue()
        } else {
            beginObject()
            band("left", bands.edges, bands.left.translate(abOn))
            band("right", bands.edges, bands.right.translate(abOn))
            band("bottom", bands.bottom, bands.floor.translate(abOn))
            endObject()
        }
        name("npReady").value(m?.npReady)
        name("npIdle").value(m?.npIdle)
        name("npIdleAt").value(m?.npIdleAt)
        val on = h.arbiter?.rootOnScreen
        name("npStatus")
        val status = m?.npStatus
        if (status == null || on == null) nullValue() else rect(status.translate(on))
        fun onY(y: Int?): Double? = if (y == null || on == null) null else (y + on.y).toDouble()
        name("npArtistY").value(onY(m?.npArtistY))
        name("npAlbumY").value(onY(m?.npAlbumY))
        name("npFromY").value(onY(m?.npFromY))
        name("volumeRest").value(m?.volumeRest == true)
        name("volumeLines")
        val lines = m?.volumeLines
        if (lines == null || on == null) {
            nullValue()
        } else {
            beginObject()
            name("at").value(lines.at)
            name("rest").value(lines.rest)
            name("clip")
            rect(lines.clip.translate(on))
            name("lines")
            beginArray()
            for (l in lines.lines) {
                beginObject()
                name("name").value(l.name)
                name("x").value((l.x + on.x).toDouble())
                name("dx").value(l.dx)
                name("base").value((l.base + on.y).toDouble())
                name("size").value(l.size)
                name("ink")
                l.ink?.let { rect(it.translate(on)) } ?: nullValue()
                name("alpha").value(l.alpha.toDouble())
                endObject()
            }
            endArray()
            endObject()
        }
        name("volumeSeek").value(m?.volumeSeek == true)
        name("volumeLevel").value(m?.volumeLevel)
        name("volumeLeft").value(m?.volumeLeft)
        name("volumeRight").value(m?.volumeRight)
        name("overlay").value(m?.overlay)
        name("searchOpen").value(m?.searchOpen == true)
        name("player").value(m?.player)
        name("library").value(m?.library)
        name("sheet")
        if (sheet == null) {
            nullValue()
        } else {
            beginObject()
            name("title").value(sheet.title)
            name("items")
            beginArray()
            for (i in sheet.items) value(i)
            endArray()
            name("mark").value(sheet.mark)
            name("lines")
            beginArray()
            for (l in sheet.lines) {
                beginObject()
                name("text").value(l.text)
                name("mixed").value(l.mixed)
                name("value").value(l.value)
                endObject()
            }
            endArray()
            name("values")
            beginArray()
            for (v in sheet.values) value(v)
            endArray()
            name("valueBytes")
            beginArray()
            for (n in sheet.valueBytes) value(n)
            endArray()
            name("focus")
            sheet.focus?.let { value(it) } ?: nullValue()
            endObject()
        }
        name("toast")
        beginArray()
        for (t in toast) value(t)
        endArray()
        name("toastTrack").value(m?.toastTrack == true)
        name("home")
        if (home == null) {
            nullValue()
        } else {
            beginObject()
            name("front").value(home.front)
            name("tile").value(home.tile)
            name("keyFocus").value(home.keyFocus)
            name("items")
            beginArray()
            for (r in home.items) {
                beginObject()
                name("id").value(r.id)
                name("focused").value(r.focused)
                name("lit").value(r.lit)
                endObject()
            }
            endArray()
            endObject()
        }
        name("own")
        beginArray()
        for (n in b.own()) {
            beginObject()
            name("id").value(n.id)
            name("text").value(n.text)
            name("value").value(n.value)
            name("state")
            beginObject()
            for ((k, v) in n.state) name(k).value(v)
            endObject()
            name("rect")
            n.rect?.let { rect(it) } ?: nullValue()
            endObject()
        }
        endArray()
    }
}

private fun browsing(b: Bound): Boolean {
    if (!calm(b, null) || b.host.stack?.taken != false || b.host.hostOverlay()) return false
    val m = b.host.music?.let(::read) ?: return false
    return m.page == ART_BROWSE && m.searchOpen && !m.saverTakes
}

private fun hiddenFocus(n: SemanticsNode): Boolean =
    n.config.getOrNull(SemanticsProperties.Focused) == true && n.config.contains(SemanticsProperties.HideFromAccessibility) || n.children.any(::hiddenFocus)

private fun editor(b: Bound): View? =
    b.window.root?.findFocus()?.takeIf { it is RootForTest && it.onCheckIsTextEditor() && hiddenFocus(it.semanticsOwner.unmergedRootSemanticsNode) }

internal fun paste(c: Call, b: Bound, text: String): String {
    if (text.length !in 1..PASTE_MAX) throw Refusal(BAD_BOUND)
    if (text.any { it !in ' '..'~' }) throw Refusal("refused $PASTE")
    val view = if (browsing(b) && b.window.root?.hasWindowFocus() == true) editor(b) else null
    val link = view?.onCreateInputConnection(EditorInfo()) ?: throw Refusal("refused $NOT_FOCUSED")
    val took = link.commitText(text, 1)
    return json {
        epoch(c)
        name("length").value(text.length)
        name("took").value(took)
    }
}

internal fun typing(c: Call, b: Bound): String = json {
    val browse = browsing(b)
    epoch(c)
    name("entry").value(browse || b.host.stack?.overlay?.let { it.kind == OverKind.Keyboard && !it.closing } == true)
    name("field").value(if (browse) editor(b) != null else AndroidScreens.typing)
    name("window").value(b.window.root?.hasWindowFocus() == true)
}

internal fun keysReply(c: Call, b: Bound): String {
    val listed = b.host.keys().sortedBy { it.name }
    val window = b.window.root?.hasWindowFocus() == true
    val saver = b.host.music?.let(::read)?.saverTakes == true
    val open = !away(b) && window
    return json {
        epoch(c)
        name("keys")
        beginArray()
        if (open) for (k in listed) if ((!k.saver || saver) && b.host.admits(k)) value(k.name)
        endArray()
        name("listed")
        beginArray()
        for (k in listed) value(k.name)
        endArray()
        name("window").value(window)
        name("saver").value(saver)
        name("longPress").value(ViewConfiguration.getLongPressTimeout())
        name("hostUid").value(Process.myUid())
    }
}

internal fun arbiterOf(b: Bound): Arbiter? = b.host.arbiter?.takeIf { !b.host.ownTop() && it.rootOnScreen != null }
