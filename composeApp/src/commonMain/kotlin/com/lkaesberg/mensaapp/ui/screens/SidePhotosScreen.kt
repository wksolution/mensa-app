package com.lkaesberg.mensaapp.ui.screens

import com.lkaesberg.mensaapp.data.Locale
import com.lkaesberg.mensaapp.i18n.LocalAppLocale
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.PhotoCamera
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.outlined.StarOutline
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.lkaesberg.mensaapp.MealDate
import com.lkaesberg.mensaapp.MealsAppState
import com.lkaesberg.mensaapp.containsSide
import com.lkaesberg.mensaapp.data.MenuStructure
import com.lkaesberg.mensaapp.i18n.LocalStrings
import com.lkaesberg.mensaapp.photo.photoCaptureSupported
import com.lkaesberg.mensaapp.ui.components.PhotoCredit
import com.lkaesberg.mensaapp.ui.MensaTheme
import com.lkaesberg.mensaapp.ui.components.MTopBar
import com.lkaesberg.mensaapp.ui.components.PageDots
import com.lkaesberg.mensaapp.ui.components.PhotoGallery
import com.lkaesberg.mensaapp.ui.components.DeletePhotoDialog
import com.lkaesberg.mensaapp.ui.components.FoodInfoNotice
import com.lkaesberg.mensaapp.ui.components.DeletePhotoLink
import com.lkaesberg.mensaapp.ui.components.ReportPhotoDialog
import com.lkaesberg.mensaapp.ui.components.ReportPhotoLink
import com.lkaesberg.mensaapp.ui.components.sideGallery
import kotlinx.datetime.LocalDate
import kotlinx.datetime.TimeZone
import kotlinx.datetime.isoDayNumber
import kotlinx.datetime.todayIn
import kotlin.time.Clock

/** The German name of the side or dessert with this [MenuStructure.sideKey] on that day's plan. */
internal fun sideNameOn(mealsByDate: Map<LocalDate, List<MealDate>>, date: String, key: String): String? {
    val day = runCatching { LocalDate.parse(date) }.getOrNull() ?: return null
    return mealsByDate[day]?.let(MenuStructure::sideAndDessertNames)?.firstOrNull { MenuStructure.sideKey(it) == key }
}

/**
 * One side dish or dessert: its guest photos (newest first) and the generated
 * one, swipeable, with a button to add your own while it's on the plan.
 * Opened from a row on the sides and desserts screens.
 */
