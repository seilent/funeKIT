package net.seilent.funekit.screens.settings

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameMillis
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalTextToolbar
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.Density
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import net.seilent.funekit.Role
import net.seilent.funekit.Roles
import net.seilent.funekit.Scale
import net.seilent.funekit.core.roundHalfUp
import net.seilent.funekit.gen.Tok
import net.seilent.funekit.kit.Band
import net.seilent.funekit.kit.Chrome
import net.seilent.funekit.kit.Covers
import net.seilent.funekit.kit.Edges
import net.seilent.funekit.kit.Ink
import net.seilent.funekit.kit.PageChrome
import net.seilent.funekit.kit.PressSlots
import net.seilent.funekit.kit.Rows
import net.seilent.funekit.kit.ThumbFade
import net.seilent.funekit.kit.Word
import net.seilent.funekit.kit.chromeOf
import net.seilent.funekit.kit.fieldLine
import net.seilent.funekit.kit.pageGround
import net.seilent.funekit.kit.pen64
import net.seilent.funekit.kit.penPx
import net.seilent.funekit.kit.pxAt
import net.seilent.funekit.kit.pxSize
import net.seilent.funekit.kit.rememberLook
import net.seilent.funekit.kit.rolePx
import net.seilent.funekit.kit.roleStyle
import net.seilent.funekit.kit.tileGlowOf
import net.seilent.funekit.kit.stack.DrawRecord
import net.seilent.funekit.kit.stack.PageKind
import net.seilent.funekit.kit.stack.PageLayer
import net.seilent.funekit.kit.stack.PagePaint
import net.seilent.funekit.kit.stack.clipped
import net.seilent.funekit.kit.stack.shifted
import net.seilent.funekit.kit.touch.Arbiter
import net.seilent.funekit.kit.touch.FuneList
import net.seilent.funekit.kit.touch.Kind
import net.seilent.funekit.kit.touch.ListTouch
import net.seilent.funekit.kit.touch.Tap
import net.seilent.funekit.kit.touch.rememberCoast
import net.seilent.funekit.kit.touch.tapTarget
import net.seilent.funekit.kit.word
import net.seilent.funekit.px
import net.seilent.funekit.screens.music.PageId
import net.seilent.funekit.screens.host.pagePivotId
import net.seilent.funekit.screens.music.PageModel
import net.seilent.funekit.screens.music.hub.GridCell
import net.seilent.funekit.screens.music.hub.GridInk
import net.seilent.funekit.screens.music.hub.HubGrid
import net.seilent.funekit.screens.music.hub.TileLights
import net.seilent.funekit.screens.music.hub.glowing
import net.seilent.funekit.screens.music.hub.gridCell
import net.seilent.funekit.screens.music.hub.gridInk
import net.seilent.funekit.screens.music.hub.statusLine
import net.seilent.funekit.screens.music.hub.tileLights
import net.seilent.funekit.screens.music.search.SEARCH_HINT
import net.seilent.funekit.screens.music.search.SearchField
import net.seilent.funekit.screens.music.search.SearchQuery
import net.seilent.funekit.screens.music.search.imeBand
import net.seilent.funekit.screens.music.search.rememberIme
import net.seilent.funekit.screens.music.search.rememberImeBand
import net.seilent.funekit.screens.music.search.searchBytes
import net.seilent.funekit.screens.music.search.searchView
import kotlin.math.max
import kotlin.math.min

const val LOADING = "loading"
const val NO_IMAGES = "no photos"
private const val HEAD_BASELINE = 35f
private const val TILE_DROP = 5f
private const val HIDDEN = -1
private const val LINK_BYTES = 4096

class PickTile(val section: String, val caption: String, val image: ImageBitmap?)

class BrowseView(
    val sections: List<String> = emptyList(),
    val tiles: List<PickTile> = emptyList(),
    val lines: Map<String, String> = emptyMap(),
    val ended: Boolean = false,
)

data class ArtBrowseId(val header: String) : PageId

class ArtBrowseScreen(val entry: Long, val id: ArtBrowseId, val view: StateFlow<BrowseView>, val tap: (Int) -> Unit, val search: (String) -> Unit)

sealed interface BrowseItem {
    val key: String

    data class Head(val section: String) : BrowseItem {
        override val key: String get() = "h:$section"
    }

    data class Gap(val section: String) : BrowseItem {
        override val key: String get() = "g:$section"
    }

    data class Tiles(val section: String, val tiles: List<Int>) : BrowseItem {
        override val key: String get() = "t:$section:${tiles.first()}"
    }

