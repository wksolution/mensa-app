package com.lkaesberg.mensaapp.ui.components

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.pulltorefresh.pullToRefresh
import androidx.compose.material3.pulltorefresh.rememberPullToRefreshState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import com.lkaesberg.mensaapp.getPlatform
import com.lkaesberg.mensaapp.ui.MensaTheme
import kotlin.math.roundToInt

private val isWeb = getPlatform().isWeb

/** How far the content comes down before letting go reloads, and where it rests while reloading. */
private val ReloadGap = 64.dp

/**
 * Pulling [content] down from its top calls [onReload]. The content comes down
 * with the finger, and the gap it leaves holds the progress ring: an arc that
 * closes as the pull nears the point of reloading, then spinning while
 * [reloading]. [content] has to scroll (also when it is an empty state), or
 * there is nothing to pull.
 *
 * Not in the browser: there the page's own reload does it, and a pull at the
 * top of a page belongs to the browser.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PullToReload(
    reloading: Boolean,
    onReload: () -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable BoxScope.() -> Unit,
) {
    val palette = MensaTheme.palette
    val state = rememberPullToRefreshState()
    val gapPx = with(LocalDensity.current) { ReloadGap.toPx() }
    Box(
        modifier = modifier
            .fillMaxSize()
            // What is pushed out at the bottom is cut off, not drawn over what's below.
            .clipToBounds()
            .pullToRefresh(
                isRefreshing = reloading,
                state = state,
                enabled = !isWeb,
                threshold = ReloadGap,
                onRefresh = onReload,
            ),
    ) {
        // Centred in the gap, fading in as it opens.
        val ring = Modifier
            .align(Alignment.TopCenter)
            .size(22.dp)
            .graphicsLayer {
                translationY = (state.distanceFraction * gapPx - size.height) / 2f
                alpha = state.distanceFraction.coerceIn(0f, 1f)
            }
        if (reloading) {
            CircularProgressIndicator(modifier = ring, color = palette.forest, strokeWidth = 2.5.dp)
        } else {
            CircularProgressIndicator(
                progress = { state.distanceFraction.coerceIn(0f, 1f) },
                modifier = ring,
                color = palette.forest,
                trackColor = Color.Transparent,
                strokeWidth = 2.5.dp,
            )
        }
        Box(
            modifier = Modifier
                .fillMaxSize()
                .offset { IntOffset(0, (state.distanceFraction * gapPx).roundToInt()) },
            content = content,
        )
    }
}
