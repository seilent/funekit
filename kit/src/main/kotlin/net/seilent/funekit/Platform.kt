package net.seilent.funekit

import android.app.Activity
import android.content.Context
import android.graphics.Color.TRANSPARENT
import android.graphics.Point
import android.os.Build
import android.util.DisplayMetrics
import android.util.Log
import android.view.Display
import android.view.View
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.snapshots.Snapshot
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.window.layout.WindowMetricsCalculator
import android.view.Window as PlatformWindow
import androidx.core.graphics.Insets as PlatformInsets

object Platform {
    private const val EXCLUSION_DP = 200
    private const val TAG = "funekit"

    fun hostWindow(activity: ComponentActivity) {
        activity.enableEdgeToEdge(SystemBarStyle.dark(TRANSPARENT), SystemBarStyle.dark(TRANSPARENT))
        listen(activity.window)
    }

    private fun listen(window: PlatformWindow) {
        val name = named(window.context)
        ViewCompat.setOnApplyWindowInsetsListener(window.findViewById<View>(android.R.id.content)) { v, insets ->
            val s = v.getTag(R.id.funekit_host_insets) as? Settled
            if (s == null) {
                settle(v, name, insets)
            } else {
                logEdges(v, name, s.insets.value, insets)
                s.insets.value = insets
            }
            Snapshot.sendApplyNotifications()
            ViewCompat.onApplyWindowInsets(v, insets)
        }
    }

    fun hostInsets(view: View): WindowInsetsCompat? {
        val content = view.rootView.findViewById<View>(android.R.id.content) ?: return null
        val s = content.getTag(R.id.funekit_host_insets) as? Settled ?: settle(content, named(view.context), ViewCompat.getRootWindowInsets(content))
        return s.insets.value
    }

    private fun named(c: Context): String = if (c is Activity) c.localClassName else c.javaClass.name.removePrefix("${c.packageName}.")

    private fun settle(content: View, name: String, first: WindowInsetsCompat?): Settled {
        logEdges(content, name, null, first)
        return Settled(first).also { content.setTag(R.id.funekit_host_insets, it) }
    }

    private fun logEdges(content: View, name: String, was: WindowInsetsCompat?, now: WindowInsetsCompat?) {
        val parts = now?.let { edges(it) } ?: return
        if (was != null && edges(was) == parts) return
        val id = Integer.toHexString(System.identityHashCode(content))
        Log.i(TAG, "host edges $name $id display ${content.display?.displayId ?: Display.INVALID_DISPLAY} $parts")
    }

    private fun edges(i: WindowInsetsCompat): String {
        val cutout = i.getInsets(WindowInsetsCompat.Type.displayCutout())
        val caption = i.getInsetsIgnoringVisibility(WindowInsetsCompat.Type.captionBar())
        val nav = i.getInsetsIgnoringVisibility(WindowInsetsCompat.Type.navigationBars())
        return "cutout ${sides(cutout)} caption ${sides(caption)} nav ${sides(nav)}"
    }

    private fun sides(i: PlatformInsets) = "${i.left} ${i.top} ${i.right} ${i.bottom}"

    private class Settled(first: WindowInsetsCompat?) {
        val insets = mutableStateOf(first)
    }

    fun edgeToEdge(activity: ComponentActivity) {
        hostWindow(activity)
        shortEdges(activity.window)
    }

    fun edgeToEdge(window: PlatformWindow) {
        WindowCompat.setDecorFitsSystemWindows(window, false)
        listen(window)
        shortEdges(window)
    }

