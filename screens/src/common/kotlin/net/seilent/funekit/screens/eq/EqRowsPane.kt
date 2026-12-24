package net.seilent.funekit.screens.eq

import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.takeWhile
import net.seilent.funekit.Roles
import net.seilent.funekit.api.engine.EQ_DEFAULT
import net.seilent.funekit.api.engine.EqLevels
import net.seilent.funekit.gen.Tok
import net.seilent.funekit.kit.Edges
import net.seilent.funekit.kit.GlowText
import net.seilent.funekit.kit.Ink
import net.seilent.funekit.kit.MenuForm
import net.seilent.funekit.kit.Metrics
import net.seilent.funekit.kit.RowGlow
import net.seilent.funekit.kit.Word
import net.seilent.funekit.kit.motion.Curves
import net.seilent.funekit.kit.pen64
import net.seilent.funekit.kit.penFloor
import net.seilent.funekit.kit.penPx
import net.seilent.funekit.kit.pressGlow
import net.seilent.funekit.kit.stack.DrawRecord
import net.seilent.funekit.kit.stack.Mark
import net.seilent.funekit.kit.stack.clipped
import net.seilent.funekit.kit.titleLines
import net.seilent.funekit.kit.valueLines
import net.seilent.funekit.kit.wideLine
import net.seilent.funekit.kit.word
import net.seilent.funekit.px
import net.seilent.funekit.screens.host.ENTRY_MAX
import net.seilent.funekit.screens.host.NAME_MAX
import net.seilent.funekit.screens.music.nowplaying.AdjustCol
import net.seilent.funekit.screens.music.nowplaying.AdjustHit
import net.seilent.funekit.screens.music.nowplaying.AdjustHud
import net.seilent.funekit.screens.settings.FieldPress
import net.seilent.funekit.screens.settings.FieldSheet
import net.seilent.funekit.screens.settings.RowAdjust
import net.seilent.funekit.screens.settings.RowPivot
import net.seilent.funekit.screens.settings.SettingSheet

private const val HALF = 2
private const val ON = "on"
private const val OFF = "off"
private const val PARAMETRIC = "parametric"
private const val GRAPHIC = "graphic"
private const val TYPE_VALUE = "type value"
private const val DELETE_ASK = "delete preset?"
private const val DELETE = "delete preset"
private const val UPDATE_ASK = "update preset?"
private const val UPDATE = "update preset"
private const val RENAME = "rename preset"
private const val TOO_MANY = "too many presets"
private const val RESET_ASK = "reset custom?"
private const val RESET = "reset custom"
private const val YES = "yes"
private const val NO = "no"
private const val NAME_TAKEN = "name taken"
private const val NAME_NOT_ALLOWED = "name not allowed"
private const val NOT_SAVED = "preset not saved"
private const val NOT_RENAMED = "preset not renamed"
private const val NOT_DELETED = "preset not deleted"
private const val GAIN = "gain"
private const val PEAK_GAIN = "peak gain"
private const val EQ_OFF_AT = "eq off at"
private const val EQ_OFF_DOP = "eq off for dop"
private const val DOP_TRIM10 = -5
private val fieldTitles = listOf("type", "frequency", GAIN, "q")

internal data class EqPaneLine(
    override val key: String,
    val kind: EqKind,
    val band: Int,
    val title: String,
    val value: String,
    val bandValue: EqBand?,
) : EqLine

internal class TitleInk(val words: List<Word>, val base: List<Int>, val wide64: Int)

internal class EqRowInk(
    override val height: Int,
    val ppu: Float,
    val title: TitleInk,
    val editTitle: TitleInk,
    val titleX64: Int,
    val titlePx: Int,
    val gap: Int,
    val value: List<Word>,
    val edit: List<Word>,
    val right64: Int,
    val valueBase: List<Int>,
    val accent: Color,
) : EqInk

private class Run(val was: Set<String>, private var at: Long) {
    private var ran = 0L
    var stopped = false
        private set

    fun age(now: Long): Long = if (stopped) ran else ran + maxOf(0L, now - at)

    fun stop(now: Long) {
        ran = age(now)
        stopped = true
    }

    fun go(now: Long) {
        at = now
        stopped = false
    }
}

private class Opened(val pivot: String, val slot: String, val acts: EqActs)

