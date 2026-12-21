package com.lkaesberg.mensaapp.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.lkaesberg.mensaapp.MealsAppState
import com.lkaesberg.mensaapp.data.CanteenStaticData
import com.lkaesberg.mensaapp.data.HoursLine
import com.lkaesberg.mensaapp.i18n.LocalStrings
import com.lkaesberg.mensaapp.ui.MensaTheme
import com.lkaesberg.mensaapp.ui.components.MTopBar
import com.lkaesberg.mensaapp.ui.components.OccupancyChip
import com.lkaesberg.mensaapp.ui.components.OccupancyProfile
import kotlinx.datetime.isoDayNumber
import kotlinx.datetime.toLocalDateTime
import kotlinx.coroutines.delay
import kotlin.time.Clock
import kotlinx.datetime.TimeZone
import kotlinx.datetime.todayIn
import androidx.compose.runtime.LaunchedEffect

@Composable
fun CanteenPickerScreen(
    state: MealsAppState,
    onBack: () -> Unit,
    onSelected: (slug: String) -> Unit,
) {
    val palette = MensaTheme.palette
    val scope = rememberCoroutineScope()
    val canteens by state.canteens.collectAsState()
    val selected by state.selectedCanteen.collectAsState()
    val disabledCanteenIds by state.disabledCanteenIds.collectAsState()
    val todayDow = remember { Clock.System.todayIn(TimeZone.currentSystemDefault()).dayOfWeek }

    val visibleCanteens = canteens.filter { it.id !in disabledCanteenIds }
    val occupancyMap by state.occupancy.collectAsState()
    val occupancyProfile by state.occupancyProfile.collectAsState()

    // Auto-refresh hours + occupancy while the picker is on-screen. The
    // initial fetch happens immediately (covers stale data when re-entering
    // the screen); subsequent refreshes every 60 s catch the upstream's
    // ~minute-resolution sales counter ticks. Cancels automatically when
    // the screen leaves composition.
    LaunchedEffect(Unit) {
        while (true) {
            state.refreshHoursAndOccupancy(scope)
            delay(60_000)
        }
    }
    val s = com.lkaesberg.mensaapp.i18n.LocalStrings.current
    Column(modifier = Modifier.fillMaxSize().background(palette.paper)) {
        MTopBar(
            title = s.pickCanteen,
            subtitle = s.canteenPickerSubtitle(visibleCanteens.size),
            onBack = onBack,
        )
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            val sortedCanteens = visibleCanteens.sortedBy { it.name.lowercase() }
            items(sortedCanteens, key = { it.id }) { canteen ->
                val info = CanteenStaticData.matchFor(canteen.name)
                val isActive = canteen.id == selected?.id
                val isOpen = state.openNow(canteen)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .background(palette.surface)
                        .border(
                            width = if (isActive) 2.dp else 1.dp,
                            color = if (isActive) palette.forest else palette.hair,
                            shape = RoundedCornerShape(14.dp),
                        )
                        .clickable {
                            state.selectCanteen(scope, canteen)
                            onSelected(info?.slug ?: canteen.id)
                        }
                        .padding(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .size(36.dp)
                            .clip(CircleShape)
                            .background(if (isOpen) palette.forest else palette.hair),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = (sortedCanteens.indexOf(canteen) + 1).toString(),
                            color = if (isOpen) palette.onAccent else palette.sub,
                            fontWeight = FontWeight.ExtraBold,
                            fontSize = 14.sp,
                        )
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text(
                                text = canteen.name,
                                color = palette.ink,
                                fontSize = 14.sp,
                                fontWeight = FontWeight.Bold,
                            )
                            if (isActive) {
                                Text(
                                    text = LocalStrings.current.activeLabel,
                                    color = palette.forestDark,
                                    fontSize = 9.sp,
                                    fontWeight = FontWeight.Bold,
                                    letterSpacing = 0.4.sp,
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(4.dp))
                                        .background(palette.moss)
                                        .padding(horizontal = 6.dp, vertical = 2.dp),
                                )
                            }
                        }
                        Row(
                            modifier = Modifier.padding(top = 3.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Box(modifier = Modifier.size(6.dp).clip(CircleShape).background(if (isOpen) palette.open else palette.closed))
                            Text(
                                text = if (isOpen) "${s.until} ${state.closesAt(canteen)}" else s.closedLabel.lowercase(),
                                color = if (isOpen) palette.open else palette.closed,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.SemiBold,
                            )
                            if (info != null) {
                                Text("·", color = palette.sub.copy(alpha = 0.5f), fontSize = 11.sp)
                                Text(info.address.substringAfter(", ").take(30), color = palette.sub, fontSize = 11.sp)
                            }
                        }
                        // The active canteen says this above its chart instead.
                        if (isOpen && !(isActive && occupancyProfile[canteen.id].orEmpty().isNotEmpty())) {
                            Row(
                                modifier = Modifier.padding(top = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                OccupancyChip(
                                    live = state.liveOccupancy(canteen.id, occupancyMap, occupancyProfile),
                                    isOpen = true,
                                )
                            }
                        }
                        // For the *active* canteen, its usual day (also when
                        // closed: it's for planning when to go). Other canteens
                        // get just the line above; a chart each would be too
                        // much in a list of 4+.
                        val profileHere = occupancyProfile[canteen.id].orEmpty()
                        if (isActive && profileHere.isNotEmpty()) {
                            val now = Clock.System.now().toLocalDateTime(TimeZone.currentSystemDefault())
                            Spacer(Modifier.height(12.dp))
                            OccupancyProfile(
                                slots = profileHere,
                                live = if (isOpen) state.liveOccupancy(canteen.id, occupancyMap, occupancyProfile) else null,
                                todayDayOfWeek = now.dayOfWeek.isoDayNumber,
                                nowMinute = now.hour * 60 + now.minute,
                            )
                        }
                        // Active canteen → full week schedule (DB-driven with
                        // a static fallback). Other canteens → just today's
                        // line, since the user is browsing a list and the
                        // full grid is noise for the ones they're not on.
                        val labels = LocalStrings.current.weekdaysShort
                        val closedLabel = LocalStrings.current.closedLabel
                        val lines: List<HoursLine> = if (isActive) {
                            state.hoursLinesFor(canteen, labels, closedLabel)
                        } else {
                            state.todayHoursLineFor(canteen, labels, closedLabel)
                                ?.let { listOf(it) } ?: emptyList()
                        }
                        if (lines.isNotEmpty()) {
                            Spacer(Modifier.height(8.dp))
                            HoursList(lines = lines, todayDow = todayDow)
                        }
                    }
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                        contentDescription = null,
                        tint = palette.sub,
                        modifier = Modifier.size(16.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun HoursList(
    lines: List<HoursLine>,
    todayDow: kotlinx.datetime.DayOfWeek,
) {
    val palette = MensaTheme.palette
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        lines.forEach { h ->
            val isToday = todayDow in h.days
            val labelColor = if (isToday) palette.ink else palette.sub
            val weight = if (isToday) FontWeight.Bold else FontWeight.Medium
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Text(
                    text = h.daysLabel,
                    color = labelColor,
                    fontSize = 11.sp,
                    fontWeight = weight,
                    modifier = Modifier.padding(end = 4.dp),
                )
                Box(modifier = Modifier.weight(1f).height(1.dp).background(palette.hair.copy(alpha = 0.6f)))
                Text(
                    text = h.timeLabel,
                    color = labelColor,
                    fontSize = 11.sp,
                    fontWeight = weight,
                )
            }
        }
    }
}

