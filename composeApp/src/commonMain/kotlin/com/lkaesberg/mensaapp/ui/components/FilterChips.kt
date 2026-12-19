package com.lkaesberg.mensaapp.ui.components

import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.layout.Layout
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.lkaesberg.mensaapp.i18n.LocalStrings
import com.lkaesberg.mensaapp.ui.DietColors
import com.lkaesberg.mensaapp.ui.MensaTheme

private val FILTER_KINDS = listOf("vegan", "vegetarisch", "fleisch", "fisch")

/**
 * The diet filters, side by side across the full width: every chip as wide as
 * its label needs plus an equal share of what is left, so the row ends flush
 * with the cards on both sides instead of running off the screen.
 */
@Composable
fun FilterChipsRow(
    selected: Set<String>,
    onToggle: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val palette = MensaTheme.palette
    val strings = LocalStrings.current
    BoxWithConstraints(modifier = modifier.fillMaxWidth().padding(horizontal = 12.dp)) {
        // A narrow phone gets the same four chips a size smaller.
        val compact = maxWidth < 330.dp
        Layout(
            content = {
                FILTER_KINDS.forEach { kind ->
                    val label = DietColors.longLabel(kind, strings)
                    val isOn = kind in selected
                    val bg = if (isOn) palette.forest else palette.surface
                    val fg = if (isOn) palette.onAccent else palette.ink
                    Row(
                        modifier = Modifier
                            .clip(RoundedCornerShape(100.dp))
                            .background(bg)
                            .border(
                                width = 1.dp,
                                color = if (isOn) Color.Transparent else palette.hair,
                                shape = RoundedCornerShape(100.dp),
                            )
                            .clickable { onToggle(kind) }
                            // The least a chip keeps around its label; the layout adds the rest.
                            .padding(horizontal = if (compact) 4.dp else 6.dp, vertical = 6.dp),
                        horizontalArrangement = Arrangement.spacedBy(if (compact) 4.dp else 6.dp, Alignment.CenterHorizontally),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        DietPip(kind = kind, size = if (compact) 12.dp else 14.dp)
                        Text(
                            text = label,
                            color = fg,
                            fontSize = if (compact) 11.sp else 12.sp,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            softWrap = false,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            },
        ) { chips, constraints ->
            val gap = 6.dp.roundToPx()
            val room = (constraints.maxWidth - gap * (chips.size - 1)).coerceAtLeast(0)
            val widths = shareWidth(chips.map { it.maxIntrinsicWidth(constraints.maxHeight) }, room)
            val placed = chips.mapIndexed { i, chip -> chip.measure(Constraints.fixedWidth(widths[i])) }
            val height = placed.maxOfOrNull { it.height } ?: 0
            layout(constraints.maxWidth, height) {
                var x = 0
                placed.forEach { chip ->
                    chip.placeRelative(x, (height - chip.height) / 2)
                    x += chip.width + gap
                }
            }
        }
    }
}

/**
 * Widths that add up to [room] for items that need [natural] each: everyone
 * gets what it needs plus an equal share of what is left. When there isn't
 * enough, everyone gives up the same proportion.
 */
internal fun shareWidth(natural: List<Int>, room: Int): List<Int> {
    if (natural.isEmpty()) return emptyList()
    val needed = natural.sum()
    val widths = if (needed <= room) {
        val extra = (room - needed) / natural.size
        natural.map { it + extra }
    } else {
        natural.map { it * room / needed }
    }.toMutableList()
    // Whole pixels: what rounding left over goes to the last one.
    widths[widths.lastIndex] += room - widths.sum()
    return widths
}