internal fun eqKey(slot: String, kind: EqKind, band: Int = -1): String = if (kind == EqKind.Band || kind == EqKind.Gain) "$slot:${kind.name}:$band" else "$slot:${kind.name}"

class EqRowsPane(private val header: String, private val rows: EqRows) : EqPane {
    override val pivots: State<List<RowPivot<EqLine>>> = derivedStateOf { rows.pivots.value.map { p -> RowPivot(p.name, linesOf(p)) } }
    private val owed = HashMap<String, Run>()
    private val runs = HashMap<String, Run>()
    private val gens = mutableStateMapOf<String, Int>()
    private var ppu = 0f
    private var open by mutableStateOf<Opened?>(null)
    private var cuts = 0

    private fun pivotNamed(name: String): EqPivot? = rows.pivots.value.firstOrNull { it.name == name }

    private fun pivotOf(slot: String): EqPivot? = rows.pivots.value.firstOrNull { it.slot == slot }

    private fun gen(name: String): Int = gens[name] ?: 0

    private fun titleOf(p: EqPivot, r: EqRow): String = r.title ?: when (r.kind) {
        EqKind.On -> header
        EqKind.Mode -> "mode"
        EqKind.Profile -> "profile"
        EqKind.Preset -> "preset"
        EqKind.SavePreset -> "save preset"
        EqKind.DeletePreset -> DELETE
        EqKind.RenamePreset -> RENAME
        EqKind.ExportPreset -> "export preset"
        EqKind.Import -> "import"
        EqKind.Preamp, EqKind.AutoPreamp -> "preamp"
        EqKind.Total -> "total"
        EqKind.Peak -> PEAK_GAIN
        EqKind.Band -> (r.band + 1).toString()
        EqKind.Gain -> p.gains.getOrNull(r.band)?.let { eqFreqText(eqGridMilliHz(it.grid), it.grid) } ?: ""
        EqKind.AddBand -> "add band"
        EqKind.RemoveBand -> "remove band"
        EqKind.ResetCustom -> RESET
        EqKind.UpdatePreset -> UPDATE
    }

    private fun valueOf(p: EqPivot, r: EqRow): String = when (r.kind) {
        EqKind.Preamp -> eqGainText(p.preamp10, false)
        EqKind.AutoPreamp -> eqGainText(p.autoPreamp10, false)
        EqKind.Band -> p.bands.getOrNull(r.band)?.let(::eqBandText) ?: ""
        EqKind.Gain -> p.gains.getOrNull(r.band)?.let { eqGainText(it.gain10, true) } ?: ""
        EqKind.RemoveBand -> p.bands.size.toString()
        EqKind.Total -> p.levels?.let { totalText(p, it) } ?: r.value
        EqKind.Peak -> p.levels?.let { peakText(it) } ?: r.value
        else -> r.value
    }

    private fun totalText(p: EqPivot, l: EqLevels): String = l.totalOff ?: when {
        eqOff(l, p.correction) -> "$EQ_OFF_AT ${eqCapText(l)}"
        l.dop -> EQ_OFF_DOP
        l.level == 1 -> eqGainText(p.preamp10, false)
        else -> l.preamp10?.let { eqGainText(it, false) } ?: ""
    }

    private fun peakText(l: EqLevels): String = when {
        l.level == CAP_OFF -> eqGainText(0, true)
        l.level == 1 -> l.alonePeak10?.let { eqGainText(it, true) } ?: ""
        l.dop -> eqGainText(DOP_TRIM10 * l.dopTrim, true)
        else -> l.peak10?.let { eqGainText(it, true) } ?: ""
    }

    private fun peakLine(p: EqPivot): String {
        val l = p.levels ?: return ""
        if (p.rows.none { it.kind == EqKind.Peak }) return ""
        if (eqOff(l, p.correction)) return totalText(p, l)
        val v = peakText(l)
        return if (v.isEmpty()) "" else "$PEAK_GAIN $v"
    }

    private fun linesOf(p: EqPivot): List<EqPaneLine> = p.rows.map { r ->
        EqPaneLine(eqKey(p.slot, r.kind, r.band), r.kind, r.band, titleOf(p, r), valueOf(p, r), if (r.kind == EqKind.Band) p.bands.getOrNull(r.band) else null)
    }

    private fun keysOf(name: String): Set<String> = pivotNamed(name)?.let { p -> p.rows.map { eqKey(p.slot, it.kind, it.band) }.toSet() } ?: emptySet()

