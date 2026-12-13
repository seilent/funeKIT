package net.seilent.funekit.artist

data class LyricSources(
    val lrclib: Boolean = true,
    val netease: Boolean = false,
    val order: List<String> = ORDER,
    val plugins: Map<String, Boolean> = emptyMap(),
) {
    val ordered: List<String>
        get() = order.filter { on(it) }

    fun on(id: String): Boolean = when (id) {
        LRCLIB -> lrclib
        NETEASE -> netease
        else -> plugins[id] == true
    }

    fun moved(id: String, by: Int): LyricSources {
        val i = order.indexOf(id)
        val j = i + by
        if (i < 0 || j !in order.indices) return this
        return copy(order = order.toMutableList().apply { add(j, removeAt(i)) })
    }

    companion object {
        const val LRCLIB = "lrclib"
        const val NETEASE = "netease"
        val ORDER = listOf(LRCLIB, NETEASE)

        fun order(s: String?, base: List<String> = ORDER): List<String> {
            val known = (s ?: "").split(',').map { it.trim() }.filter { it in base }.distinct()
            return known + base.filter { it !in known }
        }
    }
}