    private fun shortEdges(window: PlatformWindow) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            window.attributes = window.attributes.also {
                it.layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
            }
        }
    }

    fun systemBars(activity: Activity, navShown: Boolean): Unit = systemBars(activity.window, navShown)

    fun systemBars(window: PlatformWindow, navShown: Boolean) {
        val c = WindowCompat.getInsetsController(window, window.decorView)
        c.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        c.hide(WindowInsetsCompat.Type.statusBars())
        if (navShown) c.show(WindowInsetsCompat.Type.navigationBars()) else c.hide(WindowInsetsCompat.Type.navigationBars())
    }

    fun window(activity: Activity, insets: WindowInsetsCompat): Window = window(activity, insets, dpi(activity))

    fun window(activity: Activity, insets: WindowInsetsCompat, d: Dpi): Window {
        val b = WindowMetricsCalculator.getOrCreate().computeCurrentWindowMetrics(activity).bounds
        return window(b.width(), b.height(), Build.VERSION.SDK_INT, insets, d)
    }

    @Suppress("DEPRECATION")
    fun window(window: PlatformWindow, insets: WindowInsetsCompat, d: Dpi): Window {
        val wm = window.windowManager
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val b = wm.currentWindowMetrics.bounds
            return Platform.window(b.width(), b.height(), Build.VERSION.SDK_INT, insets, d)
        }
        val p = Point().also { wm.defaultDisplay.getRealSize(it) }
        return Platform.window(p.x, p.y, Build.VERSION.SDK_INT, insets, d)
    }

    @Suppress("DEPRECATION")
    fun dpi(activity: Activity): Dpi {
        val display = ContextCompat.getDisplayOrDefault(activity)
        val m = DisplayMetrics().also { display.getRealMetrics(it) }
        val logical = WindowMetricsCalculator.getOrCreate().computeMaximumWindowMetrics(activity).bounds
        return dpi(display, m, logical.width(), logical.height())
    }

    @Suppress("DEPRECATION")
    fun dpi(display: Display): Dpi {
        val m = DisplayMetrics().also { display.getRealMetrics(it) }
        return dpi(display, m, m.widthPixels, m.heightPixels)
    }

    private fun dpi(display: Display, m: DisplayMetrics, logicalW: Int, logicalH: Int): Dpi {
        val mode = display.mode
        return Dpi(
            x = m.xdpi,
            y = m.ydpi,
            stable = DisplayMetrics.DENSITY_DEVICE_STABLE,
            modeW = mode.physicalWidth,
            modeH = mode.physicalHeight,
            modeSizes = (display.supportedModes.map { it.physicalWidth to it.physicalHeight } + (mode.physicalWidth to mode.physicalHeight)).distinct().size,
            logicalW = logicalW,
            logicalH = logicalH,
        )
    }

    fun window(widthPx: Int, heightPx: Int, sdk: Int, insets: WindowInsetsCompat, dpi: Dpi? = null): Window = Window(
        widthPx = widthPx,
        heightPx = heightPx,
        sdk = sdk,
        statusBars = of(status(insets, sdk)),
        navigationBars = of(navigation(insets, sdk)),
        systemGestures = of(insets.getInsetsIgnoringVisibility(WindowInsetsCompat.Type.systemGestures())),
        cutout = of(insets.getInsets(WindowInsetsCompat.Type.displayCutout())),
        ime = of(insets.getInsets(WindowInsetsCompat.Type.ime())),
        dpi = dpi,
    )

    @Suppress("DEPRECATION")
    private fun status(insets: WindowInsetsCompat, sdk: Int): PlatformInsets {
        val bar = insets.getInsetsIgnoringVisibility(WindowInsetsCompat.Type.statusBars())
        if (sdk >= Build.VERSION_CODES.R) return bar
        return PlatformInsets.max(bar, PlatformInsets.of(0, insets.stableInsets.top, 0, 0))
    }

    @Suppress("DEPRECATION")
    private fun navigation(insets: WindowInsetsCompat, sdk: Int): PlatformInsets {
        val bar = insets.getInsetsIgnoringVisibility(WindowInsetsCompat.Type.navigationBars())
        if (sdk >= Build.VERSION_CODES.R) return bar
        val stable = insets.stableInsets
        return PlatformInsets.max(bar, PlatformInsets.of(stable.left, 0, stable.right, stable.bottom))
    }

    fun exclusionCapPx(density: Float): Int = (EXCLUSION_DP * density).toInt()

    private fun of(i: PlatformInsets) = Insets(i.left, i.top, i.right, i.bottom)
}
