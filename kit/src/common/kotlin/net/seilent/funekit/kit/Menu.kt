package net.seilent.funekit.kit

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.Density
import net.seilent.funekit.Case
import net.seilent.funekit.Insets
import net.seilent.funekit.Role
import net.seilent.funekit.Roles
import net.seilent.funekit.Scale
import net.seilent.funekit.gen.Tok
import net.seilent.funekit.kit.motion.OverKind
import net.seilent.funekit.kit.motion.Overlay
import net.seilent.funekit.px
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

private const val PAIR = 2
private const val GROW = 2
private const val THREE = 3
private const val FLOW_ROWS = 2
private const val SEP = ", "

enum class MenuForm { Sheet, Dlg }

private fun clamp(v: Int, lo: Int, hi: Int): Int = if (v < lo) lo else if (hi < v) hi else v

private fun mixedRole(r: Role) = Role(r.size, r.weight, Case.Mixed, r.alpha, r.tracking)

class Menu {
    var form = MenuForm.Dlg
        private set
    var title = ""
        private set
    var kind = ""
        private set
    var items: List<String> = emptyList()
        private set
    var keys: List<String> = emptyList()
        private set
    var readOnly = false
        private set
    var lead = 0
        private set
    var mark = -1
        private set
    var edit = -1
        private set
    var mixedRow = -1
        private set
    var mixedTitle = false
        private set
    var valueSheet = false
        private set
    var cellsOn = false
        private set
    var values: List<String> = emptyList()
        private set
    var mixed: List<Boolean> = emptyList()
        private set
    var splits: List<Boolean> = emptyList()
        private set
    var mixedValues: List<Boolean> = emptyList()
        private set
    val splitSheet: Boolean get() = splits.any { it }
    var wraps: List<String> = emptyList()
        private set
    var subs: List<String> = emptyList()
        private set
    var wrapLead = false
        private set
    var readLead = false
        private set
    var swatches: List<Color> = emptyList()
        private set
    var status = ""
        private set
    var pressed = -1
        private set
    var version by mutableIntStateOf(0)
        private set
    var content by mutableIntStateOf(0)
        private set

    val focus = FocusTrack()
    val glow = Glow()
    val fade = ThumbFade()
    private var wrap = false
    private var free = false
    private var flow = false
    private var unglow = false
    var first = 0
        internal set
    internal var shown = 0
    internal var pin = 0
    internal var maxFirst = 0
    internal var heldH = 0
    internal var heldRoom = 0
    internal var drawnFirst = 0
    internal var placed: MenuPlan? = null
    var confirm = false
        private set
    var held = false
    val atTop: Boolean get() = first <= pin
    val freeView: Boolean get() = free
    var topPx = 0
        private set
    var bottomPx = 0
        private set

    private fun bump() {
        version++
    }

    private fun change() {
        content++
        version++
    }

    fun animating(now: Long): Boolean = focus.animating(now) || glow.moving(now) || fade.fading(now)

    fun wakeAt(now: Long): Long? = listOfNotNull(glow.due(now), fade.wakeAt(now).takeIf { it >= 0 }).minOrNull()

    fun mixedAt(i: Int): Boolean = i == mixedRow || mixed.getOrElse(i) { false }

    fun lift(now: Long) {
        val was = held
        held = false
        if (fade.release(now) || was) bump()
    }

    internal fun tick(now: Long, ink: MenuInk, plan: MenuPlan, s: Scale) {
        fade.track(thumbBar(ink, plan, s) != null, plan.first != drawnFirst || held, now)
        if (!held) fade.release(now)
        drawnFirst = plan.first
    }

