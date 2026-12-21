package com.lkaesberg.mensaapp.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.lkaesberg.mensaapp.data.Occupancy
import com.lkaesberg.mensaapp.data.OccupancySlot
import com.lkaesberg.mensaapp.i18n.LocalStrings
import com.lkaesberg.mensaapp.i18n.Strings
import com.lkaesberg.mensaapp.ui.MensaTheme
import com.lkaesberg.mensaapp.ui.MonoNumericStyle

/**
 * "How busy right now" as one quiet line (dot + sentence), for the canteen
 * picker and the canteen page. Shown only while open and while there are
 * fresh snapshots to compare with the usual day.
 */
@Composable
fun OccupancyChip(
    live: Occupancy.Live?,
    isOpen: Boolean,
    modifier: Modifier = Modifier,
) {
    if (!isOpen || live == null) return
    val palette = MensaTheme.palette
    val s = LocalStrings.current
    Row(
        modifier = modifier,
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        Box(modifier = Modifier.size(6.dp).clip(CircleShape).background(levelColor(live.level)))
        Text(
            text = liveSentence(live.level, s),
            color = palette.sub,
            fontSize = 12.sp,
            fontWeight = FontWeight.Medium,
        )
    }
}

/** The feed's short form: "weniger los als sonst" etc. */
fun occupancyShort(level: Occupancy.Level, s: Strings): String = when (level) {
    Occupancy.Level.Quieter -> s.occupancyWeakerShort
    Occupancy.Level.Busier -> s.occupancyStrongerShort
    Occupancy.Level.AsUsual -> s.occupancyAsUsualShort
}

private fun liveSentence(level: Occupancy.Level, s: Strings): String = when (level) {
    Occupancy.Level.Quieter -> s.occupancyQuieter
    Occupancy.Level.Busier -> s.occupancyBusier
    Occupancy.Level.AsUsual -> s.occupancyAsUsual
}

@Composable
private fun levelColor(level: Occupancy.Level): Color {
    val palette = MensaTheme.palette
    return when (level) {
        Occupancy.Level.Quieter -> palette.open
        Occupancy.Level.Busier -> palette.amber
        Occupancy.Level.AsUsual -> palette.sub
    }
}

/**
 * A canteen's usual day as bars, one per quarter hour, with the weekdays to
 * switch between. Today's bar for right now is drawn solid, and when there is
 * a live value it gets a tick at that height, so "now" reads against "usual".
 * Below: when it is usually busiest and from when it gets quieter.
 *
 * Content only, no card of its own: it sits inside the canteen's card.
 */
@Composable
fun OccupancyProfile(
    slots: List<OccupancySlot>,
    live: Occupancy.Live?,
    todayDayOfWeek: Int,
    nowMinute: Int,
    modifier: Modifier = Modifier,
) {
    val days = remember(slots) { Occupancy.days(slots) }
    if (days.isEmpty()) return
    val palette = MensaTheme.palette
    val s = LocalStrings.current
    // Today, or the next day the canteen has a usual day for (Sunday → Monday).
    val firstDay = remember(days, todayDayOfWeek) {
        days.firstOrNull { it >= todayDayOfWeek } ?: days.first()
    }
    var day by remember(days, todayDayOfWeek) { mutableIntStateOf(firstDay) }
    val curve = remember(slots, day) { Occupancy.dayCurve(slots, day) }
    val isToday = day == todayDayOfWeek
    val peak = remember(curve) { Occupancy.peakWindow(curve) }
    val quieter = remember(curve) { Occupancy.quieterFrom(curve) }
    val weeks = curve.maxOfOrNull { it.days } ?: 0

    Column(modifier = modifier.fillMaxWidth()) {
        Eyebrow(text = s.occupancyTitle)
        if (isToday && live != null && curve.any { nowMinute in it.slotMinute until it.slotMinute + Occupancy.SLOT_MINUTES }) {
            Spacer(Modifier.height(4.dp))
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Box(modifier = Modifier.size(7.dp).clip(CircleShape).background(levelColor(live.level)))
                Text(liveSentence(live.level, s), color = palette.ink, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
            }
        }
        if (days.size > 1) {
            Spacer(Modifier.height(8.dp))
            Row(modifier = Modifier.fillMaxWidth()) {
                days.forEach { d ->
                    val selected = d == day
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(8.dp))
                            .clickable(role = Role.Tab) { day = d }
                            .padding(vertical = 5.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Text(
                            text = s.weekdaysShort[(d - 1).coerceIn(0, 6)],
                            color = if (selected) palette.ink else palette.sub,
                            fontSize = 12.sp,
                            fontWeight = if (selected) FontWeight.ExtraBold else FontWeight.Medium,
                        )
                        Spacer(Modifier.height(3.dp))
                        Box(
                            modifier = Modifier
                                .width(14.dp)
                                .height(2.dp)
                                .clip(RoundedCornerShape(1.dp))
                                .background(if (selected) palette.forest else Color.Transparent),
                        )
                    }
                }
            }
        }
        Spacer(Modifier.height(6.dp))
        OccupancyBars(
            curve = curve,
            nowMinute = if (isToday) nowMinute else null,
            live = if (isToday) live else null,
            nowLabel = s.occupancyNow,
            description = peak?.let { s.occupancyBusiest(Occupancy.clock(it.first), Occupancy.clock(it.last + 1)) },
        )
        val summary = listOfNotNull(
            peak?.let { s.occupancyBusiest(Occupancy.clock(it.first), Occupancy.clock(it.last + 1)) },
            quieter?.let { s.occupancyQuieterFrom(Occupancy.clock(it)) },
        ).joinToString(" · ")
        if (summary.isNotEmpty()) {
            Spacer(Modifier.height(8.dp))
            Text(summary, color = palette.ink, fontSize = 12.sp, fontWeight = FontWeight.Medium)
        }
        if (weeks > 0) {
            Spacer(Modifier.height(2.dp))
            Text(s.occupancyBasis(weeks), color = palette.sub, fontSize = 11.sp)
        }
    }
}

