package net.seilent.funekit.screens.settings

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import net.seilent.funekit.Kit
import net.seilent.funekit.Roles
import net.seilent.funekit.Scale
import net.seilent.funekit.gen.Tok
import net.seilent.funekit.kit.Chrome
import net.seilent.funekit.kit.Covers
import net.seilent.funekit.kit.Edges
import net.seilent.funekit.kit.Ink
import net.seilent.funekit.kit.ThumbFade
import net.seilent.funekit.kit.Word
import net.seilent.funekit.kit.pen64
import net.seilent.funekit.kit.penPx
import net.seilent.funekit.kit.pxAt
import net.seilent.funekit.kit.pxSize
import net.seilent.funekit.kit.roleStyle
import net.seilent.funekit.kit.stack.DrawRecord
import net.seilent.funekit.kit.stack.PageKind
import net.seilent.funekit.kit.stack.PageLayer
import net.seilent.funekit.kit.stack.PagePaint
import net.seilent.funekit.kit.stack.clipped
import net.seilent.funekit.kit.touch.Arbiter
import net.seilent.funekit.kit.touch.Tap
import net.seilent.funekit.kit.touch.tapTarget
import net.seilent.funekit.kit.word
import net.seilent.funekit.px
import net.seilent.funekit.screens.music.PageId
import net.seilent.funekit.screens.music.PageModel
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

const val PICK = "pick"
const val NEXT_IMAGE = "next photo"
const val RESET = "reset"
private const val PICK_X = 75f
private const val PICK_GAP = 16f
private const val HALF = 2
private const val HIDDEN = -1

class PickView(val image: ImageBitmap, val window: IntRect? = null, val label: String = "")

data object ArtPickId : PageId

class ArtPickScreen(val entry: Long, val views: List<PickView>, val pick: (Int, IntRect?) -> Unit)

class PickAt(val n: Int, val window: IntRect?)

class ArtPickModel(entry: Long, page: ArtPickId) : PageModel(entry, page) {
    val fade = ThumbFade()
    var views by mutableStateOf<List<PickView>>(emptyList())
        internal set
    var at by mutableIntStateOf(0)
        private set
    private val windows = mutableStateMapOf<Int, Offset>()

    fun shown(): PickView? = views.getOrNull(at)

    fun window(): Offset? {
        val w = shown()?.window ?: return null
        return windows[at] ?: Offset(w.left.toFloat(), w.top.toFloat())
    }

    fun free(): Boolean {
        val v = shown() ?: return false
        val w = v.window ?: return false
        return w.width < v.image.width || w.height < v.image.height
    }

    fun moved(): Boolean {
        val w = shown()?.window ?: return false
        val o = windows[at] ?: return false
        return o.x.roundToInt() != w.left || o.y.roundToInt() != w.top
    }

    fun nexts(): Boolean = views.size > 1

    fun next() {
        if (nexts()) at = (at + 1) % views.size
    }

    fun reset() {
        windows.remove(at)
    }

    fun drag(dx: Float, dy: Float, scale: Float) {
        val v = shown() ?: return
        val w = v.window ?: return
        val o = window() ?: return
        if (scale <= 0f) return
        windows[at] = when {
            w.width < v.image.width -> Offset((o.x - dx / scale).coerceIn(0f, (v.image.width - w.width).toFloat()), o.y)
            w.height < v.image.height -> Offset(o.x, (o.y - dy / scale).coerceIn(0f, (v.image.height - w.height).toFloat()))
            else -> return
        }
    }

    fun pick(moving: Boolean): PickAt? {
        if (moving) return null
        val v = shown() ?: return null
        val w = v.window
        val o = window()
        if (w == null || o == null || !moved()) return PickAt(at, null)
        val x = o.x.roundToInt()
        val y = o.y.roundToInt()
        return PickAt(at, IntRect(x, y, x + w.width, y + w.height))
    }
}

