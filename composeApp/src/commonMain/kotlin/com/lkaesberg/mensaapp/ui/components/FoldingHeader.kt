package com.lkaesberg.mensaapp.ui.components

import androidx.compose.animation.core.animate
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.layout.layout
import androidx.compose.ui.unit.Velocity
import kotlin.math.roundToInt

/**
 * How much of the feed's header is folded away. Scrolling down the list folds
 * it, scrolling back up brings it out again at once, wherever the list is.
 *
 * Two parts fold, with the date strip staying between them: the bar above it
 * (canteen, status) and the page's own controls below it (service switch,
 * filters). The bar leaves first and comes back last.
 */
@Stable
class HeaderFold {
    /** Heights in px, as measured by [foldsAway]. */
    var topHeight by mutableIntStateOf(0)
    var pageHeight by mutableIntStateOf(0)

    /** Folded away in all, in px. */
    private var folded by mutableFloatStateOf(0f)
    private val most: Float get() = (topHeight + pageHeight).toFloat()

    val topFolded: Float get() = folded.coerceIn(0f, topHeight.toFloat())
    val pageFolded: Float get() = (folded - topHeight).coerceIn(0f, pageHeight.toFloat())
    val isFolded: Boolean get() = folded > 0f

    /** Takes [dy] of a vertical scroll (negative: down the list). Returns the part that went into folding. */
    fun scrollBy(dy: Float): Float {
        val before = folded.coerceAtMost(most)
        folded = (before - dy).coerceIn(0f, most)
        return before - folded
    }

    /** No half-folded header once the finger is off: all the way in or out, whichever is nearer. */
    suspend fun settle() = animateTo(if (folded > most / 2) most else 0f)

    suspend fun unfold() = animateTo(0f)

    private suspend fun animateTo(target: Float) {
        if (folded == target) return
        animate(initialValue = folded, targetValue = target) { value, _ -> folded = value }
    }
}

/** Slides this part up and out of its own bounds by [folded] px, taking that much less room. */
fun Modifier.foldsAway(folded: () -> Float, onHeight: (Int) -> Unit): Modifier =
    clipToBounds().layout { measurable, constraints ->
        val placeable = measurable.measure(constraints.copy(minHeight = 0))
        onHeight(placeable.height)
        val gone = folded().roundToInt().coerceIn(0, placeable.height)
        layout(placeable.width, placeable.height - gone) { placeable.place(0, -gone) }
    }

/**
 * Feeds the scrolling of [list] into [fold]: the header folds before the list
 * moves down and unfolds before it moves back up, so header and list travel
 * together under the finger.
 */
@Composable
fun rememberFoldOnScroll(fold: HeaderFold, list: LazyListState): NestedScrollConnection =
    remember(fold, list) {
        object : NestedScrollConnection {
            override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                // A list that fits the screen has nothing to make room for.
                val scrollable = list.canScrollForward || list.canScrollBackward
                if (available.y == 0f || (available.y < 0f && !scrollable && !fold.isFolded)) return Offset.Zero
                return Offset(0f, fold.scrollBy(available.y))
            }

            override suspend fun onPostFling(consumed: Velocity, available: Velocity): Velocity {
                fold.settle()
                return Velocity.Zero
            }
        }
    }
