package net.seilent.funekit.screens.settings

import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameMillis
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.Density
import net.seilent.funekit.Case
import net.seilent.funekit.Role
import net.seilent.funekit.Roles
import net.seilent.funekit.Scale
import net.seilent.funekit.fx
import net.seilent.funekit.gen.Tok
import net.seilent.funekit.kit.BUSY_DOT_U
import net.seilent.funekit.kit.Band
import net.seilent.funekit.kit.Chrome
import net.seilent.funekit.kit.Covers
import net.seilent.funekit.kit.Ink
import net.seilent.funekit.kit.PageChrome
import net.seilent.funekit.kit.ThumbFade
import net.seilent.funekit.kit.Word
import net.seilent.funekit.kit.busyDots
import net.seilent.funekit.kit.pageGround
import net.seilent.funekit.kit.pen64
import net.seilent.funekit.kit.penPx
import net.seilent.funekit.kit.pxSize
import net.seilent.funekit.kit.roleStyle
import net.seilent.funekit.kit.stack.DrawRecord
import net.seilent.funekit.kit.stack.PageKind
import net.seilent.funekit.kit.stack.PageLayer
import net.seilent.funekit.kit.stack.PagePaint
import net.seilent.funekit.kit.stack.WordSide
import net.seilent.funekit.kit.stack.shifted
import net.seilent.funekit.kit.touch.Arbiter
import net.seilent.funekit.kit.touch.Tap
import net.seilent.funekit.kit.touch.tapTarget
import net.seilent.funekit.kit.word
import net.seilent.funekit.px
import net.seilent.funekit.px64
import net.seilent.funekit.screens.music.PageId
import net.seilent.funekit.screens.host.pagePivotId
import net.seilent.funekit.screens.music.PageModel
import net.seilent.funekit.screens.music.headerSide
import net.seilent.funekit.screens.music.hub.songsLabel

const val RESCAN_HEADER = "library"
const val SCANNING = "scanning"
private const val HIDDEN = -1

data class RescanId(val header: String = RESCAN_HEADER) : PageId

class RescanScreen(val entry: Long, val ticket: Long, val id: RescanId = RescanId())

class RescanModel(entry: Long, page: RescanId) : PageModel(entry, page) {
    val id: RescanId = page
    val fade = ThumbFade()
    var drawn by mutableStateOf(false)
        internal set
    var step by mutableStateOf("")
        private set
    var dots by mutableLongStateOf(0L)
        private set
    private var at = -1L
    private var counted = false
    private var stepAt = 0L

    fun frame(now: Long, found: Int) {
        if (at >= 0) dots += now - at
        at = now
        val want = songsLabel(found)
        if (want == step || (counted && now < stepAt)) return
        step = want
        counted = true
        stepAt = now + Tok.motion_progress.toLong()
    }

    fun pause() {
        at = -1L
    }
}

class RescanDraw(val s: Scale, private val measure: (String) -> Word, val accent: Color) {
    val x: Float = penPx(pen64(Tok.hubEdge, s.ppu))
    val countBase: Float = px64(fx(s.board.page_countBaseline), fx(s.ppu)).toFloat()
    val barX0: Int = px(Tok.hubEdge, s.ppu)
    val barX1: Int = s.widthPx - px(Tok.hubEdge, s.ppu)
    val barY0: Int = px64(fx(s.board.page_contentTop), fx(s.ppu))
    val barY1: Int = px64(fx(s.board.page_contentTop) + fx(Tok.npProgressThick), fx(s.ppu))
    val stepBase: Float = px64(fx(s.board.page_contentTop) + fx(Tok.npTimeDrop), fx(s.ppu)).toFloat()
    val dot: Int = px(BUSY_DOT_U.toFloat(), s.ppu)
    val top: Int = px(s.board.page_contentTop, s.ppu)
    val bottom: Int = px(s.stdContentBottom, s.stdPpu)
    val scanning: Word = measure(SCANNING)
    private val words = HashMap<String, Word>()

