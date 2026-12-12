package net.seilent.funekit.kit.saver.mv

import net.seilent.funekit.kit.saver.ms

internal enum class MvForm { Column, Row, Lead, BigRow }

internal enum class MvRole { Verse, Chorus }

internal class MvLayout(
    val form: MvForm,
    val size: Long,
    val moveMs: Long,
    val outMs: Long,
    val inMs: Long = 0L,
    val y: Long = 0L,
    val widen: Long = 0L,
    val widenMs: Long = 0L,
    val offsetEm: Long = 0L,
    val rules: Boolean = false,
    val lead: Long = 0L,
    val leadGap: Long = 0L,
    val fallback: MvClassic? = null,
) {
    val inTime = ms(inMs).toLong()
    val moveTime = ms(moveMs).toLong()
    val outTime = ms(outMs).toLong()
    val widenTime = ms(widenMs).toLong()
}

internal class MvRoleLayouts(val flat: MvClassic, val kana: MvClassic)

internal class MvTable(
    val row: MvLayout,
    val bigRow: MvLayout,
    val column: MvLayout,
    val lead: MvLayout,
    val verse: MvRoleLayouts,
    val chorus: MvRoleLayouts,
) {
    fun layout(id: MvClassic): MvLayout = when (id) {
        MvClassic.Row -> row
        MvClassic.BigRow -> bigRow
        MvClassic.Column -> column
        MvClassic.Lead -> lead
    }

    fun roleLayout(role: MvRole, kana: Boolean): MvClassic {
        val r = when (role) {
            MvRole.Verse -> verse
            MvRole.Chorus -> chorus
        }
        return if (kana) r.kana else r.flat
    }
}