    private fun listed(p: EqPivot, l: EqPaneLine): Boolean = p.rows.any { it.kind == l.kind && it.band == l.band }

    private fun numberOf(p: EqPivot, l: EqPaneLine): Int? {
        if (!listed(p, l)) return null
        return when (l.kind) {
            EqKind.Preamp -> p.preamp10
            EqKind.Gain -> p.gains.getOrNull(l.band)?.gain10
            else -> null
        }
    }

    private fun shownText(p: EqPaneLine, m: EqMeasure): String {
        val b = p.bandValue
        if (p.kind == EqKind.Band && b != null) return eqBandText(b)
        if (p.value.isEmpty()) return p.value
        val l = m.rows.valueLines(p.title, p.value, true)
        return if (l.size == HALF) l[0] + "\n" + l[1] else p.value
    }

    override fun ink(line: EqLine, m: EqMeasure): EqInk {
        val l = line as EqPaneLine
        val s = m.s
        val r = m.rows
        ppu = s.ppu
        val ts = r.titleStyle
        val vs = r.lightStyle
        val bs = r.boldStyle
        val value = shownText(l, m)
        val lines = if (value.isEmpty()) emptyList() else value.split('\n')
        val gap = px(Tok.eqValueGap, s.ppu)
        fun split(bold: Boolean): List<String> {
            if (lines.size != 1) return listOf(l.title)
            val left = penFloor(r.right64 - r.value64(value, bold))
            fun collides(t: String) = penFloor(r.left64 + r.title64(t)) + gap > left
            if (!collides(l.title)) return listOf(l.title)
            val tl = r.titleLines(l.title, listOf(value), true)
            return if (collides(r.wideLine(tl))) listOf(l.title) else tl
        }
        val h = r.pitch
        val asc = Metrics.ascent(r.titlePx)
        val desc = Metrics.descent(r.titlePx)
        val base = (h - asc - desc) / HALF + asc
        fun titleInk(tl: List<String>): TitleInk {
            val tpitch = if (tl.size < HALF) 0 else px(Tok.settingsTitlePitch, s.ppu)
            val tbase = (h - asc - tpitch - desc) / HALF + asc
            return TitleInk(tl.map { m.text.word(it, Roles.pageRowTitle, ts, m.fonts, m.density, m.covers, m.s.board.fontHanMinPx) }, tl.indices.map { tbase + it * tpitch }, r.left64 + r.title64(r.wideLine(tl)))
        }
        val light = split(false)
        val bold = split(true)
        val title = titleInk(light)
        val bases = if (lines.size == HALF) {
            val vasc = Metrics.ascent(r.valuePx)
            val p = px(Tok.saverAlbumPitch, s.ppu)
            val b0 = (h - vasc - p - Metrics.descent(r.valuePx)) / HALF + vasc
            listOf(b0, b0 + p)
        } else {
            listOf(base)
        }
        return EqRowInk(
            h,
            s.ppu,
            title,
            if (bold == light) title else titleInk(bold),
            r.left64,
            r.titlePx,
            gap,
            lines.map { m.text.word(it, Roles.settingsValue, vs, m.fonts, m.density, m.covers, m.s.board.fontHanMinPx) },
            lines.map { m.text.word(it, Roles.settingsValue, bs, m.fonts, m.density, m.covers, m.s.board.fontHanMinPx) },
            r.right64,
            bases,
            m.accent,
        )
    }

    override fun DrawScope.line(line: EqLine, ink: EqInk, look: EqLook, glow: RowGlow?, rec: DrawRecord?, name: String) {
        val k = ink as EqRowInk
        val e = look.enter
        val l = look.look
        val shift = e.shift
        val t = if (l.edit) k.editTitle else k.title
        if (glow != null) {
            val texts = t.words.indices.map { GlowText(t.words[it], k.titleX64 + shift, t.base[it], k.titlePx) }
            val edges = Edges(0, 0, size.width.toInt(), k.height)
            pressGlow(glow.glow, texts, edges, k.ppu, glow.level)
            rec?.box("$name.glow", Mark.Glow, Rect(edges.x0.toFloat(), edges.y0.toFloat(), edges.x1.toFloat(), edges.y1.toFloat()), glow.level)
        }
        val tx = penPx(k.titleX64 + shift)
        val ta = l.title * e.alpha
        for (i in t.words.indices) {
            word(t.words[i], tx, t.base[i].toFloat(), Ink.white, ta)
            rec?.word("$name.title$i", t.words[i], tx, t.base[i].toFloat(), ta)
        }
        if (k.value.isEmpty()) return
        val words = if (l.edit) k.edit else k.value
        val color = if (l.edit) k.accent else Ink.white
        val slot = penFloor(t.wide64 + shift) + k.gap
        val va = l.value * e.alpha
        clipped(rec, slot.toFloat(), 0f, size.width, k.height.toFloat()) {
            for (i in words.indices) {
                val x = penPx(k.right64 + shift - pen64(words[i].width))
                word(words[i], x, k.valueBase[i].toFloat(), color, va)
                rec?.word("$name.value$i", words[i], x, k.valueBase[i].toFloat(), va, color)
            }
        }
    }

