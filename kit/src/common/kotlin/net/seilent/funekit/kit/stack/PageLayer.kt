package net.seilent.funekit.kit.stack

import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.layout

@Composable
fun PageLayer(visible: Boolean, frozen: Boolean, modifier: Modifier = Modifier, drop: Int = 0, watch: Modifier = Modifier, content: @Composable (frozen: Boolean) -> Unit) {
    Box(
        watch.layout { m, c ->
            val p = m.measure(c)
            layout(p.width, p.height + drop) { p.place(0, drop) }
        }.then(modifier).graphicsLayer { alpha = if (visible) 1f else 0f },
    ) { content(frozen) }
}