class ArtPickDraw(val s: Scale, private val measure: (String) -> Word) {
    val pick: Word = measure(PICK)
    val next: Word = measure(NEXT_IMAGE)
    val reset: Word = measure(RESET)
    val base: Int = px(s.stdContentBottom - Tok.edge, s.stdPpu)
    val clipX: Int = s.widthPx - px(Tok.edge, s.ppu)
    private val gap: Float = PICK_GAP * s.ppu
    private val pitch: Int = px(Tok.settingsPitch, s.ppu)
    private val edge: Int = px(Tok.edge, s.ppu)
    private val labels = HashMap<String, Word>()
    private val x: Float = penPx(pen64(PICK_X, s.ppu))
    private val twoX: Float = if (x + pick.width + gap + next.width + gap + reset.width > s.widthPx) penPx(pen64(Tok.edge, s.ppu)) else x

    fun top(two: Boolean): Int = if (two) base - pitch else base

    fun photoH(two: Boolean): Int = max(0, top(two) + floor(pick.inkTop).toInt() - edge)

    fun pickX(two: Boolean): Float = if (two) twoX else x

    fun nextX(): Float = twoX + pick.width + gap

    fun resetX(two: Boolean): Float = if (two) nextX() + next.width + gap else x + pick.width + gap

    fun label(t: String): Word = labels.getOrPut(t) { measure(t) }

    fun fit(v: PickView, two: Boolean): Float {
        val w = v.window?.width ?: v.image.width
        val h = v.window?.height ?: v.image.height
        if (w <= 0 || h <= 0) return 0f
        return min(s.widthPx.toFloat() / w, photoH(two).toFloat() / h)
    }

    fun hit(w: Word, x: Float): Edges {
        val l = w.runs.firstOrNull()?.layout ?: return Edges(0, 0, 0, 0)
        val y = base - l.firstBaseline
        return Edges(floor(x).toInt(), floor(y).toInt(), ceil(x + w.width).toInt(), ceil(y + l.size.height).toInt())
    }
}

fun artPickDraw(s: Scale, measurer: TextMeasurer, fonts: FontFamily.Resolver, density: Density, covers: Covers?): ArtPickDraw {
    val r = Roles.dialogItem
    val style = roleStyle(r, s, density, Ink.white)
    return ArtPickDraw(s) { t -> measurer.word(t, r, style, fonts, density, covers, s.board.fontHanMinPx) }
}

private fun DrawScope.pickGround(s: Scale) {
    val drop = s.headerDrop.toFloat()
    drawRect(Ink.black, Offset(0f, -drop), Size(size.width, size.height + drop))
}

fun DrawScope.pickContent(d: ArtPickDraw, m: ArtPickModel, rec: DrawRecord? = null, name: String = "") {
    pickGround(d.s)
    val v = m.shown() ?: return
    val two = m.nexts()
    val photoH = d.photoH(two)
    val k = d.fit(v, two)
    val win = v.window
    val o = m.window()
    val sw = win?.width ?: v.image.width
    val sh = win?.height ?: v.image.height
    val dw = (sw * k).roundToInt()
    val dh = (sh * k).roundToInt()
    if (dw > 0 && dh > 0) {
        val src = IntOffset(o?.x?.roundToInt() ?: 0, o?.y?.roundToInt() ?: 0)
        drawImage(v.image, src, IntSize(sw, sh), IntOffset((d.s.widthPx - dw) / HALF, (photoH - dh) / HALF), IntSize(dw, dh))
    }
    val base = d.base.toFloat()
    val a = Roles.dialogItem.alpha
    word(d.pick, d.pickX(two), base, Ink.white, a)
    rec?.word("$name.pick", d.pick, d.pickX(two), base, a)
    if (two) {
        val label = d.label(v.label)
        val top = d.top(true).toFloat()
        val dim = Tok.type_dialogItem_alphaDim
        clipped(rec, 0f, 0f, d.clipX.toFloat(), size.height) {
            word(label, d.pickX(true), top, Ink.white, dim)
            rec?.word("$name.source", label, d.pickX(true), top, dim)
        }
        word(d.next, d.nextX(), base, Ink.white, a)
        rec?.word("$name.next", d.next, d.nextX(), base, a)
    }
    if (m.moved()) {
        val rx = d.resetX(two)
        word(d.reset, rx, base, Ink.white, a)
        rec?.word("$name.reset", d.reset, rx, base, a)
    }
}