    override fun enter(pivot: String, line: EqLine, now: Long): RowEnter {
        val o = owed[pivot]
        if (o != null && line.key !in o.was) {
            owed.remove(pivot)
            runs[pivot] = o
        }
        val run = runs[pivot] ?: return RowEnter.Rest
        if (line.key in run.was) return RowEnter.Rest
        val t = run.age(now).toFloat() / Tok.motion_listChange
        if (t >= 1f) return RowEnter.Rest
        val a = Curves.easeOut.at(t)
        return RowEnter(a, pen64((1 - a) * Tok.motion_listChangeShift, ppu))
    }

    override fun moving(now: Long): Boolean {
        owed.values.removeAll { it.age(now) >= Tok.motion_listChange }
        runs.values.removeAll { it.age(now) >= Tok.motion_listChange }
        return owed.values.any { !it.stopped } || runs.values.any { !it.stopped }
    }

    override fun opened() {
        for (n in gens.keys + rows.pivots.value.map { it.name }) gens[n] = gen(n) + 1
        owed.clear()
        runs.clear()
        open = null
    }

    internal fun cut() {
        cuts++
    }

    override fun left(pivot: String) {
        gens[pivot] = gen(pivot) + 1
        owed.remove(pivot)
        val o = open
        if (o != null && o.pivot == pivot) {
            open = null
            o.acts.close()
        }
    }

    private fun send(acts: EqActs, name: String, enters: Boolean, call: suspend () -> EqOutcome, after: suspend (EqOutcome) -> Unit = {}) {
        owed.remove(name)?.let { if (!it.was.containsAll(keysOf(name))) runs[name] = it }
        if (enters) owed[name] = Run(keysOf(name), acts.now())
        acts.launch {
            val r = call()
            if (r == EqOutcome.NoSpace) acts.toast(TOO_MANY, "")
            after(r)
        }
    }

    private fun showSheet(p: EqPivot, acts: EqActs, sheet: SettingSheet, pick: (Int) -> Boolean, keep: Boolean = false, closed: () -> Unit): Boolean {
        val o = Opened(p.name, p.slot, acts)
        val shown = acts.sheet(
            sheet,
            { i -> pick(i).also { if (it && open === o) open = null } },
            {
                if (open === o) open = null
                closed()
            },
            keep,
        )
        if (!shown) return false
        open = o
        acts.launch {
            snapshotFlow { (open === o) to (pivotOf(o.slot) != null) }.first { (still, here) -> !still || !here }
            if (open === o) {
                open = null
                o.acts.close()
            }
        }
        return true
    }

    override fun tap(pivot: String, line: EqLine, acts: EqActs): Boolean {
        val l = line as? EqPaneLine ?: return false
        val p = pivotNamed(pivot) ?: return false
        return when (l.kind) {
            EqKind.On, EqKind.Mode, EqKind.Profile, EqKind.Preset -> pick(p, l, acts)
            EqKind.Preamp, EqKind.Gain -> acts.adjust { hud, end -> PaneAdjust(p.name, p.slot, l, hud, end, acts) }
            EqKind.Band -> l.band in p.bands.indices && acts.fields(BandSheet(p.name, p.slot, l.band, acts))
            EqKind.AddBand -> {
                add(p, acts)
                true
            }
            EqKind.RemoveBand -> {
                remove(p, acts)
                true
            }
            EqKind.SavePreset -> {
                lateinit var saved: EqSaved
                send(acts, p.name, false, { rows.save(p.slot).also { saved = it }.outcome }) { r ->
                    when (r) {
                        EqOutcome.Done, EqOutcome.Stale, EqOutcome.Refused, EqOutcome.NoSpace -> Unit
                        else -> acts.toast(NOT_SAVED, saved.name)
                    }
                }
                true
            }
            EqKind.DeletePreset -> delete(p, acts)
            EqKind.ResetCustom -> reset(p, acts)
            EqKind.RenamePreset -> presetOf(p)?.let { (key, name) -> rename(p, key, name, name, acts) } ?: false
            EqKind.Import -> {
                rows.import(p.slot)
                true
            }
            EqKind.ExportPreset -> {
                rows.export(p.slot)
                true
            }
            EqKind.UpdatePreset -> update(p, l.value, acts)
            EqKind.AutoPreamp, EqKind.Total, EqKind.Peak -> false
        }
    }

