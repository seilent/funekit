package net.seilent.funekit.screens.host

import net.seilent.funekit.Scale
import net.seilent.funekit.gen.Tok
import net.seilent.funekit.kit.Menu
import net.seilent.funekit.px

class MenuHost {
    val menu = Menu()
    var act: (Int) -> Boolean = { false }
    var hold: ((Int) -> Boolean)? = null
    var scrim: () -> Boolean = { false }
}

fun frameMenu(menu: Menu, s: Scale) {
    menu.frame(px(Tok.statusTop + Tok.statusHeight, s.ppu), px(s.stdContentBottom, s.stdPpu))
}