    data class Line(val section: String, val text: String) : BrowseItem {
        override val key: String get() = "l:$section"
    }
}

fun browseItems(v: BrowseView, cols: Int): List<BrowseItem> = buildList {
    for (section in v.sections) {
        val tiles = v.tiles.indices.filter { v.tiles[it].section == section }
        val line = v.lines[section]?.takeIf { tiles.isEmpty() }
        if (tiles.isEmpty() && line == null) continue
        if (isNotEmpty()) add(BrowseItem.Gap(section))
        add(BrowseItem.Head(section))
        for (row in tiles.chunked(cols)) add(BrowseItem.Tiles(section, row))
        if (line != null) add(BrowseItem.Line(section, line))
    }
    if (!v.ended && isNotEmpty()) add(BrowseItem.Line("", LOADING))
}

fun browseLine(v: BrowseView, items: List<BrowseItem>): String? = when {
    items.any { it is BrowseItem.Tiles } -> null
    !v.ended -> LOADING
    else -> v.sections.firstNotNullOfOrNull { v.lines[it] } ?: NO_IMAGES
}

private val LINK = Regex("https?://[^\\s\"<>、。，（）「」『』【】“”‘’]+", RegexOption.IGNORE_CASE)
private const val LINK_ENDS = ".,;:!?'！？："
private val LINK_PAIRS = mapOf(')' to '(', ']' to '[')

private fun loose(s: String): Boolean {
    val c = s.last()
    val open = LINK_PAIRS[c] ?: return c in LINK_ENDS
    return s.count { it == c } > s.count { it == open }
}

internal fun linkIn(t: String): String? {
    var s = LINK.find(t)?.value ?: return null
    if (s.length == t.length) return s
    while (loose(s)) s = s.dropLast(1)
    return s.takeIf { !it.endsWith("://") }
}

class ArtBrowseModel(entry: Long, page: ArtBrowseId) : PageModel(entry, page) {
    val id: ArtBrowseId = page
    val fade = ThumbFade()
    val list = LazyListState()
    val press = PressSlots()
    val query = SearchQuery(page.header)
    val wake = Channel<Unit>(Channel.CONFLATED)
    var view by mutableStateOf(BrowseView())
        internal set
    var committed by mutableStateOf(page.header)
        private set
    var focus by mutableIntStateOf(-1)
        private set
    internal var engaged = false
    private var opened = ""
    internal var touch: ListTouch? = null

    override val lists: List<ListTouch> get() = listOfNotNull(touch)
    internal val drawn: Int get() = list.firstVisibleItemScrollOffset + roundHalfUp(touch?.over ?: 0f)

    fun poke() {
        wake.trySend(Unit)
    }

    fun shownQuery(): String = query.text

    fun openField() {
        if (query.open) return query.show()
        opened = query.text
        query.openField(opened)
    }

    fun typed(t: String) {
        query.text = t
        query.fresh = false
    }

    internal fun paste(clip: String) {
        val t = clip.lines().joinToString(" ").trim()
        val adds = query.open && !query.fresh && linkIn(t) == null
        val text = if (adds) query.text + t else t
        if (t.isEmpty() || searchBytes(text) > LINK_BYTES) return
        if (!adds) opened = ""
        query.openField(text)
        query.fresh = false
    }

    fun blur() {
        if (!query.open) return
        query.ended()
        query.shut(query.text)
    }

    fun done(): String? {
        query.ended()
        val t = query.text.trim()
        val link = linkIn(t.removePrefix(opened.trim()).trim()) ?: linkIn(t)
        if (link != null) {
            query.shut(committed)
            return link
        }
        if (t.isEmpty()) return null
        query.shut(t)
        committed = t
        focus = -1
        engaged = false
        list.requestScrollToItem(0)
        return t
    }

    fun tapped(k: Int) {
        focus = k
    }
}