    override fun hold(pivot: String, line: EqLine, acts: EqActs): Boolean {
        val l = line as? EqPaneLine ?: return false
        if (l.kind != EqKind.Preamp && l.kind != EqKind.Gain) return false
        val p = pivotNamed(pivot) ?: return false
        if (!rows.hasEntry(p.slot)) return false
        if (numberOf(p, l) == null) return false
        val g = gen(p.name)
        return showSheet(
            p,
            acts,
            SettingSheet(MenuForm.Sheet, l.title, listOf(TYPE_VALUE), lift = true),
            {
                acts.handOff()
                if (gen(p.name) == g && pivotOf(p.slot) != null) valueEntry(p.name, p.slot, l, acts)?.let(rows::entry)
                false
            },
            keep = true,
        ) {}
    }

    private fun pick(p: EqPivot, l: EqPaneLine, acts: EqActs): Boolean {
        val choices = when (l.kind) {
            EqKind.On -> listOf(EqChoice(ON, ON), EqChoice(OFF, OFF))
            EqKind.Mode -> listOf(EqChoice(PARAMETRIC, PARAMETRIC), EqChoice(GRAPHIC, GRAPHIC))
            else -> rows.choices(p.slot, l.kind)
        }
        val title = if ((l.kind == EqKind.Profile || l.kind == EqKind.Preset) && p.headset != null) "${l.title} ${p.headset}" else l.title
        val cur = rows.current(p.slot, l.kind)
        val at = choices.indexOfFirst { it.key == cur }
        val sheet = SettingSheet(MenuForm.Sheet, title, choices.map { it.label }, mixed = choices.map { '/' in it.key }, focus = maxOf(at, 0), mark = at, wrap = true, lift = true)
        return showSheet(p, acts, sheet, { i ->
            val c = choices.getOrNull(i)
            if (c != null && c.key != rows.current(p.slot, l.kind)) {
                send(acts, p.name, false, {
                    when (l.kind) {
                        EqKind.On -> rows.on(p.slot, c.key == ON)
                        EqKind.Mode -> rows.mode(p.slot, c.key == GRAPHIC)
                        else -> rows.pick(p.slot, l.kind, c.key)
                    }
                })
            }
            true
        }) {}
    }

    private fun add(p: EqPivot, acts: EqActs) {
        val n = p.bands.size
        val t0 = p.target
        val g = gen(p.name)
        val c = cuts
        send(acts, p.name, true, { rows.add(p.slot, freshBand) }) { r ->
            if (r != EqOutcome.Done || gen(p.name) != g) return@send
            acts.focus(eqKey(p.slot, EqKind.Band, n))
            val q = snapshotFlow { pivotOf(p.slot)?.takeIf { gen(p.name) == g } }.first { q -> q == null || q.target != t0 || q.bands.size > n }
            if (q != null && q.target == t0 && q.bands.size > n && cuts == c) {
                val sheet = BandSheet(q.name, q.slot, n, acts)
                if (acts.fields(sheet)) sheet.stopRuns()
            }
        }
    }

    private fun remove(p: EqPivot, acts: EqActs) {
        val left = p.bands.size - 1
        val g = gen(p.name)
        send(acts, p.name, true, { rows.remove(p.slot) }) { r ->
            if (r == EqOutcome.Done && gen(p.name) == g) acts.focus(eqKey(p.slot, if (left > 1) EqKind.RemoveBand else EqKind.AddBand))
        }
    }

