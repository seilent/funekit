package net.seilent.funekit

import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontSynthesis
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextMotion
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.TextUnitType

private const val SEMI_LIGHT = 350
private const val STEM_UPEM = 2048L
private const val STEM_LIGHT = 92L
private const val STEM_REGULAR = 164L
private const val STEM_BOLD = 316L
private const val STEM_SEMI = 128L

object Fonts {
    val selawik = FontFamily(Weight.entries.map { Font(file(it), weight(it)) })
    val cjk = FontFamily(Font(R.font.notosanshans_demilight))
    val hangul = FontFamily(Font(R.font.nanumgothic_bold))
    val serif = FontFamily(Font(R.font.notoserifjp))

    fun file(w: Weight): Int = when (w) {
        Weight.Light -> R.font.selawkl
        Weight.SemiLight -> R.font.selawksl
        Weight.Regular -> R.font.selawk
        Weight.Bold -> R.font.selawkb
    }

    fun weight(w: Weight): FontWeight = when (w) {
        Weight.Light -> FontWeight.Light
        Weight.SemiLight -> FontWeight(SEMI_LIGHT)
        Weight.Regular -> FontWeight.Normal
        Weight.Bold -> FontWeight.Bold
    }

    fun stem(w: Weight, px: Int, minStem: Long): Weight {
        var x = w
        while ((x == Weight.Light || x == Weight.SemiLight) && stemOf(x) * fxInt(px) / STEM_UPEM < minStem)
            x = if (x == Weight.Light) Weight.SemiLight else Weight.Regular
        return x
    }

    private fun stemOf(w: Weight): Long = when (w) {
        Weight.Light -> STEM_LIGHT
        Weight.SemiLight -> STEM_SEMI
        Weight.Regular -> STEM_REGULAR
        Weight.Bold -> STEM_BOLD
    }

    fun style(role: Role, px: Int, density: Density, trackPx: Float = 0f, minStem: Long = 0L): TextStyle = TextStyle(
        fontFamily = selawik,
        fontWeight = weight(stem(role.weight, px, minStem)),
        fontSize = TextUnit(px / (density.density * density.fontScale), TextUnitType.Sp),
        letterSpacing = TextUnit(trackPx / (density.density * density.fontScale), TextUnitType.Sp),
        fontSynthesis = FontSynthesis.None,
        textMotion = TextMotion.Animated,
    )
}