    fun open(
        f: MenuForm,
        title: String,
        items: List<String>,
        now: Long,
        readOnly: Boolean = false,
        mixedRow: Int = -1,
        mixedTitle: Boolean = false,
        lead: Int = 0,
        confirm: Boolean = false,
        kind: String = "",
        keys: List<String> = emptyList(),
    ) {
        form = f
        this.confirm = confirm
        this.kind = kind
        this.keys = keys
        held = false
        this.readOnly = readOnly
        valueSheet = false
        wrap = false
        cellsOn = false
        mark = -1
        edit = -1
        values = emptyList()
        mixed = emptyList()
        splits = emptyList()
        mixedValues = emptyList()
        wraps = emptyList()
        subs = emptyList()
        wrapLead = false
        readLead = false
        swatches = emptyList()
        status = ""
        pin = 0
        maxFirst = 0
        heldH = 0
        this.mixedTitle = mixedTitle
        this.mixedRow = mixedRow
        this.lead = if (readOnly) 0 else clamp(lead, 0, max(0, items.size - 1))
        this.title = title
        this.items = items
        focus.attach()
        focus.set(this.lead, items.size, now, false)
        first = 0
        drawnFirst = 0
        fade.reset()
        shown = items.size
        free = false
        flow = false
        pressed = -1
        unglow = false
        glow.clear()
        panelTop = -1
        change()
    }

    fun value(focusRow: Int, mark: Int, wrap: Boolean, now: Long) {
        valueSheet = true
        this.mark = mark
        this.wrap = wrap
        free = false
        focus.set(clamp(focusRow, lead, max(lead, items.size - 1)), items.size, now, false)
        change()
    }

    fun mark(i: Int) {
        mark = i
        bump()
    }

    fun cells(values: List<String>, mixed: List<Boolean>, edit: Int) {
        cellsOn = true
        this.values = values
        this.mixed = mixed
        this.edit = edit
        change()
    }

    fun splitRows(splits: List<Boolean>) {
        this.splits = splits
        change()
    }

    fun mixedValues(rows: List<Boolean>) {
        mixedValues = rows
        change()
    }

    fun leadParts(wraps: List<String>, subs: List<String> = emptyList()) {
        this.wraps = wraps
        this.subs = subs
        change()
    }

    fun wrapLead() {
        wrapLead = true
        change()
    }

    fun readLead() {
        readLead = true
    }

    fun swatches(colors: List<Color>) {
        swatches = colors
        change()
    }

    fun status(line: String) {
        status = line
        change()
    }

    fun frame(top: Int, bottom: Int) {
        topPx = top
        bottomPx = bottom
        bump()
    }

    fun press(i: Int, now: Long) {
        pressed = if (i >= lead && !readOnly) i else -1
        unglow = false
        if (pressed < 0 || pressed != glow.key) glow.clear()
        if (pressed >= 0 && glow.key != pressed) glow.down(pressed, now)
        bump()
    }

    fun dropGlow() {
        unglow = true
        glow.clear()
        bump()
    }

    internal val glowing: Boolean get() = !unglow

    fun viewAt(first: Int, free: Boolean) {
        this.first = first
        this.free = free
        bump()
    }

    fun scrollTo(to: Int, now: Long): Boolean {
        val n = items.size
        if (shown >= n) return false
        val f = clamp(to, pin, max(pin, maxFirst))
        if (f == first) return false
        first = f
        bump()
        if (swatches.isNotEmpty() || flow || first + shown - pin <= lead) {
            free = true
            return true
        }
        val fr = clamp(focus.row, first, first + shown - pin - 1)
        if (fr != focus.row) focus.set(fr, n, now, false)
        return true
    }

    fun reveal(): Boolean {
        if (!free || swatches.isNotEmpty() || placed?.rows?.any { it.i == focus.row } != false) return false
        free = false
        bump()
        return true
    }

    fun step(delta: Int, now: Long, hold: Boolean = false, key: Boolean = false): Boolean {
        if (readOnly) return scrollTo(first + delta, now)
        if (key && reveal()) return true
        val n = items.size
        val to = focus.row + delta
        if (to in lead until n) {
            focus.set(focus.row + if (delta > 0) 1 else -1, n, now, true)
            free = false
            bump()
            return true
        }
        if (!wrap || hold || n - lead < PAIR) return false
        focus.set(if (delta > 0) lead else n - 1, n, now, true)
        free = false
        bump()
        return true
    }

