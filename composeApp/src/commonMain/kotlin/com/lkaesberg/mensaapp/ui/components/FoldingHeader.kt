package com.lkaesberg.mensaapp.ui.components

import androidx.compose.animation.core.animate
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.layout
import androidx.compose.ui.unit.Velocity
import kotlin.math.roundToInt
import kotlin.time.Duration.Companion.milliseconds
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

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

    /** Folded away in all, in px: the room the list has gained. */
    val amount: Float get() = folded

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

/**
 * The mouse wheel and the touchpad, for what [rememberFoldOnScroll] doesn't
 * get: the list passes on only the turns it can follow itself, so at its top
 * (or when it fits) turning up never reached the header. Here it brings the
 * header back. And once the wheel stops, the header doesn't stay half folded,
 * as when a finger is lifted.
 */
fun Modifier.foldOnWheel(fold: HeaderFold, list: LazyListState): Modifier =
    pointerInput(fold, list) {
        coroutineScope {
            val scope = this
            var after: Job? = null
            awaitPointerEventScope {
                while (true) {
                    // After the list has had its say: a turn it took is marked as taken.
                    val event = awaitPointerEvent(PointerEventPass.Final)
                    if (event.type != PointerEventType.Scroll) continue
                    val dy = event.changes.sumOf { it.scrollDelta.y.toDouble() }
                    if (dy == 0.0) continue
                    after?.cancel()
                    after = if (dy < 0 && event.changes.none { it.isConsumed }) {
                        scope.launch { fold.unfold() }
                    } else {
                        scope.launch {
                            delay(WHEEL_AT_REST)
                            snapshotFlow { list.isScrollInProgress }.first { !it }
                            fold.settle()
                        }
                    }
                }
            }
        }
    }

/** How long the wheel stays still before the header settles. */
private val WHEEL_AT_REST = 250.milliseconds

/**
 * Brings the header back when [list] would fit beside it, e.g. after a filter
 * left only a few dishes: there is no scrolling then that could bring it back.
 * Only the list in view ([enabled]) does this.
 */
@Composable
fun UnfoldWhenListFits(fold: HeaderFold, list: LazyListState, enabled: Boolean) {
    if (!enabled) return
    LaunchedEffect(fold, list) {
        snapshotFlow { fold.isFolded && !list.isScrollInProgress && list.fitsBeside(fold.amount) }
            .collect { fits -> if (fits) fold.unfold() }
    }
}

/** Whether all of the list shows with [room] px less height, so with the header out. */
internal fun LazyListState.fitsBeside(room: Float): Boolean {
    val info = layoutInfo
    val last = info.visibleItemsInfo.lastOrNull() ?: return true
    if (canScrollBackward || last.index != info.totalItemsCount - 1) return false
    return last.offset + last.size + info.afterContentPadding + room <= info.viewportEndOffset
}
