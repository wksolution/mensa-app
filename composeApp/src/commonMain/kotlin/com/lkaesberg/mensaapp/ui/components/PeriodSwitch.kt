package com.lkaesberg.mensaapp.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.lkaesberg.mensaapp.ui.MensaTheme

/** One of the day's services in the [PeriodSwitch]. */
class PeriodOption(
    val name: String,
    /** Second line: the hours, then how many dishes or that it's being served. */
    val detail: String,
    /** Being served right now: marked with the green "open" dot. */
    val runningNow: Boolean,
)

/**
 * Lunch / afternoon switch above the feed. The feed shows one service at a
 * time, so the afternoon is one tap away instead of a separator far down the
 * list. Both halves are drawn alike; only the selected one is raised.
 */
@Composable
fun PeriodSwitch(
    options: List<PeriodOption>,
    selected: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    val palette = MensaTheme.palette
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(13.dp))
            .background(palette.moss)
            .padding(3.dp)
            .selectableGroup(),
        horizontalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        options.forEachIndexed { i, option ->
            val isSelected = i == selected
            val shape = RoundedCornerShape(10.dp)
            Column(
                modifier = Modifier
                    .weight(1f)
                    .height(50.dp)
                    .clip(shape)
                    .then(
                        if (isSelected) Modifier.background(palette.surface).border(1.dp, palette.hair, shape)
                        else Modifier,
                    )
                    .selectable(selected = isSelected, role = Role.Tab, onClick = { onSelect(i) })
                    .padding(horizontal = 6.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text(
                        text = option.name,
                        color = if (isSelected) palette.ink else palette.sub,
                        fontSize = 15.sp,
                        lineHeight = 19.sp,
                        fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                        maxLines = 1,
                    )
                    if (option.runningNow) {
                        Box(modifier = Modifier.size(7.dp).clip(CircleShape).background(palette.open))
                    }
                }
                Text(
                    text = option.detail,
                    color = palette.sub,
                    fontSize = 11.sp,
                    lineHeight = 14.sp,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}
