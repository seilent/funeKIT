package net.seilent.funekit.screens.eq

import net.seilent.funekit.screens.settings.RowPivot
import net.seilent.funekit.screens.settings.RowTurn
import net.seilent.funekit.screens.settings.RowsPage

class EqModel(entry: Long, page: EqId) : RowsPage<EqLine>(entry, page) {
    val id: EqId = page
    internal var left: (String) -> Unit = {}
    internal var turns: (String, List<EqLine>) -> RowTurn? = { _, _ -> null }
    private var owed: String? = null

    override fun keyOf(r: EqLine): String = r.key

    override fun accept(v: List<RowPivot<EqLine>>) {
        val keys = v.flatMap { p -> p.rows.map { it.key } }
        require(keys.size == keys.toSet().size) { "an eq page lists each key once" }
        require(v.size == v.map { it.name }.toSet().size) { "an eq page names each pivot once" }
    }

    override fun moved(from: String, landing: Boolean) {
        stopAim()
        val pn = pane
        pn.px = 0
        pn.key = null
        setFocus(pn, rows(pivot), 0, 0L, false)
        if (landing) owed = from else left(from)
    }

    override fun turn(v: RowPivot<EqLine>): RowTurn? = turns(v.name, v.rows)

    override val listView: Boolean get() = true

    internal fun leave() {
        val from = owed ?: return
        owed = null
        left(from)
    }

    override fun state(): List<Any> = super.state().take(1)
}