    fun word(text: String): Word = words.getOrPut(text) { measure(text) }
}

fun rescanDraw(s: Scale, measurer: TextMeasurer, fonts: FontFamily.Resolver, density: Density, covers: Covers?, accent: Color): RescanDraw {
    val r = Roles.listCount
    val role = Role(r.size, r.weight, Case.Mixed, r.alpha, r.tracking)
    val style = roleStyle(role, s, density, Ink.white)
    return RescanDraw(s, { t -> measurer.word(t, role, style, fonts, density, covers, s.board.fontHanMinPx) }, accent)
}

fun DrawScope.rescanContent(d: RescanDraw, step: String, dots: Long, rec: DrawRecord? = null, name: String = "") {
    val a = Roles.listCount.alpha
    word(d.scanning, d.x, d.countBase, Ink.white, a)
    rec?.word("$name.scanning", d.scanning, d.x, d.countBase, a)
    clipRect(d.barX0.toFloat(), d.barY0.toFloat(), d.barX1.toFloat(), d.barY1.toFloat()) {
        for (x in busyDots(d.barX0, d.barX1, dots)) drawRect(d.accent, Offset(x.toFloat(), d.barY0.toFloat()), Size(d.dot.toFloat(), d.dot.toFloat()))
    }
    val w = d.word(step)
    word(w, d.x, d.stepBase, Ink.white, a)
    rec?.word("$name.step", w, d.x, d.stepBase, a)
}

class RescanPaint(
    private val d: RescanDraw,
    private val m: RescanModel,
    override val chrome: Chrome,
    override val item: Int,
    private val bands: List<Band>,
) : PagePaint {
    override val header: Word = chrome.header
    override val grounded: Boolean = true
    override val kind: PageKind = PageKind.Plain
    override val top: Int = d.top
    override val bottom: Int = d.bottom
    override val count: Int = 1
    override val above: Int = d.top - px(d.s.board.pivotTop, d.s.ppu)

    override fun rowY(i: Int): Int = if (i == 0) top else bottom

    override fun DrawScope.ground(leave: Float, arrive: Float) = pageGround(bands, d.accent, leave, arrive)

    override fun wordSide(pivot: Boolean): WordSide? = headerSide(chrome, d.s)

    override fun DrawScope.row(i: Int, y: Int, now: Long, rec: DrawRecord?, name: String) {
        if (i != 0) return
        shifted(rec, 0f, (y - d.top).toFloat()) { rescanContent(d, m.step, m.dots, rec, "$name.row0") }
    }
}

@Composable
fun RescanLayer(
    m: RescanModel,
    draw: RescanDraw,
    chrome: Chrome,
    a: Arbiter,
    bands: List<Band>,
    now: () -> Long,
    found: () -> Int,
    live: Boolean,
    visible: Boolean,
    frozen: Boolean,
    shown: Boolean,
    onBack: () -> Unit,
    leavesLit: () -> Boolean = { false },
) {
    val s = draw.s
    val runs = live && visible && shown
    LaunchedEffect(m, runs) {
        if (!runs) {
            m.pause()
            return@LaunchedEffect
        }
        while (true) withFrameMillis { at -> m.frame(at, found()) }
    }
    val taken = remember { Tap(onPress = {}, onCancel = {}, onTap = {}) }
    val layer = if (live) 0 else HIDDEN
    PageLayer(visible, frozen, Modifier.pxSize(s.widthPx, s.heightPx), drop = s.headerDrop) {
        Canvas(Modifier.pxSize(s.widthPx, s.heightPx).tapTarget(a, taken, layer, name = { "rescan/page" })) {
            pageGround(bands, draw.accent)
            rescanContent(draw, m.step, m.dots)
            if (live && !m.drawn) m.drawn = true
        }
        PageChrome(chrome, a, now, onPivot = {}, onHeader = if (live) onBack else null, leavesLit = leavesLit, pivotName = { pagePivotId(m, it) })
    }
}
