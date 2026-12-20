package net.seilent.funekit.kit.touch

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.withFrameMillis
import net.seilent.funekit.core.roundHalfUp
import net.seilent.funekit.gen.Tok
import net.seilent.funekit.kit.motion.Curves
import net.seilent.funekit.kit.motion.lerp

@Composable
fun AimRunner(key: Any, aims: Int, aimed: Int, aim: Int, t: ListTouch, done: (Int) -> Unit) {
    LaunchedEffect(key, aims) {
        if (aims <= aimed) return@LaunchedEffect
        val cuts = t.cuts
        val from = t.px.toFloat()
        val to = aim.toFloat()
        val d = Tok.motion_scroll
        var t0 = -1L
        var e = 0f
        val mine = ListAim(aim)
        t.aim = mine
        try {
            while (e < d) {
                if (t.scroll.dragging || t.moving || t.pressed || t.cuts != cuts || t.aim !== mine) break
                withFrameMillis { at ->
                    if (t0 < 0) t0 = at
                    e = (at - t0).toFloat()
                    if (t.cuts == cuts && !t.pressed && t.aim === mine) t.toPx(roundHalfUp(lerp(from, to, Curves.easeIn.at((e / d).coerceIn(0f, 1f)))))
                }
            }
        } finally {
            if (t.aim === mine) t.aim = null
            done(aims)
        }
    }
}