@Composable
fun SidePhotosScreen(
    state: MealsAppState,
    date: String,
    sideKey: String,
    onBack: () -> Unit,
    onAddPhoto: () -> Unit,
    onOpenLeaderboard: () -> Unit = {},
) {
    val palette = MensaTheme.palette
    val s = LocalStrings.current
    val mealsByDate by state.mealsByDate.collectAsState()
    val sidePhotos by state.sidePhotos.collectAsState()
    val sideFavorites by state.favoritesManager.sideFavorites.collectAsState()
    val canteen by state.selectedCanteen.collectAsState()
    val name = remember(mealsByDate, date, sideKey) { sideNameOn(mealsByDate, date, sideKey) }
    if (name == null) {
        LaunchedEffect(Unit) { onBack() }
        return
    }
    val guestPaths = sidePhotos[sideKey].orEmpty()
    val gallery = remember(name, guestPaths) { sideGallery(name, guestPaths) }
    val pagerState = rememberPagerState(pageCount = { gallery.size })
    var reportPath by remember { mutableStateOf<String?>(null) }
    reportPath?.let { path ->
        ReportPhotoDialog(onReport = { state.reportPhoto(path, it) }, onDismiss = { reportPath = null })
    }
    val myPhotos by state.myPhotos.collectAsState()
    val photoInfo by state.photoInfo.collectAsState()
    LaunchedEffect(gallery) { state.loadPhotoInfo(gallery.mapNotNull { it.path }) }
    var deletePath by remember { mutableStateOf<String?>(null) }
    deletePath?.let { path ->
        DeletePhotoDialog(onDelete = { state.deleteOwnPhoto(path) }, onDismiss = { deletePath = null })
    }
    val day = remember(date) { LocalDate.parse(date) }
    val locale = LocalAppLocale.current
    val shownName = remember(mealsByDate, day, name, locale) {
        if (locale == Locale.De) name
        else MenuStructure.englishNames(mealsByDate[day].orEmpty())[name.trim().lowercase()] ?: name
    }
    val today = remember { Clock.System.todayIn(TimeZone.currentSystemDefault()) }
    // Same window as dishes: on today's plan, or yesterday's for a late upload.
    val canAddPhoto = photoCaptureSupported && day.toEpochDays() in (today.toEpochDays() - 1)..today.toEpochDays()
    val dayLabel = "${s.weekdaysLong[(day.dayOfWeek.isoDayNumber - 1).coerceIn(0, 6)]}, " +
        "${day.dayOfMonth}. ${s.monthsShort[(day.monthNumber - 1).coerceIn(0, 11)]}"
    val isFavorite = sideFavorites.containsSide(name)

    Column(modifier = Modifier.fillMaxSize().background(palette.paper)) {
        MTopBar(
            title = s.photoSideTitle,
            subtitle = listOfNotNull(canteen?.name, dayLabel).joinToString(" · "),
            onBack = onBack,
        )
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .navigationBarsPadding()
                .padding(16.dp),
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(1f)
                    .clip(RoundedCornerShape(16.dp))
                    .border(1.dp, palette.hair, RoundedCornerShape(16.dp)),
            ) {
                PhotoGallery(images = gallery, pagerState = pagerState, modifier = Modifier.fillMaxSize())
            }
            Spacer(Modifier.height(10.dp))
            val shown = gallery.getOrNull(pagerState.currentPage)
            Row(verticalAlignment = Alignment.CenterVertically) {
                // A placeholder (no AI photos on the China storefront) has no credit.
                if (shown != null && !shown.isPlaceholder) {
                    PhotoCredit(
                        shown = shown,
                        info = shown.path?.let { photoInfo[it] },
                        mine = shown.path != null && shown.path in myPhotos,
                        onDelete = { deletePath = shown.path },
                        onReport = { reportPath = shown.path },
                        onOpenLeaderboard = onOpenLeaderboard,
                        onToggleLike = { shown.path?.let(state::togglePhotoLike) },
                        modifier = Modifier.weight(1f),
                    )
                } else {
                    Spacer(Modifier.weight(1f))
                }
                PageDots(count = gallery.size, current = pagerState.currentPage)
            }
            Spacer(Modifier.height(14.dp))
            Row(verticalAlignment = Alignment.Top, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = shownName,
                    color = palette.ink,
                    fontSize = 20.sp,
                    fontWeight = FontWeight.ExtraBold,
                    letterSpacing = (-0.4).sp,
                    lineHeight = 25.sp,
                    modifier = Modifier.weight(1f),
                )
                Box(
                    modifier = Modifier
                        .offset(y = (-6).dp) // centred on the name's first line
                        .size(36.dp)
                        .clip(CircleShape)
                        .clickable { state.favoritesManager.toggleSideFavorite(name) },
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = if (isFavorite) Icons.Filled.Star else Icons.Outlined.StarOutline,
                        contentDescription = if (isFavorite) s.unfavorite else s.favorite,
                        tint = if (isFavorite) palette.amber else palette.sub,
                        modifier = Modifier.size(22.dp),
                    )
                }
            }
            if (guestPaths.isEmpty()) {
                Spacer(Modifier.height(4.dp))
                Text(text = s.photoNoGuestPhotos, color = palette.sub, fontSize = 13.sp, lineHeight = 18.sp)
            }
            Spacer(Modifier.height(12.dp))
            FoodInfoNotice(s.legal.sidesNotice)
            if (canAddPhoto) {
                Spacer(Modifier.height(20.dp))
                PrimaryAction(
                    label = s.photoAdd,
                    icon = Icons.Filled.PhotoCamera,
                    onClick = onAddPhoto,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
    }
}
