package net.seilent.funekit.screens.host

import androidx.activity.ComponentActivity
import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.Constraints
import net.seilent.funekit.Dpi
import net.seilent.funekit.FuneTheme
import net.seilent.funekit.Insets
import net.seilent.funekit.Nav
import net.seilent.funekit.Platform
import net.seilent.funekit.Scale
import net.seilent.funekit.Surface
import net.seilent.funekit.Window
import net.seilent.funekit.dropped
import net.seilent.funekit.kit.hostGround
import net.seilent.funekit.scale
import net.seilent.funekit.screens.music.nowplaying.NpSplit
import net.seilent.funekit.screens.posture.Fold
import net.seilent.funekit.screens.posture.rememberPosture

private const val NO_SDK = 0
private val NONE = Insets(0, 0, 0, 0)

fun canvas(widthPx: Int, heightPx: Int, dpi: Dpi?) = Window(widthPx, heightPx, NO_SDK, NONE, NONE, NONE, NONE, NONE, dpi)

@Immutable
class Fit(val scale: Scale, private val canvasW: Int, val box: Scale = scale) {
    fun bleed(b: Bleed) = Bleed(b.left + scale.left, b.top + scale.headerDrop, b.right + canvasW - scale.left - scale.widthPx, b.bottom)
}

@Immutable
class Fits(widthPx: Int, heightPx: Int, dpi: Dpi?, headerDrop: Int) {
    val window = canvas(widthPx, heightPx, dpi)
    val home = Fit(scale(window, Nav.None, Surface.Home, wide = true), widthPx)
    val boxPage = Fit(scale(window, Nav.None, Surface.Page, wide = true), widthPx)
    val page = Fit(boxPage.scale.dropped(headerDrop), widthPx, boxPage.scale)
    val np = Fit(scale(window, Nav.None, Surface.NowPlaying, wide = true), widthPx)
}

@Composable
fun rememberFits(widthPx: Int, heightPx: Int, headerDrop: Int): Fits {
    val activity = LocalActivity.current
    val config = LocalConfiguration.current
    val dpi = remember(activity, config) { activity?.let { Platform.dpi(it) } }
    return remember(widthPx, heightPx, dpi?.x, dpi?.y, dpi?.stable, dpi?.modeW, dpi?.modeH, dpi?.modeSizes, dpi?.logicalW, dpi?.logicalH, headerDrop) {
        Fits(widthPx, heightPx, dpi, headerDrop)
    }
}

@Composable
fun HostBox(
    modifier: Modifier = Modifier,
    insets: WindowInsets = WindowInsets.systemBars.union(WindowInsets.displayCutout),
    scene: WindowInsets = insets,
    headerDrop: Int = 0,
    content: @Composable (fits: Fits, bleed: Bleed, split: NpSplit?) -> Unit,
) {
    val density = LocalDensity.current
    val dir = LocalLayoutDirection.current
    val bleed = Bleed(insets.getLeft(density, dir), insets.getTop(density), insets.getRight(density, dir), insets.getBottom(density))
    val kept = Bleed(scene.getLeft(density, dir), scene.getTop(density), scene.getRight(density, dir), scene.getBottom(density))
    val fold = (LocalActivity.current as? ComponentActivity)?.let { rememberPosture(it).value }
    BoxWithConstraints(Modifier.fillMaxSize().then(modifier).hostGround().windowInsetsPadding(insets)) {
        val w = constraints.maxWidth
        val h = constraints.maxHeight
        val fits = rememberFits(w, h, headerDrop)
        val at = fold?.let { Fold(it.top - bleed.top, it.bottom - bleed.top) }
        val split = remember(w, h, at) { at?.let { NpSplit.of(fits.window, Nav.None, it, fits.page.scale.left) } }
        val np = fits.np.scale
        val grow = Bleed(
            if (np.left == 0) maxOf(0, bleed.left - kept.left) else 0,
            maxOf(0, bleed.top - kept.top),
            if (np.left + np.widthPx == w) maxOf(0, bleed.right - kept.right) else 0,
            maxOf(0, bleed.bottom - kept.bottom),
        )
        FuneTheme(fits.boxPage.scale) {
            CompositionLocalProvider(LocalFit provides fits.boxPage, LocalBleed provides fits.boxPage.bleed(bleed), LocalScene provides grow) {
                content(fits, bleed, split)
            }
        }
    }
}

@Composable
fun InFit(f: Fit, bleed: Bleed, content: @Composable () -> Unit) {
    val outer = LocalFit.current?.scale
    val x = f.scale.left - (outer?.left ?: 0)
    val y = f.scale.headerDrop - (outer?.headerDrop ?: 0)
    Box(
        Modifier.fillMaxSize().layout { m, c ->
            val p = m.measure(Constraints.fixed(f.scale.widthPx, f.scale.heightPx))
            layout(c.maxWidth, c.maxHeight) { p.place(x, y) }
        },
    ) {
        CompositionLocalProvider(LocalFit provides f, LocalBleed provides f.bleed(bleed), content = content)
    }
}

val LocalFit = staticCompositionLocalOf<Fit?> { null }

@Immutable
data class Bleed(val left: Int = 0, val top: Int = 0, val right: Int = 0, val bottom: Int = 0)

val LocalBleed = staticCompositionLocalOf { Bleed() }

val LocalScene = staticCompositionLocalOf { Bleed() }

fun Modifier.bleed(b: Bleed) = layout { m, c ->
    require(c.hasBoundedWidth && c.hasBoundedHeight)
    val p = m.measure(Constraints.fixed(c.maxWidth + b.left + b.right, c.maxHeight + b.top + b.bottom))
    layout(c.maxWidth, c.maxHeight) { p.place(-b.left, -b.top) }
}