    var panelTop by mutableIntStateOf(-1)
        private set

    fun backTarget(x: Float, y: Float, o: Overlay, now: Long, bandTop: Int): Boolean {
        val p = placed ?: return false
        if (y >= bandTop) return false
        if (o.kind == OverKind.Sheet && !o.closing && o.moving(now)) {
            val h = p.panelH
            if (y < bottomPx - h + (o.sheet(now).dy * h).roundToInt()) return true
        }
        if (p.rows.any { y >= it.top && y < it.top + it.h }) return false
        if (form == MenuForm.Dlg) {
            val t = p.titleRect ?: return true
            return !(x >= t.x0 && x < t.x1 && y >= t.y0 && y < t.y1)
        }
        return y < bottomPx - p.panelH
    }

    fun settle(p: MenuPlan) {
        placed = p
        panelTop = if (form == MenuForm.Sheet) bottomPx - p.panelH else -1
        first = p.first
        shown = p.shown
        pin = p.pin
        maxFirst = p.maxFirst
        flow = p.flow
        heldH = p.heldH
        heldRoom = p.heldRoom
    }

    fun plan(ink: MenuInk): MenuPlan {
        val n = items.size
        val pitch = ink.pitch
        val edge = ink.edge
        val titleH = ink.titleH
        var pin = ink.pin
        var first = this.first
        val h = ink.rows.map { it.h }
        var pinH = (0 until min(pin, n)).sumOf { h[it] }
        var maxFirst = 0
        var vis = n
        var flow = false
        var heldH = 0
        var heldRoom = 0
        val varied = h.any { it != pitch }
        if (n > 0) {
            val head = if (form == MenuForm.Sheet) topPx + PAIR * edge + titleH else ink.dialogTop
            val room = bottomPx - head
            heldRoom = room
            if (this.heldRoom == room) heldH = this.heldH
            val lim = if (form == MenuForm.Sheet && varied && heldH > 0) min(heldH, room) else room
            var tall = false
            if (!readOnly) {
                vis = clamp(pin + (room - pinH) / pitch, min(n, pin + 1), n)
                if (pin > 0 && (room - pinH) / pitch < min(FLOW_ROWS, n - pin)) {
                    pin = 0
                    pinH = 0
                    flow = true
                }
                tall = (pin until n).any { h[it] > pitch }
            }
            if (readOnly || flow) {
                var used = 0
                var last = n
                while (last > 0 && used + h[last - 1] <= lim) used += h[--last]
                maxFirst = min(last, n - 1)
                if (!readOnly && !free) {
                    val fr = clamp(focus.row, lead, n - 1)
                    var from = fr + 1
                    used = 0
                    while (from > 0 && used + h[from - 1] <= lim) used += h[--from]
                    first = clamp(first, min(from, fr), fr)
                }
                first = clamp(first, 0, maxFirst)
                used = 0
                vis = 0
                while (first + vis < n && (vis == 0 || used + h[first + vis] <= lim)) used += h[first + vis++]
            } else if (tall) {
                val rest = lim - pinH
                var used = 0
                var last = n
                while (last > pin && used + h[last - 1] <= rest) used += h[--last]
                maxFirst = min(max(last, pin), n - 1)
                if (!free) {
                    val fr = clamp(focus.row, pin, n - 1)
                    var from = fr + 1
                    used = 0
                    while (from > pin && used + h[from - 1] <= rest) used += h[--from]
                    first = clamp(first, min(from, fr), fr)
                }
                first = clamp(first, pin, maxFirst)
                used = 0
                var k = 0
                while (first + k < n && (k == 0 || used + h[first + k] <= rest)) used += h[first + k++]
                vis = pin + k
            } else {
                val roomRows = vis - pin
                val fr = clamp(focus.row, pin, n - 1)
                maxFirst = n - roomRows
                first = if (free) {
                    clamp(first, pin, max(pin, n - roomRows))
                } else {
                    clamp(first, max(pin, fr - roomRows + 1), min(fr, n - roomRows))
                }
            }
        } else {
            first = pin
        }
        val order = (0 until vis).map { if (it < pin) it else first + it - pin }
        var rowsH = order.sumOf { h[it] }
        if (n == 0 && ink.status != null) rowsH = pitch
        if (form == MenuForm.Sheet && varied && maxFirst > (if (flow || readOnly) 0 else pin)) {
            if (heldH == 0) heldH = rowsH
            rowsH = max(rowsH, heldH)
        }
        val panelH: Int
        val titleBase: Int
        val top: Int
        if (form == MenuForm.Sheet) {
            panelH = edge + titleH + rowsH + edge
            val y0 = bottomPx - panelH
            titleBase = y0 + edge + ink.titleAscent
            top = y0 + edge + titleH
        } else {
            panelH = 0
            titleBase = ink.dialogTitleBase
            top = ink.dialogTop
        }
        var rt = top
        val rows = order.map { i -> MenuSlot(i, rt, h[i]).also { rt += h[i] } }
        val titleRect = if (title.isNotEmpty() && titleH > 0) {
            Edges(edge, titleBase - ink.titleAscent, min(ink.titleClip, edge + penFloor(pen64(ink.title.width))), titleBase + ink.titleDescent)
        } else {
            null
        }
        return MenuPlan(pitch, top, pinH, rowsH, panelH, titleBase, titleRect, rows, first, pin, vis, maxFirst, flow, heldH, heldRoom)
    }
}