class ArtBrowseDraw(
    val s: Scale,
    val chrome: Chrome,
    val accent: Color,
    val grid: HubGrid,
    private val headOf: (String) -> Word,
    private val lineOf: (String) -> Word,
    private val fieldOf: (String) -> Word,
    private val inkOf: (String, Int) -> GridInk,
) {
    private val sp = s.stdPpu
    val top: Int = px(s.board.page_contentTop, s.ppu)
    val bottom: Int = px(s.stdContentBottom, sp)
    val view: Int = max(0, bottom - top)
    val x: Float = penPx(pen64(Tok.hubEdge, s.ppu))
    val headBase: Float = px(HEAD_BASELINE, sp).toFloat()
    val lineBase: Float = px(Tok.qpHintDrop, sp).toFloat()
    val fieldBase: Float = px(s.board.page_pivotBaseline, s.ppu).toFloat()
    val field: Edges = Edges(0, px(s.board.pivotTop, s.ppu), s.widthPx, px(s.board.pivotBottom, s.ppu))
    internal val fieldX: Int = px(Tok.hubEdge, s.ppu)
    internal val fieldEnd: Int = Rows.right(s)
    internal val fieldPx: Int = rolePx(Roles.listPrimary, s)
    internal val hint: Word by lazy { fieldOf(SEARCH_HINT) }
    private val headH: Int = px(HEAD_BASELINE + TILE_DROP, sp)
    private val gapH: Int = px(Tok.qpSectionGap - HEAD_BASELINE, sp) - (grid.pitch - grid.cellH)
    private val lineH: Int = px(Tok.rowHeight, sp)
    private val heads = HashMap<String, Word>()
    private val lines = HashMap<String, Word>()
    private val inks = HashMap<Pair<String, Int>, GridInk>()
    private var typed: Pair<String, Word> = "" to Word.none

    fun height(i: BrowseItem): Int = when (i) {
        is BrowseItem.Head -> headH
        is BrowseItem.Gap -> gapH
        is BrowseItem.Tiles -> grid.pitch
        is BrowseItem.Line -> lineH
    }

    fun hit(c: Int): Edges = Edges(grid.x(c), 0, grid.x(c) + grid.tile, grid.cellH)

    fun head(t: String): Word = heads.getOrPut(t) { headOf(t) }

    fun line(t: String): Word = lines.getOrPut(t) { lineOf(t) }

    fun ink(caption: String, c: Int): GridInk = inks.getOrPut(caption to c) { inkOf(caption, c) }

    fun field(t: String): Word {
        if (typed.first != t) typed = t to fieldOf(t)
        return typed.second
    }

    internal fun glowsAt(m: ArtBrowseModel, now: Long, top: Int, name: String, off: Int = m.list.firstVisibleItemScrollOffset): TileLights? {
        if (!m.press.glowing(now)) return null
        val v = m.view
        val items = browseItems(v, grid.cols)
        if (browseLine(v, items) != null) return null
        val first = min(m.list.firstVisibleItemIndex, items.size)
        var i = max(0, first - 1)
        var y = top - off - (if (i < first) height(items[i]) else 0)
        val l = TileLights()
        while (i < items.size && y < top + view) {
            val item = items[i]
            if (item is BrowseItem.Tiles) {
                for ((c, k) in item.tiles.withIndex()) {
                    val t = v.tiles.getOrNull(k) ?: continue
                    val tile = grid.tileAt(c, y)
                    if (t.image != null) l.holes += tile
                    val level = if (m.press.ring(k, now) > 0f) m.press.lit(k, now) else 0f
                    if (level > 0f) l.add(tileGlowOf(tile, false, level, s), "$name.item$i.tile$k.glow", top)
                }
            }
            y += height(item)
            i++
        }
        return l.takeIf { it.glows.isNotEmpty() }
    }
}

fun artBrowseDraw(s: Scale, measurer: TextMeasurer, fonts: FontFamily.Resolver, density: Density, covers: Covers?, accent: Color, accentOff: Boolean, header: String): ArtBrowseDraw {
    fun measure(r: Role): (String) -> Word {
        val style = roleStyle(r, s, density, Ink.white)
        return { t -> measurer.word(t, r, style, fonts, density, covers, s.board.fontHanMinPx) }
    }
    val g = HubGrid(s)
    val chrome = chromeOf(measurer, fonts, s, density, header, emptyList(), covers)
    return ArtBrowseDraw(s, chrome, accent, g, measure(Roles.quickplayHeader), measure(Roles.quickplayHint), measure(Roles.listPrimary)) { caption, c ->
        gridInk(measurer, fonts, g, GridCell(-1, caption, "", null, false), c, density, accentOff, covers)
    }
}

fun DrawScope.browseItem(d: ArtBrowseDraw, m: ArtBrowseModel, v: BrowseView, item: BrowseItem, now: Long, rec: DrawRecord?, name: String) {
    when (item) {
        is BrowseItem.Head -> {
            val w = d.head(item.section)
            word(w, d.x, d.headBase, Ink.white, Roles.quickplayHeader.alpha)
            rec?.word("$name.head", w, d.x, d.headBase, Roles.quickplayHeader.alpha)
        }
        is BrowseItem.Line -> {
            val w = d.line(item.text)
            word(w, d.x, d.lineBase, Ink.white, Roles.quickplayHint.alpha)
            rec?.word("$name.line", w, d.x, d.lineBase, Roles.quickplayHint.alpha)
        }
        is BrowseItem.Tiles -> item.tiles.forEachIndexed { c, k ->
            val t = v.tiles.getOrNull(k) ?: return@forEachIndexed
            gridCell(d.grid, c, d.ink(t.caption, c), m.focus == k, t.image, false, d.accent, rec, "$name.tile$k")
        }
        is BrowseItem.Gap -> Unit
    }
}

