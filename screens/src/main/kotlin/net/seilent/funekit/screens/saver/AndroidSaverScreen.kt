package net.seilent.funekit.screens.saver

import android.view.Window
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import net.seilent.funekit.kit.StatusInk
import net.seilent.funekit.screens.WindowRate
import net.seilent.funekit.screens.host.NpFeeds
import net.seilent.funekit.screens.music.nowplaying.NpPicture

@Composable
fun SaverScreen(
    feeds: NpFeeds,
    accent: Color,
    accentOff: Boolean,
    blur: Boolean,
    lyricsScene: Boolean,
    status: () -> StatusInk?,
    window: Window?,
    now: () -> Long,
    log: (String) -> Unit,
    current: (track: Long?, shown: NpPicture) -> Boolean = { _, _ -> true },
) {
    SaverShow(feeds, accent, accentOff, blur, lyricsScene, status, {
        WindowRate(window, SAVER_HZ)
        Modifier
    }, now, log, current)
}
