package net.seilent.funekit.kit.saver.mv

import net.seilent.funekit.fx
import net.seilent.funekit.gen.Tok

private const val TWO = 2L

internal enum class MvClassic { Row, BigRow, Column, Lead }

internal val mvClassic = MvTable(
    row = MvLayout(
        form = MvForm.Row,
        y = fx(Tok.mvSmallY),
        size = fx(Tok.mvLyric),
        inMs = fx(Tok.motion_mvSmallIn),
        moveMs = fx(Tok.motion_saverWordFadeIn),
        outMs = fx(Tok.motion_mvOut),
        widen = fx(Tok.mvWiden),
        widenMs = fx(Tok.motion_mvWiden),
    ),
    bigRow = MvLayout(
        form = MvForm.BigRow,
        y = fx(Tok.mvBigY),
        size = fx(Tok.mvChorus),
        moveMs = fx(Tok.motion_saverWordFadeIn),
        outMs = fx(Tok.motion_mvOut),
    ),
    column = MvLayout(
        form = MvForm.Column,
        size = fx(Tok.mvLyric),
        fallback = MvClassic.Row,
        inMs = fx(Tok.motion_mvScatterIn),
        moveMs = fx(Tok.motion_mvScatterMove),
        outMs = fx(Tok.motion_mvOut),
        offsetEm = fx(Tok.mvScatter),
        rules = true,
    ),
    lead = MvLayout(
        form = MvForm.Lead,
        size = fx(Tok.mvLyric),
        lead = fx(Tok.mvLead),
        leadGap = fx(Tok.mvLeadGap),
        fallback = MvClassic.BigRow,
        inMs = fx(Tok.motion_mvLeadStep),
        moveMs = TWO * fx(Tok.motion_mvLeadStep),
        outMs = fx(Tok.motion_mvOut),
    ),
    verse = MvRoleLayouts(flat = MvClassic.Row, kana = MvClassic.Column),
    chorus = MvRoleLayouts(flat = MvClassic.BigRow, kana = MvClassic.Lead),
)