class ArtPickPaint(private val d: ArtPickDraw, private val m: ArtPickModel) : PagePaint {
    override val chrome: Chrome? = null
    override val header: Word? = null
    override val item: Int = -1
    override val grounded: Boolean = true
    override val kind: PageKind = PageKind.Plain
    override val top: Int = 0
    override val bottom: Int = d.s.heightPx
    override val count: Int = 1
    override val above: Int = d.s.headerDrop
    override val barred: Boolean = false

    override fun rowY(i: Int): Int = if (i == 0) top else bottom

    override fun DrawScope.ground(leave: Float, arrive: Float) = pickGround(d.s)

    override fun DrawScope.row(i: Int, y: Int, now: Long, rec: DrawRecord?, name: String) {
        if (i == 0) pickContent(d, m, rec, "$name.row0")
    }
}

@Composable
fun ArtPickLayer(
    m: ArtPickModel,
    draw: ArtPickDraw,
    a: Arbiter,
    live: Boolean,
    visible: Boolean,
    frozen: Boolean,
    moving: () -> Boolean,
    onPick: (Int, IntRect?) -> Unit,
) {
    val s = draw.s
    val density = LocalDensity.current
    val two = m.nexts()
    val photoH = draw.photoH(two)
    val layer = if (live) 0 else HIDDEN
    val still by rememberUpdatedState(moving)
    PageLayer(visible, frozen, Modifier.pxSize(s.widthPx, s.heightPx), drop = s.headerDrop) {
        Canvas(Modifier.pxSize(s.widthPx, s.heightPx)) { pickContent(draw, m) }
        val v = m.shown()
        if (v != null && m.free()) {
            val k = draw.fit(v, two)
            Box(
                Modifier.pxAt(Edges(0, 0, s.widthPx, photoH)).pointerInput(m, m.at, live, k) {
                    if (!live) return@pointerInput
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false)
                        if (a.modal > layer || still()) return@awaitEachGesture
                        var last = down.position
                        var dragging = false
                        while (true) {
                            val e = awaitPointerEvent()
                            val c = e.changes.firstOrNull { it.id == down.id } ?: break
                            if (!c.pressed || still()) break
                            if (!dragging) {
                                if (a.slop.tap(down.position.x, down.position.y, c.position.x, c.position.y)) continue
                                dragging = true
                                last = c.position
                            }
                            m.drag(c.position.x - last.x, c.position.y - last.y, k)
                            last = c.position
                            c.consume()
                        }
                    }
                },
            )
            val band = min(Kit.host.exclusionCapPx(density.density), photoH)
            val y0 = (photoH - band) / HALF
            val mid = s.widthPx / HALF
            Box(Kit.host.excludeGestures(Modifier.pxAt(Edges(0, y0, mid, y0 + band))))
            Box(Kit.host.excludeGestures(Modifier.pxAt(Edges(mid, y0, s.widthPx, y0 + band))))
        }
        val pickTap = Tap(onPress = {}, onCancel = {}, onTap = { if (live) m.pick(still())?.let { onPick(it.n, it.window) } })
        Box(Modifier.pxAt(draw.hit(draw.pick, draw.pickX(two))).tapTarget(a, pickTap, layer, name = { "art.pick/pick" }))
        if (two) {
            val nextTap = Tap(onPress = {}, onCancel = {}, onTap = { if (live && !still()) m.next() })
            Box(Modifier.pxAt(draw.hit(draw.next, draw.nextX())).tapTarget(a, nextTap, layer, name = { "art.pick/next" }))
        }
        if (m.moved()) {
            val resetTap = Tap(onPress = {}, onCancel = {}, onTap = { if (live && !still()) m.reset() })
            Box(Modifier.pxAt(draw.hit(draw.reset, draw.resetX(two))).tapTarget(a, resetTap, layer, name = { "art.pick/reset" }))
        }
    }
}