    private fun presetOf(p: EqPivot): Pair<String, String>? {
        val kind = if (p.rows.any { it.kind == EqKind.Preset }) EqKind.Preset else EqKind.Profile
        val cur = rows.current(p.slot, kind) ?: return null
        val key = if (cur == EQ_DEFAULT) p.defaultKey ?: return null else cur
        return key to (rows.choices(p.slot, kind).firstOrNull { it.key == key }?.label ?: key)
    }

    private fun delete(p: EqPivot, acts: EqActs): Boolean {
        val (key, name) = presetOf(p) ?: return false
        return showSheet(p, acts, SettingSheet(MenuForm.Dlg, DELETE_ASK, listOf(YES, NO), focus = 1, confirm = true), { i ->
            if (i == 0) {
                send(acts, p.name, false, { rows.delete(p.slot, key) }) { r -> if (r == EqOutcome.Failed) acts.toast(NOT_DELETED, name) }
            }
            true
        }) {}
    }

    private fun update(p: EqPivot, name: String, acts: EqActs): Boolean {
        val items = listOf(name, YES, NO)
        return showSheet(p, acts, SettingSheet(MenuForm.Dlg, UPDATE_ASK, items, lead = 1, mixedRow = 0, focus = items.lastIndex, confirm = true, wrapLead = true, readLead = true), { i ->
            if (i == 1) {
                send(acts, p.name, false, { rows.update(p.slot, name) }) { r -> if (r == EqOutcome.Refused || r == EqOutcome.Failed) acts.toast(NOT_SAVED, name) }
            }
            true
        }) {}
    }

    private fun reset(p: EqPivot, acts: EqActs): Boolean =
        showSheet(p, acts, SettingSheet(MenuForm.Dlg, RESET_ASK, listOf(YES, NO), focus = 1, confirm = true), { i ->
            if (i == 0) send(acts, p.name, false, { rows.resetCustom(p.slot) })
            true
        }) {}

    private fun rename(p: EqPivot, key: String, name: String, start: String, acts: EqActs, g: Int = gen(p.name)): Boolean {
        if (!rows.hasEntry(p.slot)) return false
        return rows.entry(
            EqEntry(RENAME, start, true, "", "", 0, 1, NAME_MAX, { rows.renameRefusal(p.slot, key, it) }, { text ->
                if (text != name && pivotOf(p.slot) != null && gen(p.name) == g) {
                    send(acts, p.name, false, { rows.rename(p.slot, key, text) }) { r ->
                        when (r) {
                            EqOutcome.NameTaken -> {
                                acts.toast(RENAME, NAME_TAKEN)
                                if (gen(p.name) == g) rename(p, key, name, text, acts, g)
                            }
                            EqOutcome.NameNotAllowed -> {
                                acts.toast(RENAME, NAME_NOT_ALLOWED)
                                if (gen(p.name) == g) rename(p, key, name, text, acts, g)
                            }
                            EqOutcome.Failed -> acts.toast(NOT_RENAMED, name)
                            else -> Unit
                        }
                    }
                }
            }),
        )
    }

    private fun sendNumber(acts: EqActs, name: String, slot: String, l: EqPaneLine, v: Int) =
        send(acts, name, true, { if (l.kind == EqKind.Preamp) rows.preamp(slot, v) else rows.gain(slot, l.band, v) })

    private fun valueEntry(name: String, slot: String, l: EqPaneLine, acts: EqActs): EqEntry? {
        val p = pivotOf(slot) ?: return null
        val v = numberOf(p, l) ?: return null
        val pre = l.kind == EqKind.Preamp
        val g = gen(name)
        return EqEntry(
            if (l.kind == EqKind.Gain) GAIN else l.title,
            eqEntryText(EqField.Gain, v),
            false,
            "-.",
            "db",
            1,
            1,
            ENTRY_MAX,
            { if (eqParse(EqField.Gain, pre, it) == null) eqRangeText(EqField.Gain, pre) else null },
            { text ->
                val n = eqParse(EqField.Gain, pre, text)
                val q = pivotOf(slot)
                if (n != null && q != null && gen(name) == g && numberOf(q, l) != null) sendNumber(acts, name, slot, l, n)
            },
        )
    }