class MenuRow(
    val text: Word,
    val second: Word?,
    val wrap: Word?,
    val sub: Word?,
    val values: List<Word>,
    val clipX: Int,
    val valueX64: Int,
    val h: Int,
    val base: Int,
    val valueBase: Int,
    val textPx: Int,
    val note: Boolean,
    val line: Boolean,
    val glow: List<GlowText>,
    val glowClip: Edges,
)

class MenuInk(
    val ppu: Float,
    val pitch: Int,
    val edge: Int,
    val title: Word,
    val titleH: Int,
    val titleAscent: Int,
    val titleDescent: Int,
    val dialogTitleBase: Int,
    val dialogTop: Int,
    val titleClip: Int,
    val pin: Int,
    val parts: Boolean,
    val countPx: Int,
    val rows: List<MenuRow>,
    val status: Word?,
    val statusBase: Int,
)

fun MenuInk.swatch(r: MenuRow): Edges {
    val sy = (pitch - r.textPx) / PAIR
    return Edges(edge, sy, edge + r.textPx, sy + r.textPx)
}

fun MenuInk.swatchBorder(): Int = px(Tok.focus_border, ppu)

fun MenuInk.swatchFrame(r: MenuRow): Edges {
    val sq = swatch(r)
    val g = GROW * swatchBorder()
    return Edges(sq.x0 - g, sq.y0 - g, sq.x1 + g, sq.y1 + g)
}

class MenuSlot(val i: Int, val top: Int, val h: Int)

class MenuPlan(
    val pitch: Int,
    val top: Int,
    val pinH: Int,
    val rowsH: Int,
    val panelH: Int,
    val titleBase: Int,
    val titleRect: Edges?,
    val rows: List<MenuSlot>,
    val first: Int,
    val pin: Int,
    val shown: Int,
    val maxFirst: Int,
    val flow: Boolean = false,
    val heldH: Int = 0,
    val heldRoom: Int = 0,
)