fun DrawScope.browseContent(d: ArtBrowseDraw, m: ArtBrowseModel, now: Long, rec: DrawRecord? = null, name: String = "") {
    val v = m.view
    val items = browseItems(v, d.grid.cols)
    val line = browseLine(v, items)
    if (line != null) {
        statusLine(d.s, d.line(line), rec, "$name.state")
        return
    }
    clipped(rec, 0f, d.top.toFloat(), size.width, d.bottom.toFloat()) {
        var y = d.top - m.drawn
        for (i in m.list.firstVisibleItemIndex until items.size) {
            if (y >= d.bottom) break
            val item = items[i]
            shifted(rec, 0f, y.toFloat()) { browseItem(d, m, v, item, now, rec, "$name.item$i") }
            y += d.height(item)
        }
    }
    d.glowsAt(m, now, d.top, name, m.drawn)?.let { tileLights(it, d.bottom, d.s, rec) }
}

fun DrawScope.browseField(d: ArtBrowseDraw, text: String, open: Boolean, rec: DrawRecord? = null, name: String = "") {
    val t = d.field(text)
    if (open) return fieldLine(t, d.hint, d.fieldX, d.fieldX, d.fieldEnd, 0, d.top, d.fieldBase, d.fieldPx, d.accent, d.s.ppu, rec, "$name.field")
    val w = if (text.isEmpty()) d.hint else t
    val alpha = if (text.isEmpty()) Tok.alpha_low else Roles.listPrimary.alpha
    clipped(rec, 0f, 0f, d.fieldEnd.toFloat(), d.top.toFloat()) {
        word(w, d.x, d.fieldBase, Ink.white, alpha)
        rec?.word("$name.field", w, d.x, d.fieldBase, alpha)
    }
}

class ArtBrowsePaint(
    private val d: ArtBrowseDraw,
    private val m: ArtBrowseModel,
    override val item: Int,
    private val bands: List<Band>,
) : PagePaint {
    override val chrome: Chrome = d.chrome
    override val header: Word = d.chrome.header
    override val grounded: Boolean = true
    override val kind: PageKind = PageKind.Plain
    override val top: Int = d.top
    override val bottom: Int = d.bottom
    override val count: Int = 1
    override val above: Int = d.top - d.field.y0

    override fun rowY(i: Int): Int = if (i == 0) top else bottom

    override fun DrawScope.ground(leave: Float, arrive: Float) = pageGround(bands, d.accent, leave, arrive)

    override fun DrawScope.row(i: Int, y: Int, now: Long, rec: DrawRecord?, name: String) {
        if (i != 0) return
        shifted(rec, 0f, (y - d.top).toFloat()) {
            browseContent(d, m, now, rec, "$name.row0")
            browseField(d, m.shownQuery(), m.query.open, rec, "$name.row0")
        }
    }
}