    private inner class PaneAdjust(
        private val name: String,
        private val slot: String,
        private val l: EqPaneLine,
        override val hud: AdjustHud,
        private val end: (Boolean) -> Unit,
        private val acts: EqActs,
    ) : RowAdjust {
        override val key: String = l.key
        private val pre = l.kind == EqKind.Preamp
        private lateinit var snap: EqSnap
        private var done = false

        private fun here(): EqPivot? = pivotOf(slot)

        private fun cols(v: Int) = listOf(AdjustCol(eqEntryText(EqField.Gain, v), if (pre) "preamp db" else "gain db", !eqAtEnd(EqField.Gain, pre, v, 1), !eqAtEnd(EqField.Gain, pre, v, -1)))

        private fun line2(p: EqPivot, v: Int): String {
            if (pre && p.peak != null) return p.peak
            val peak = if (pre) peakLine(p) else ""
            return peak.ifEmpty { "${l.title} ${eqGainText(v, !pre)}" }
        }

        override fun open(now: Long): Boolean {
            val p = pivotOf(slot) ?: return false
            val v = numberOf(p, l) ?: return false
            snap = rows.snapshot(slot)
            hud.open(now, cols(v), "$header ${p.name}", line2(p, v))
            return true
        }

        override fun tap(h: AdjustHit) {
            val d = when (h) {
                AdjustHit.Exit -> {
                    end(false)
                    return
                }
                AdjustHit.Up0 -> 1
                AdjustHit.Down0 -> -1
                else -> return
            }
            step(d, false)
        }

        override fun key(d: Int): Boolean {
            if (!hud.shown || hud.hiding) return false
            step(d, true)
            return true
        }

        private fun step(d: Int, coarse: Boolean) {
            val p = here() ?: return
            val v = numberOf(p, l) ?: return
            val n = eqStepGain(v, d, pre, coarse)
            if (n == v) return
            sendNumber(acts, name, slot, l, n)
            hud.set(cols(n), line2(p, n))
        }

        override fun back() {
            revert()
            end(false)
        }

        override fun number(side: Int): Boolean {
            if (!rows.hasEntry(slot)) return false
            val e = valueEntry(name, slot, l, acts) ?: return false
            end(true)
            return rows.entry(e)
        }

        override fun revert() {
            send(acts, name, false, { rows.restore(slot, snap) })
        }

        override fun finish() {
            done = true
        }

        override fun landed() {
            if (done) return
            val p = here()
            val v = p?.let { numberOf(it, l) }
            if (p == null || v == null) {
                done = true
                end(false)
                return
            }
            hud.set(cols(v), line2(p, v))
        }
    }