@Composable
private fun OccupancyBars(
    curve: List<OccupancySlot>,
    nowMinute: Int?,
    live: Occupancy.Live?,
    nowLabel: String,
    description: String?,
) {
    val palette = MensaTheme.palette
    val measurer = rememberTextMeasurer()
    val usualColor = palette.forest.copy(alpha = 0.26f)
    val nowColor = palette.forest
    val tickColor = palette.ink
    val labelStyle = MonoNumericStyle.merge(TextStyle(color = palette.sub, fontSize = 10.sp))
    val nowStyle = TextStyle(color = palette.forest, fontSize = 10.sp, fontWeight = FontWeight.Bold)
    val nowIndex = nowMinute?.let { m -> curve.indexOfFirst { m in it.slotMinute until it.slotMinute + Occupancy.SLOT_MINUTES } }
        ?.takeIf { it >= 0 }

    Canvas(
        modifier = Modifier
            .fillMaxWidth()
            .height(if (nowIndex != null) 112.dp else 100.dp)
            .semantics { description?.let { contentDescription = it } },
    ) {
        if (curve.isEmpty()) return@Canvas
        val top = if (nowIndex != null) 16.dp.toPx() else 4.dp.toPx() // room for the "now" label
        val bottomAxis = 16.dp.toPx()   // room for the hour labels
        val chartHeight = size.height - top - bottomAxis
        val baseline = top + chartHeight
        val slotWidth = size.width / curve.size
        val gap = (slotWidth * 0.18f).coerceIn(1.dp.toPx(), 3.dp.toPx())
        val barWidth = slotWidth - gap
        val maxValue = maxOf(curve.maxOf { it.avgSales }, live?.sales ?: 0.0).coerceAtLeast(1.0)
        val radius = CornerRadius(minOf(3.dp.toPx(), barWidth / 2))

        // Hairline baseline.
        drawLine(palette.hair, Offset(0f, baseline), Offset(size.width, baseline), strokeWidth = 1.dp.toPx())

        curve.forEachIndexed { i, slot ->
            val x = i * slotWidth + gap / 2
            val h = (slot.avgSales / maxValue * chartHeight).toFloat().coerceAtLeast(if (slot.avgSales > 0) 2.dp.toPx() else 0f)
            drawRoundRect(
                color = if (i == nowIndex) nowColor else usualColor,
                topLeft = Offset(x, baseline - h),
                size = Size(barWidth, h),
                cornerRadius = radius,
            )
            // Full hours get a label under their bar.
            if (slot.slotMinute % 60 == 0) {
                val text = measurer.measure(Occupancy.clock(slot.slotMinute), labelStyle)
                val lx = (x + barWidth / 2 - text.size.width / 2f).coerceIn(0f, size.width - text.size.width)
                drawText(text, topLeft = Offset(lx, baseline + 3.dp.toPx()))
            }
        }

        if (nowIndex != null) {
            val x = nowIndex * slotWidth + gap / 2
            val usualH = (curve[nowIndex].avgSales / maxValue * chartHeight).toFloat()
            var labelBottom = baseline - usualH
            if (live != null) {
                // Where it is right now: a tick across the bar, a little wider than it.
                val y = baseline - (live.sales / maxValue * chartHeight).toFloat()
                val over = 5.dp.toPx()
                drawLine(
                    tickColor,
                    Offset(x - over, y),
                    Offset(x + barWidth + over, y),
                    strokeWidth = 2.dp.toPx(),
                )
                labelBottom = minOf(labelBottom, y)
            }
            val text = measurer.measure(nowLabel, nowStyle)
            val lx = (x + barWidth / 2 - text.size.width / 2f).coerceIn(0f, size.width - text.size.width)
            val ly = (labelBottom - text.size.height - 2.dp.toPx()).coerceAtLeast(0f)
            drawText(text, topLeft = Offset(lx, ly))
        }
    }
}