@Composable
fun ArtBrowseLayer(
    m: ArtBrowseModel,
    draw: ArtBrowseDraw,
    view: BrowseView,
    a: Arbiter,
    bands: List<Band>,
    now: () -> Long,
    live: Boolean,
    visible: Boolean,
    frozen: Boolean,
    onBack: () -> Unit,
    onTap: (Int) -> Unit,
    onSearch: (String) -> Unit,
    leavesLit: () -> Boolean = { false },
    snap: Int = 0,
) {
    val s = draw.s
    val scope = rememberCoroutineScope()
    val coast = rememberCoast(Kind.List, s)
    val t = remember(m, s.touchPpu, s.stdPpu, s.ppu, coast) { ListTouch(Kind.List, m.list, s, scope, coast = coast) }
    DisposableEffect(t) { onDispose { t.stop() } }
    val rows = remember(view, draw.grid.cols) { browseItems(view, draw.grid.cols) }
    val line = browseLine(view, rows)
    val heads = rows.count { it is BrowseItem.Head }
    var frame by remember { mutableLongStateOf(now()) }
    SideEffect {
        m.view = view
        m.touch = t
        t.onScroll = {
            m.engaged = true
            if (t.dragging) m.blur()
        }
    }
    DisposableEffect(m) { onDispose { m.touch = null } }
    LaunchedEffect(m, live) { if (!live) m.blur() }
    LaunchedEffect(m, heads) { if (!m.engaged) m.list.requestScrollToItem(0) }
    LaunchedEffect(m) {
        while (true) {
            withFrameMillis { at ->
                frame = at
                m.press.look(at)
            }
            if (m.press.stale(frame)) continue
            m.wake.receive()
        }
    }
    val layer = if (live) 0 else HIDDEN
    fun tileTap(k: Int): Tap = Tap(
        onPress = {
            if (live) {
                m.engaged = true
                m.press.down(k, now())
            }
            m.poke()
        },
        onCancel = {
            m.press.cancel(now())
            m.poke()
        },
        onTap = {
            if (live) {
                m.press.tap(now())
                m.tapped(k)
                m.blur()
                onTap(k)
            }
            m.poke()
        },
        onCut = {
            m.press.drop()
            m.poke()
        },
    )
    val bar = LocalTextToolbar.current
    @Suppress("DEPRECATION")
    val board = LocalClipboardManager.current
    val spot = remember { arrayOf(Rect.Zero) }
    LaunchedEffect(bar, m, live) {
        try {
            snapshotFlow { Triple(m.query.open, m.query.text, t.pressed) }.collect { bar.hide() }
        } finally {
            bar.hide()
        }
    }
    fun offer(): Boolean {
        val on = live && board.hasText()
        if (on) bar.showMenu(spot[0], null, { board.getText()?.let { m.paste(it.text) } }, null, null)
        return on
    }
    val fieldTap = Tap(
        onPress = {},
        onCancel = {},
        onTap = {
            if (live) {
                if (m.query.open) offer()
                m.openField()
            }
        },
        onLong = ::offer,
    )
    val ime = rememberIme()
    val band = rememberImeBand(ime)
    var listH by remember(m, draw) { mutableIntStateOf(band.view(draw.top, draw.bottom, s.heightPx)) }
    LaunchedEffect(t, band, draw) {
        snapshotFlow { band.top(s.heightPx) }.collect { top ->
            snapshotFlow { t.pressed }.first { !it }
            listH = searchView(draw.top, draw.bottom, top)
        }
    }
    PageLayer(visible, frozen, Modifier.pxSize(s.widthPx, s.heightPx), drop = s.headerDrop) { covered ->
        Canvas(Modifier.pxSize(s.widthPx, s.heightPx)) { pageGround(bands, draw.accent) }
        Box(Modifier.pxSize(s.widthPx, s.heightPx).imeBand(band))
        if (line != null) {
            Canvas(Modifier.pxSize(s.widthPx, s.heightPx)) { statusLine(s, draw.line(line), null, "") }
        } else {
            Column {
                Box(Modifier.pxSize(s.widthPx, draw.top))
                Box(Modifier.pxSize(s.widthPx, listH).graphicsLayer { clip = true }) {
                    FuneList(a, t, Modifier.pxSize(s.widthPx, listH), layer, name = { "art.browse/list" }) {
                        items(rows.size, key = { rows[it].key }) { i ->
                            val item = rows[i]
                            val h = draw.height(item)
                            Box(Modifier.pxSize(s.widthPx, h)) {
                                Canvas(Modifier.pxSize(s.widthPx, h)) { browseItem(draw, m, view, item, frame, null, "") }
                                if (item is BrowseItem.Tiles) item.tiles.forEachIndexed { c, k -> Box(Modifier.pxAt(draw.hit(c)).tapTarget(a, tileTap(k), layer, name = { "art.browse/tile/$k" })) }
                            }
                        }
                    }
                    val lights = rememberLook(m, draw, snap, covered = covered) { draw.glowsAt(m, frame, 0, "") }
                    Canvas(Modifier.pxSize(s.widthPx, listH).graphicsLayer { translationY = -t.over }) { lights.value?.let { tileLights(it, listH, s, null) } }
                }
            }
        }
        Canvas(Modifier.pxSize(s.widthPx, s.heightPx)) { browseField(draw, m.shownQuery(), m.query.open) }
        Box(Modifier.pxAt(draw.field).onGloballyPositioned { spot[0] = it.boundsInRoot() }.tapTarget(a, fieldTap, layer, rank = Chrome.WINS, name = { "art.browse/field" }))
        PageChrome(draw.chrome, a, now, onPivot = {}, onHeader = if (live) onBack else null, leavesLit = leavesLit, pivotName = { pagePivotId(m, it) })
        SearchField(m.query, ime, done = { m.done()?.also(onSearch) != null }, close = { m.blur() }, typed = { m.typed(it) }, max = LINK_BYTES, action = ImeAction.Search)
    }
}