    private inner class BandSheet(
        private val name: String,
        private val slot: String,
        private val n: Int,
        private val acts: EqActs,
    ) : FieldSheet {
        override val hud = AdjustHud()
        override val title: String = (n + 1).toString()
        override val items: List<String> = fieldTitles
        private var live by mutableIntStateOf(-1)
        private lateinit var snap: EqSnap
        private var last: EqBand? = null
        private val gen0 = gen(name)
        private var held: List<Run> = emptyList()

        fun stopRuns() {
            held = listOfNotNull(owed[name], runs[name]).onEach { it.stop(acts.now()) }
        }

        private fun band(): EqBand? = pivotOf(slot)?.bands?.getOrNull(n)?.also { last = it }

        private fun fieldOf(i: Int): EqField = EqField.entries[i]

        private fun numberOf(b: EqBand, f: EqField): Int = when (f) {
            EqField.Type -> b.type.ordinal
            EqField.Freq -> b.milliHz
            EqField.Gain -> b.gain10
            EqField.Q -> b.q100
        }

        private fun sendField(f: EqField, v: Int, enters: Boolean = false) = send(acts, name, enters, { rows.band(slot, n, f, v) })

        private fun bandWith(b: EqBand, f: EqField, v: Int): EqBand = when (f) {
            EqField.Type -> b.copy(type = EqBandType.entries[v])
            EqField.Freq -> b.copy(milliHz = v, grid = eqGridOf(v))
            EqField.Gain -> b.copy(gain10 = v)
            EqField.Q -> b.copy(q100 = v)
        }

        override fun values(): List<String> {
            val b = band() ?: last ?: return items.map { "" }
            return listOf(eqTypeText(b.type, false), eqFreqText(b.milliHz, b.grid), eqGainText(b.gain10, true), eqQText(b.q100))
        }

        override fun field(): Int = live

        override fun press(i: Int): FieldPress {
            val b = band() ?: return FieldPress.None
            val f = fieldOf(i)
            snap = rows.snapshot(slot)
            live = i
            if (f != EqField.Type) return FieldPress.Field
            val types = pivotOf(slot)?.types ?: EqBandType.entries
            val at = types.indexOf(b.type)
            return FieldPress.Choice(SettingSheet(MenuForm.Sheet, fieldTitles[0], types.map { eqTypeText(it, false) }, focus = if (at < 0) minOf(1, types.lastIndex) else at, mark = at, wrap = true))
        }

        override fun pickLive(i: Int) {
            endField()
        }

        override fun choose(i: Int) {
            val t = pivotOf(slot)?.types?.getOrNull(i)
            val b = band()
            if (t != null && b != null && t != b.type) sendField(EqField.Type, t.ordinal)
            live = -1
        }

        private fun cols(f: EqField, v: Int): List<AdjustCol> {
            val label = when (f) {
                EqField.Freq -> "frequency hz"
                EqField.Gain -> "gain db"
                else -> "q"
            }
            return listOf(AdjustCol(eqEntryText(f, v), label, !eqAtEnd(f, false, v, 1), !eqAtEnd(f, false, v, -1)))
        }

        override fun adjust(now: Long): Boolean {
            if (live < 1 || hud.shown) return false
            val b = band() ?: return false
            val i = live
            val f = fieldOf(i)
            hud.open(now, cols(f, numberOf(b, f)), "band ${n + 1}", eqBandText(b))
            acts.launch {
                snapshotFlow { (hud.shown && live == i) to band() }.takeWhile { it.first }.collect { (_, v) -> if (v != null) hud.set(cols(f, numberOf(v, f)), eqBandText(v)) }
            }
            return true
        }

        override fun tap(h: AdjustHit) {
            val d = when (h) {
                AdjustHit.Exit -> {
                    endField()
                    return
                }
                AdjustHit.Up0 -> 1
                AdjustHit.Down0 -> -1
                else -> return
            }
            step(d, false)
        }

        override fun key(d: Int): Boolean {
            if (!hud.shown || hud.hiding) return false
            step(d, true)
            return true
        }

        private fun step(d: Int, coarse: Boolean) {
            val b = band() ?: return
            if (live < 1) return
            val f = fieldOf(live)
            val v = numberOf(b, f)
            val next = when (f) {
                EqField.Freq -> eqStepFreq(b.milliHz, b.grid, d, coarse)
                EqField.Gain -> eqStepGain(v, d, false, coarse)
                else -> eqStepQ(v, d, coarse)
            }
            if (next == v) return
            sendField(f, next)
            hud.set(cols(f, next), eqBandText(bandWith(b, f, next)))
        }

        private fun endField() {
            live = -1
            hud.dismiss()
        }

        private fun drop() {
            if (live < 0) return
            send(acts, name, false, { rows.restore(slot, snap) })
            endField()
        }

        override fun back(): Boolean {
            if (live < 0) return false
            drop()
            return true
        }

        override fun typed(i: Int): Boolean = rows.hasEntry(slot) && i in 1 until items.size

        private fun entryFor(i: Int, adjust: Boolean): EqEntry? {
            val b = band() ?: return null
            val f = fieldOf(i)
            return EqEntry(
                fieldTitles[i],
                eqEntryText(f, numberOf(b, f)),
                false,
                when (f) {
                    EqField.Gain -> "-."
                    EqField.Q -> "."
                    else -> ""
                },
                when (f) {
                    EqField.Freq -> "hz"
                    EqField.Gain -> "db"
                    else -> ""
                },
                digitsOf(f),
                1,
                ENTRY_MAX,
                { if (eqParse(f, false, it) == null) eqRangeText(f, false) else null },
                { text ->
                    val v = eqParse(f, false, text)
                    if (v != null && band() != null && gen(name) == gen0) sendField(f, v, true)
                },
                reopen = true,
                adjust = adjust,
            )
        }

        override fun hold(i: Int): Boolean {
            drop()
            return entryFor(i, false)?.let(rows::entry) == true
        }

        override fun holdNumber(): Boolean {
            if (!hud.shown) return false
            val i = live
            endField()
            return entryFor(i, true)?.let(rows::entry) == true
        }

        override fun scrim(): Boolean {
            if (live < 0) return false
            drop()
            return true
        }

        override fun gone(): Boolean {
            val p = pivotOf(slot)
            return p == null || n >= p.bands.size
        }

        override fun dismiss() {
            drop()
            hud.dismiss()
            held.forEach { it.go(acts.now()) }
            held = emptyList()
        }
    }
}