fun menuInk(m: TextMeasurer, fonts: FontFamily.Resolver, menu: Menu, s: Scale, density: Density, accentOff: Boolean, covers: Covers?): MenuInk {
    fun style(role: Role, ppu: Float = s.ppu) = roleStyle(role, s, density, Ink.white, ppu = ppu)
    fun text(t: String, role: Role, ppu: Float = s.ppu) = m.word(t, role, style(role, ppu), fonts, density, covers, s.board.fontHanMinPx)
    val pitch = px(Tok.settingsPitch, s.ppu)
    val edge = px(Tok.edge, s.ppu)
    val titleRole = if (menu.mixedTitle) mixedRole(Roles.dialogTitle) else Roles.dialogTitle
    val titlePx = rolePx(titleRole, s, s.stdPpu)
    val itemRole = Roles.dialogItem
    val mixedItem = mixedRole(Roles.dialogItem)
    val itemPx = rolePx(itemRole, s, s.ppu)
    val valuePx = rolePx(Roles.settingsValue, s, s.ppu)
    val countPx = rolePx(Roles.listCount, s, s.ppu)
    val statusPx = rolePx(Roles.quickplayHint, s, s.ppu)
    val title = m.word(menu.title, titleRole, style(titleRole, s.stdPpu), fonts, density, covers, s.board.fontHanMinPx)
    val titleH = if (menu.title.isEmpty()) 0 else Metrics.ascent(titlePx) + Metrics.descent(titlePx)
    val parts = menu.wraps.isNotEmpty() || menu.subs.isNotEmpty() || menu.wrapLead
    val pin = if ((menu.form == MenuForm.Sheet && (menu.valueSheet || menu.cellsOn)) || parts) menu.lead else 0
    val w = s.widthPx
    val mixedWidth = textWidth(mixedItem, style(mixedItem), fonts, density, covers, s.board.fontHanMinPx)
    fun width64(t: String) = pen64(mixedWidth(t))
    val itemWidth by lazy { textWidth(itemRole, style(itemRole), fonts, density, covers, s.board.fontHanMinPx) }
    val plainWidth by lazy { textWidth(Roles.settingsValue, style(Roles.settingsValue), fonts, density, covers, s.board.fontHanMinPx) }
    val editWidth by lazy { textWidth(Roles.settingsValue, Accent.bold(style(Roles.settingsValue), accentOff), fonts, density, covers, s.board.fontHanMinPx) }
    val mixedValue = mixedRole(Roles.settingsValue)
    val mixedPlain by lazy { textWidth(mixedValue, style(mixedValue), fonts, density, covers, s.board.fontHanMinPx) }
    val mixedEdit by lazy { textWidth(mixedValue, Accent.bold(style(mixedValue), accentOff), fonts, density, covers, s.board.fontHanMinPx) }
    fun item64(t: String) = pen64(itemWidth(t))
    val end64 = pen64(w.toFloat()) - pen64(Tok.edge, s.ppu)
    val gutter = px(Tok.gutter, s.ppu)
    val x64 = pen64(Tok.edge, s.ppu)
    val box = Metrics.ascent(valuePx) + Metrics.descent(valuePx)
    val leadRows = if (menu.wrapLead && menu.lead > 0) {
        val t = menu.items[0]
        wrapRanges(t, pen64((w - edge).toFloat()) - pen64(Tok.edge, s.ppu), PAIR, { b, e -> width64(t.substring(b, e)) }, { p, e -> nextCluster(t, p, e) }).map { (b, e) -> t.substring(b, e) }
    } else {
        emptyList()
    }
    val rows = menu.items.mapIndexed { i, item ->
        val t = leadRows.firstOrNull()?.takeIf { i == 0 } ?: item
        val line = menu.readOnly || i < menu.lead
        val note = menu.valueSheet && i < menu.lead && !menu.wrapLead
        val isMixed = menu.mixedAt(i)
        val split = menu.splits.getOrElse(i) { false }
        val role = if (note) Roles.settingsValue else if (isMixed) mixedItem else itemRole
        val rolePx = if (note) valuePx else itemPx
        val v = menu.values.getOrElse(i) { "" }
        val valueMixed = menu.mixedValues.getOrElse(i) { false }
        val valueRole = if (valueMixed) mixedValue else Roles.settingsValue
        val valueStyle = style(valueRole).let { if (i == menu.edit) Accent.bold(it, accentOff) else it }
        fun valueWord(u: String) = m.word(u, valueRole, valueStyle, fonts, density, covers, s.board.fontHanMinPx)
        fun title64(u: String) = if (isMixed) width64(u) else item64(u)
        fun value64(u: String) = pen64(if (valueMixed) mixedPlain(u) else plainWidth(u))
        fun line64(u: String) = if (i != menu.edit) value64(u) else pen64(if (valueMixed) mixedEdit(u) else editWidth(u))
        val value = if (v.isEmpty()) null else valueWord(v)
        var clipX = if (value == null) w - edge else penFloor(end64 - pen64(value.width)) - gutter
        var h = pitch
        var cut = 0
        var vcut = 0
        var vcut2 = 0
        var valueX64 = Int.MIN_VALUE
        val t64 = if (value != null && split) x64 + title64(item) else Int.MIN_VALUE
        if (t64 > pen64(clipX.toFloat())) {
            fun beside(w64: Int) = titleSplit(v, ::value64, end64 - pen64((penCeil(w64) + gutter).toFloat()))
            fun xOf(two: List<String>) = end64 - line64(wideLine(two, ::value64))
            var two = beside(t64)
            var at64 = xOf(two)
            val fits = t64 <= pen64((penFloor(at64) - gutter).toFloat())
            val tl = if (!fits && !line) titleSplit(item, ::item64) else emptyList()
            var w64 = t64
            if (tl.size > 1) {
                w64 = x64 + max(title64(tl[0]), title64(tl[1]))
                two = beside(w64)
                at64 = xOf(two)
                cut = tl[0].length
                h = pitch + Metrics.ascent(itemPx) + Metrics.descent(itemPx)
                var best = Int.MAX_VALUE
                val three = (two.size < PAIR || !two[0].endsWith(',')) && THREE * box <= h
                var a = if (three) v.indexOf(SEP) else -1
                while (a >= 0) {
                    var b = v.indexOf(SEP, a + SEP.length)
                    while (b >= 0) {
                        val wide = maxOf(line64(v.substring(0, a + 1)), line64(v.substring(a + SEP.length, b + 1)), line64(v.substring(b + SEP.length)))
                        if (wide < best && w64 <= pen64((penFloor(end64 - wide) - gutter).toFloat())) {
                            best = wide
                            vcut = a + 1
                            vcut2 = b + 1
                        }
                        b = v.indexOf(SEP, b + 1)
                    }
                    a = v.indexOf(SEP, a + 1)
                }
                if (vcut2 > 0) clipX = penFloor(end64 - best) - gutter
            }
            if (two.size > 1 && vcut2 == 0) {
                vcut = two[0].length
                clipX = penFloor(at64) - gutter
            }
            val from64 = pen64((penCeil(w64) + gutter).toFloat())
            val start64 = when {
                vcut2 > 0 -> Int.MAX_VALUE
                vcut > 0 -> at64
                else -> end64 - line64(v)
            }
            if (start64 < from64 && from64 < end64) {
                valueX64 = from64
                clipX = penCeil(w64)
            }
        }
        val swatch = i - menu.lead in menu.swatches.indices
        val wrapText = leadRows.getOrNull(1)?.takeIf { i == 0 } ?: menu.wraps.getOrElse(i) { "" }
        val subText = menu.subs.getOrElse(i) { "" }
        val splitLine = split && !isMixed
        if (parts && i < menu.lead) {
            if (wrapText.isNotEmpty()) h += Metrics.ascent(itemPx) + Metrics.descent(itemPx)
            if (subText.isNotEmpty()) h += Metrics.ascent(countPx) + Metrics.descent(countPx)
        } else if (menu.form == MenuForm.Sheet && line && !note && (isMixed || splitLine) && (menu.readOnly || i < pin) && !swatch) {
            val room64 = pen64(clipX.toFloat()) - pen64(Tok.edge, s.ppu)
            if (splitLine) {
                if (item64(t) > room64) {
                    val two = titleSplit(t, ::item64, room64)
                    if (two.size > 1 && item64(wideLine(two, ::item64)) <= room64) {
                        cut = two[0].length
                        h = pitch + Metrics.ascent(itemPx) + Metrics.descent(itemPx)
                    }
                }
            } else if (width64(t) > room64) {
                val k = wrapAt(t, room64) { width64(it) }
                if (k > 0) {
                    cut = k
                    h = pitch + Metrics.ascent(itemPx) + Metrics.descent(itemPx)
                }
            }
        }
        val values = when {
            value == null -> emptyList()
            vcut2 > 0 -> listOf(v.substring(0, vcut), v.substring(vcut + 1, vcut2), v.substring(vcut2 + 1)).map { valueWord(it) }
            vcut > 0 -> listOf(v.substring(0, vcut), v.substring(vcut + 1)).map { valueWord(it) }
            else -> listOf(value)
        }
        val base = (pitch - Metrics.ascent(rolePx) - Metrics.descent(rolePx)) / PAIR + Metrics.ascent(rolePx)
        val head = if (cut > 0) t.substring(0, cut) else t
        val restAt = if (cut > 0) (cut until t.length).firstOrNull { t[it] != ' ' } else null
        val second = if (cut > 0) text(restAt?.let { t.substring(it) } ?: "", role) else null
        val first = text(head, role)
        val step = Metrics.ascent(rolePx) + Metrics.descent(rolePx)
        MenuRow(
            first,
            second,
            if (parts && i < menu.lead && wrapText.isNotEmpty()) text(wrapText, role) else null,
            if (parts && i < menu.lead && subText.isNotEmpty()) text(subText, Roles.listCount) else null,
            values,
            clipX,
            valueX64,
            h,
            base,
            ((if (vcut > 0 && cut > 0) h else pitch) - values.size * box) / PAIR + Metrics.ascent(valuePx),
            rolePx,
            note,
            line,
            listOfNotNull(GlowText(first, x64, base, rolePx), second?.let { GlowText(it, x64, base + step, rolePx) }),
            Edges(0, 0, clipX, h),
        )
    }
    return MenuInk(
        s.ppu, pitch, edge, title, titleH, Metrics.ascent(titlePx), Metrics.descent(titlePx),
        px(Tok.pivotBaseline, s.ppu), px(Tok.contentTop, s.ppu), w - edge, pin, parts, countPx, rows,
        if (menu.status.isEmpty() || menu.items.isNotEmpty()) null else text(menu.status, Roles.quickplayHint),
        (pitch - Metrics.ascent(statusPx) - Metrics.descent(statusPx)) / PAIR + Metrics.ascent(statusPx),
    )
}

