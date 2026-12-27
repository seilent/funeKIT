package net.seilent.funekit.kit

import android.annotation.TargetApi
import android.graphics.RenderNode
import android.os.Build
import android.view.View
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.unit.IntRect

private const val FULL = 255
private const val HALF = 0.5f

private fun alphaOf(level: Int): Float = if (level >= FULL) 1f else (level + HALF) / FULL

@TargetApi(Build.VERSION_CODES.Q)
internal class AndroidLights(private val view: View, n: Int) : Lights {
    private val nodes = List(n) { RenderNode("light$it") }
    private val held = IntArray(n)
    private val scope = CanvasDrawScope()

    private fun set(i: Int, level: Int) {
        held[i] = level
        nodes[i].setAlpha(alphaOf(level))
    }

    override fun DrawScope.ready(): Boolean = drawContext.canvas.nativeCanvas.isHardwareAccelerated

    override fun DrawScope.put(i: Int, box: IntRect, overlap: Boolean, level: Int, draw: DrawScope.() -> Unit) {
        val node = nodes[i]
        node.setPosition(box.left, box.top, box.right, box.bottom)
        node.setHasOverlappingRendering(overlap)
        set(i, level)
        val c = Canvas(node.beginRecording())
        try {
            scope.draw(this, layoutDirection, c, Size(box.width.toFloat(), box.height.toFloat())) {
                translate(-box.left.toFloat(), -box.top.toFloat(), draw)
            }
        } finally {
            node.endRecording()
        }
        drawContext.canvas.nativeCanvas.drawRenderNode(node)
    }

    override fun light(levels: IntArray) {
        var changed = false
        for (i in levels.indices) {
            if (levels[i] == held[i]) continue
            set(i, levels[i])
            changed = true
        }
        if (changed) view.parent?.onDescendantInvalidated(view, view)
    }
}
