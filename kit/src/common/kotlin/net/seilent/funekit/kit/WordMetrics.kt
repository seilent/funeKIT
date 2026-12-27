package net.seilent.funekit.kit

import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.Density

internal interface WordFace

internal interface WordMetrics {
    fun face(style: TextStyle, fonts: FontFamily.Resolver, d: Density): WordFace
    fun flat(f: WordFace): WordFace
    fun spaced(f: WordFace, letterSpacing: Float): WordFace
    fun scaled(f: WordFace, em: Float): WordFace
    fun size(f: WordFace): Float
    fun letterSpacing(f: WordFace): Float
    fun key(f: WordFace): Any
    fun ink(f: WordFace, s: String, start: Int, end: Int): Rect
    fun markInk(f: WordFace, s: String, rtl: Boolean, mark: String): Rect
    fun picture(f: WordFace, s: String, letters: Rect, rtl: Boolean? = null, mark: String = ""): Rect = Rect.Zero
    fun advance(f: WordFace, s: String, start: Int, end: Int, ctxStart: Int, ctxEnd: Int, rtl: Boolean, offset: Int): Float
    fun measure(f: WordFace, s: String): Float
}