fun DrawScope.menu(menu: Menu, ink: MenuInk, plan: MenuPlan, s: Scale, now: Long, accent: Color, accentOff: Boolean, bleed: Insets = NO_BLEED) {
    val w = size.width
    if (menu.form == MenuForm.Sheet) {
        val y0 = (menu.bottomPx - plan.panelH).toFloat()
        drawRect(Ink.elevated, Offset(-bleed.left.toFloat(), y0), Size(w + bleed.left + bleed.right, menu.bottomPx - y0))
    }
    if (plan.titleRect != null) {
        clipRect(0f, 0f, ink.titleClip.toFloat(), size.height) {
            word(ink.title, penPx(pen64(Tok.edge, ink.ppu)), plan.titleBase.toFloat(), Ink.white, Roles.dialogTitle.alpha)
        }
    }
    val x = penPx(pen64(Tok.edge, ink.ppu))
    val end64 = pen64(w) - pen64(Tok.edge, ink.ppu)
    val box = rolePx(Roles.settingsValue, s, s.ppu).let { Metrics.ascent(it) + Metrics.descent(it) }
    for (slot in plan.rows) {
        val i = slot.i
        val r = ink.rows[i]
        translate(0f, slot.top.toFloat()) {
            var a = when {
                r.note -> Roles.settingsValue.alpha
                r.line -> Tok.type_dialogItem_alphaDim
                else -> menu.focus.rowAlpha(i, now, Tok.type_dialogItem_alpha, Tok.type_dialogItem_alphaDim)
            }
            if (r.values.isNotEmpty()) {
                val va = when {
                    i == menu.edit -> 1f
                    r.line -> Tok.settingsValueDim
                    else -> menu.focus.rowAlpha(i, now, Tok.settingsValueFocused, Tok.settingsValueDim)
                }
                r.values.forEachIndexed { l, vw ->
                    val vy = (r.valueBase + l * box).toFloat()
                    val vc = if (i == menu.edit) accent else Ink.white
                    if (r.valueX64 > Int.MIN_VALUE && pen64(vw.width) > end64 - r.valueX64) {
                        clipRect(0f, -slot.top.toFloat(), w - ink.edge, size.height) { word(vw, penPx(r.valueX64), vy, vc, va) }
                    } else {
                        word(vw, penPx(end64 - pen64(vw.width)), vy, vc, va)
                    }
                }
            }
            val si = i - menu.lead
            val swatch = si in menu.swatches.indices
            val color = if (i == menu.mark) accent else Ink.white
            if (i == menu.pressed) a = 1f
            val clipped = r.line || menu.cellsOn
            val right = if (clipped) r.clipX.toFloat() else w
            val bottom = if (clipped) slot.h.toFloat() else size.height
            val top = if (clipped) 0f else -slot.top.toFloat()
            if (i == menu.pressed && !swatch && menu.glowing && menu.glow.key != null && (i != menu.mark || accentOff)) pressGlow(menu.glow, r.glow, r.glowClip, ink.ppu, menu.glow.level(now))
            if (swatch) {
                val sq = ink.swatch(r)
                drawRect(menu.swatches[si], Offset(sq.x0.toFloat(), sq.y0.toFloat()), Size(sq.w.toFloat(), sq.h.toFloat()))
                if (!menu.readOnly && i == menu.focus.row) {
                    Rows.letterBorder(ink.swatchFrame(r), ink.swatchBorder()).forEach {
                        drawRect(Ink.white, Offset(it.x0.toFloat(), it.y0.toFloat()), Size(it.w.toFloat(), it.h.toFloat()), Tok.alpha_full)
                    }
                }
            } else {
                clipRect(0f, top, right, bottom) {
                    word(r.text, x, r.base.toFloat(), color, a)
                    r.second?.let { word(it, x, (r.base + Metrics.ascent(r.textPx) + Metrics.descent(r.textPx)).toFloat(), color, a) }
                }
            }
            if (ink.parts && i < menu.lead) {
                clipRect(0f, top, right, bottom) {
                    var next = r.base
                    r.wrap?.let {
                        next += Metrics.ascent(r.textPx) + Metrics.descent(r.textPx)
                        word(it, x, next.toFloat(), color, a)
                    }
                    r.sub?.let {
                        word(it, x, (next + Metrics.descent(r.textPx) + Metrics.ascent(ink.countPx)).toFloat(), Ink.white, Roles.listCount.alpha)
                    }
                }
            }
        }
    }
    ink.status?.let {
        clipRect(0f, plan.top.toFloat(), w - ink.edge, (plan.top + plan.pitch).toFloat()) {
            word(it, x, (plan.top + ink.statusBase).toFloat(), Ink.white, Roles.quickplayHint.alpha)
        }
    }
    menu.thumbBar(ink, plan, s)?.let { thumb(it, menu.fade.at(now)) }
}

private fun Menu.thumbBar(ink: MenuInk, plan: MenuPlan, s: Scale): ThumbRect? {
    val n = items.size
    var bar: ThumbRect? = null
    if (form == MenuForm.Sheet && plan.maxFirst > plan.pin) {
        var total = 0L
        var above = 0L
        var most = 0L
        for (i in plan.pin until n) {
            val h = ink.rows[i].h
            total += h
            if (i < plan.first) above += h
            if (i < plan.maxFirst) most += h
        }
        bar = thumbOf(s, plan.top + plan.pinH, bottomPx, total - most, total, above, ink.ppu)
    }
    return bar
}
