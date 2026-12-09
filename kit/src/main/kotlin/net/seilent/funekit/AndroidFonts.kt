package net.seilent.funekit

import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily

internal class AndroidFonts : KitFonts {
    override val selawik by lazy { FontFamily(Weight.entries.map { Font(file(it), Fonts.weight(it)) }) }
    override val cjk by lazy { FontFamily(Font(R.font.notosanshans_demilight)) }
    override val hangul by lazy { FontFamily(Font(R.font.nanumgothic_bold)) }
    override val serif by lazy { FontFamily(Font(R.font.notoserifjp)) }

    private fun file(w: Weight): Int = when (w) {
        Weight.Light -> R.font.selawkl
        Weight.SemiLight -> R.font.selawksl
        Weight.Regular -> R.font.selawk
        Weight.Bold -> R.font.selawkb
    }
}
