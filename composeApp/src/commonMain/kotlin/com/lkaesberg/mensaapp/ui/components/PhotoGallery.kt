package com.lkaesberg.mensaapp.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import com.lkaesberg.mensaapp.AiImagery
import com.lkaesberg.mensaapp.Meal
import com.lkaesberg.mensaapp.getPlatform
import kotlinx.coroutines.launch
import com.lkaesberg.mensaapp.ui.MensaTheme

/**
 * One picture in a dish's gallery: a guest photo ([path] in storage, for reporting), the generated image, or
 * the [Placeholder] tile where generated images aren't shown (the China storefront, see [AiImagery]).
 */
data class GalleryImage(val url: String, val path: String? = null) {
    val byGuests: Boolean get() = path != null
    val isPlaceholder: Boolean get() = url.isEmpty()

    companion object {
        /** No picture to load: the plate placeholder. */
        val Placeholder = GalleryImage("")
    }
}

/**
 * Guest photos, newest first, then the generated image. Never empty: falls back to the default plate. Where
 * AI-generated photos aren't allowed ([AiImagery]) only the guest photos, else the placeholder tile.
 */
fun mealGallery(meal: Meal?, aiAllowed: Boolean = AiImagery.allowed): List<GalleryImage> {
    val guests = meal?.photoPaths.orEmpty().map { GalleryImage(storageUrl(it), path = it) }
    if (!aiAllowed) return guests.ifEmpty { listOf(GalleryImage.Placeholder) }
    val ai = aiImageUrl(meal)?.let { GalleryImage(it) }
    return (guests + listOfNotNull(ai)).ifEmpty { listOf(GalleryImage(plateUrl(meal))) }
}

/** Same for a side dish or dessert: its guest photos, then its generated photo (not where [AiImagery] says no). */
fun sideGallery(name: String, guestPaths: List<String>, aiAllowed: Boolean = AiImagery.allowed): List<GalleryImage> {
    val guests = guestPaths.map { GalleryImage(storageUrl(it), path = it) }
    if (!aiAllowed) return guests.ifEmpty { listOf(GalleryImage.Placeholder) }
    return guests + GalleryImage(sideAiImageUrl(name))
}

/**
 * Called with a guest photo's path when it shows on screen, to count the view
 * (MealsAppState.notePhotoSeen). App provides it; previews leave it a no-op.
 */
val LocalPhotoSeen = staticCompositionLocalOf<(String) -> Unit> { {} }

/** Counts [path] as seen while this is on screen. Nothing for null (a generated picture). */
@Composable
fun TrackPhotoSeen(path: String?) {
    if (path == null) return
    val seen = LocalPhotoSeen.current
    LaunchedEffect(path) { seen(path) }
}

/**
 * The pictures of a dish, swipeable when there is more than one. Pair with
 * [PageDots] for where you are; the caller owns [pagerState] so it can label
 * the current picture.
 */
@Composable
fun PhotoGallery(
    images: List<GalleryImage>,
    pagerState: PagerState,
    modifier: Modifier = Modifier,
) {
    val palette = MensaTheme.palette
    TrackPhotoSeen(images.getOrNull(pagerState.currentPage)?.path ?: images.singleOrNull()?.path)
    Box(modifier.background(palette.moss)) {
        if (images.size == 1) {
            GalleryPicture(images.first(), Modifier.fillMaxSize())
        } else {
            HorizontalPager(
                state = pagerState,
                key = { images.getOrNull(it)?.url ?: it },
                modifier = Modifier.fillMaxSize(),
            ) { page ->
                images.getOrNull(page)?.let { GalleryPicture(it, Modifier.fillMaxSize()) }
            }
            // In the browser a mouse can't drag the pager, so it gets arrows.
            if (isWeb) {
                val scope = rememberCoroutineScope()
                val page = pagerState.currentPage
                if (page > 0) {
                    GalleryArrow(Icons.AutoMirrored.Filled.KeyboardArrowLeft, Alignment.CenterStart) {
                        scope.launch { pagerState.animateScrollToPage(page - 1) }
                    }
                }
                if (page < images.size - 1) {
                    GalleryArrow(Icons.AutoMirrored.Filled.KeyboardArrowRight, Alignment.CenterEnd) {
                        scope.launch { pagerState.animateScrollToPage(page + 1) }
                    }
                }
            }
        }
    }
}

private val isWeb = getPlatform().isWeb

// Same dark round backing as the page dots on the hero.
@Composable
private fun BoxScope.GalleryArrow(icon: ImageVector, alignment: Alignment, onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .align(alignment)
            .padding(10.dp)
            .size(36.dp)
            .clip(CircleShape)
            .background(Color.Black.copy(alpha = 0.35f))
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, contentDescription = null, tint = Color.White, modifier = Modifier.size(24.dp))
    }
}

/** Small dots for a gallery; nothing for a single picture. */
@Composable
fun PageDots(count: Int, current: Int, modifier: Modifier = Modifier, color: Color = MensaTheme.palette.ink) {
    if (count < 2) return
    Row(modifier, horizontalArrangement = Arrangement.spacedBy(5.dp), verticalAlignment = Alignment.CenterVertically) {
        repeat(count) { i ->
            Box(
                Modifier
                    .size(if (i == current) 7.dp else 6.dp)
                    .clip(CircleShape)
                    .background(if (i == current) color else color.copy(alpha = 0.3f)),
            )
        }
    }
}

/** A gallery picture, or the plate placeholder for [GalleryImage.Placeholder]. */
@Composable
private fun GalleryPicture(image: GalleryImage, modifier: Modifier = Modifier) {
    if (image.isPlaceholder) PlatePlaceholderTile(modifier) else RemoteImage(image.url, modifier)
}
