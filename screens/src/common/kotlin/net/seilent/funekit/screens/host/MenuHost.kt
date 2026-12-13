package net.seilent.funekit.screens.host

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import net.seilent.funekit.Scale
import net.seilent.funekit.gen.Tok
import net.seilent.funekit.kit.Menu
import net.seilent.funekit.px

class MenuHost {
    val menu = Menu()
    var act: (Int) -> Boolean = { false }
    var hold: ((Int) -> Boolean)? = null
    var scrim: () -> Boolean = { false }
    var status: (() -> Unit)? by mutableStateOf(null)
}

fun frameMenu(menu: Menu, s: Scale) {
    menu.frame(px(Tok.statusTop + Tok.statusHeight, s.ppu), px(s.stdContentBottom, s.stdPpu))
}
