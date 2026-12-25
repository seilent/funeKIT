package net.seilent.funekit.kit.touch

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.withFrameMillis
import net.seilent.funekit.core.roundHalfUp
import net.seilent.funekit.gen.Tok
import net.seilent.funekit.kit.JumpScroll
import net.seilent.funekit.kit.motion.Curves
import net.seilent.funekit.kit.motion.lerp

@Composable
fun AimRunner(a: Aim, t: ListTouch) {
    DisposableEffect(a, t) {
        a.list = t
        onDispose {
            if (a.list === t) a.list = null
            if (!a.left) a.land()
        }
    }
    LaunchedEffect(a, t, a.runs, a.left) {
        if (!a.armed || a.left) return@LaunchedEffect
        val n = a.runs
        t.ease(a.to, a.jump, a.u)
        if (a.runs == n && !a.left) a.end()
    }
}

@Composable
fun AimRunner(key: Any, aims: Int, aimed: Int, aim: Int, t: ListTouch, done: (Int) -> Unit) {
    LaunchedEffect(key, aims) {
        if (aims <= aimed) return@LaunchedEffect
        try {
            t.ease(aim, stands = true)
        } finally {
            done(aims)
        }
    }
}

private suspend fun ListTouch.ease(to: Int, jump: JumpScroll? = null, u: Float = 1f, stands: Boolean = false) {
    if (jump == null && to == px && (scroll.over == 0f || scroll.returning)) return
    val n = cuts
    val end = checkNotNull(rows).max
    if (scroll.returning) freeze()
    if (jump != null) toPx(roundHalfUp(glide(jump.from * u, end)))
    val from = px + scroll.over
    val mine = ListAim(to)
    var t0 = -1L
    var e = 0L
    aim = mine
    try {
        while (if (jump != null) !jump.done(e) else e < Tok.motion_scroll) {
            if (scroll.dragging || moving || stands && pressed || cuts != n || aim !== mine) break
            withFrameMillis { at ->
                if (t0 < 0) t0 = at
                e = at - t0
                val q = if (jump != null) jump.at(e) * u else lerp(from, to.toFloat(), Curves.easeIn.at((e / Tok.motion_scroll).coerceIn(0f, 1f)))
                if (cuts == n && !(stands && pressed) && aim === mine) toPx(roundHalfUp(glide(q, end)))
            }
        }
    } finally {
        if (aim === mine) {
            aim = null
            loose()
        }
    }
}
