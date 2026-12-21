package com.lkaesberg.mensaapp.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentSize
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.InlineTextContent
import androidx.compose.foundation.text.appendInlineContent
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.outlined.StarOutline
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.Placeholder
import androidx.compose.ui.text.PlaceholderVerticalAlign
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.lkaesberg.mensaapp.MealDate
import com.lkaesberg.mensaapp.containsSide
import com.lkaesberg.mensaapp.shownRating
import com.lkaesberg.mensaapp.data.Locale
import com.lkaesberg.mensaapp.data.EnrichedMeal
import com.lkaesberg.mensaapp.data.MealEnrichment
import com.lkaesberg.mensaapp.data.MenuStructure
import com.lkaesberg.mensaapp.i18n.LocalAppLocale
import com.lkaesberg.mensaapp.i18n.LocalStrings
import com.lkaesberg.mensaapp.i18n.alternativesFor
import com.lkaesberg.mensaapp.i18n.sidesFor
import com.lkaesberg.mensaapp.i18n.titleFor
import com.lkaesberg.mensaapp.ui.MensaTheme
import com.lkaesberg.mensaapp.photo.photoCaptureSupported
import kotlin.time.Clock
import kotlinx.datetime.LocalDate
import kotlinx.datetime.TimeZone
import kotlinx.datetime.todayIn
import com.lkaesberg.mensaapp.ui.MonoNumericStyle

/**
 * Compact horizontal meal card used by the daily feed.
 * 76×76 image left and, exactly as tall, the text right of it: diet symbol,
 * counter, rating and price; the dish; and one line with what comes with it,
 * ending in the favourite star.
 *
 * @param favoriteHint optional inline note like "Favorit · auch Do" rendered
 *                     in an amber chip below the meta row when [isFavorite].
 * @param priceText pre-formatted price string, e.g. "4,20 €" — null hides the price.
 */
@Composable
fun MealCard(
    mealDate: MealDate,
    isFavorite: Boolean,
    onClick: () -> Unit,
    onFavoriteToggle: () -> Unit,
    modifier: Modifier = Modifier,
    priceText: String? = null,
    favoriteHint: String? = null,
    enriched: EnrichedMeal = MealEnrichment.enrich(mealDate),
    /** Force the card into the deactivated visual state (e.g. canteen past closing). */
    forceDeactivated: Boolean = false,
    /**
     * Override that wins over both [forceDeactivated] and the row's own
     * `deactivated_at`. Used when today's canteen hasn't opened yet — the
     * scraper may have already deactivated some rows, but the menu can
     * still change upstream, so dimming them now is misleading.
     */
    forceActive: Boolean = false,
    /** Favourite side dishes; one served with this dish is starred in the sides line. */
    favoriteSides: Set<String> = emptySet(),
) {
    val palette = MensaTheme.palette
    // Taken off during service: dimmed even while the canteen is open.
    val takenOff = mealDate.takenOff
    val isDeactivated = takenOff || (!forceActive && (mealDate.deactivatedAt != null || forceDeactivated))
    val s = LocalStrings.current
    val locale = LocalAppLocale.current
    val titleText = mealDate.meals?.titleFor(locale)?.takeIf { it.isNotBlank() }
        ?: enriched.cleanTitle.ifBlank { mealDate.meals?.title.orEmpty() }
    val sidesText = mealDate.meals?.sidesFor(locale).orEmpty()
        .ifEmpty { enriched.sides }
    // What comes with the dish, in one line: the real sides (fries, rice, salad)
    // first, then sauces, dressings and garnishes. Their pictures are on the
    // dish's page and in the sides section below the dishes.
    val sidesLine = remember(mealDate.meals, sidesText, favoriteSides) {
        val german = mealDate.meals?.sidesFor(Locale.De).orEmpty().ifEmpty { enriched.sides }
        // A buffet's items and a Frittenchef topping aren't sides.
        val separable = MenuStructure.hasSeparableSides(mealDate)
        val parts = sidesText.mapIndexed { i, shown ->
            // Kinds and favourites go by the German names.
            val de = if (german.size == sidesText.size) german[i] else shown
            val real = separable && MenuStructure.sideChoices(de).isNotEmpty()
            Triple(shown, real, real && favoriteSides.containsSide(de))
        }
        parts.filter { it.second } + parts.filterNot { it.second }
    }
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(palette.surface)
            .border(1.dp, palette.hair, RoundedCornerShape(16.dp))
            .alpha(if (isDeactivated) 0.5f else 1f)
            .clickable { onClick() }
            .padding(12.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        // A real photo can be taken today (or for yesterday evening): the
        // camera tag on a generated picture asks for one.
        val askForPhoto = remember(mealDate.servedOn, isDeactivated) {
            val day = runCatching { LocalDate.parse(mealDate.servedOn) }.getOrNull()
            val today = Clock.System.todayIn(TimeZone.currentSystemDefault())
            photoCaptureSupported && !isDeactivated && !MenuStructure.isCounter(mealDate) &&
                day != null && day.toEpochDays() in (today.toEpochDays() - 1)..today.toEpochDays()
        }
        Plate(meal = mealDate.meals, size = PlateSize, radius = 12.dp, askForPhoto = askForPhoto)
        // As tall as the picture: kind, counter, rating and price on top, the
        // name under it, and on the bottom line what comes with the dish, with
        // the favourite star at its end. (Larger system fonts make it grow.)
        Column(modifier = Modifier.weight(1f).heightIn(min = PlateSize)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                // What kind of dish it is leads the card, next to the counter's name.
                mealDate.meals?.icons.orEmpty().forEach { kind ->
                    DietPip(kind = kind, size = 16.dp)
                    Spacer(Modifier.width(4.dp))
                }
                Row(
                    modifier = Modifier.weight(1f).padding(start = 2.dp, end = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Eyebrow(
                        text = MenuStructure.displayCategory(mealDate.category, com.lkaesberg.mensaapp.i18n.LocalAppLocale.current),
                        modifier = Modifier.weight(1f, fill = false),
                        maxLines = 1,
                        lineHeight = 16.sp,
                    )
                    val rating = mealDate.meals?.shownRating()?.average
                    if (rating != null) {
                        Spacer(Modifier.width(8.dp))
                        Icon(
                            imageVector = Icons.Filled.Star,
                            contentDescription = null,
                            tint = palette.amber,
                            modifier = Modifier.size(12.dp),
                        )
                        Spacer(Modifier.width(2.dp))
                        Text(
                            text = formatRating(rating),
                            color = palette.sub,
                            fontSize = 11.sp,
                            lineHeight = 16.sp,
                            fontWeight = FontWeight.SemiBold,
                            style = MonoNumericStyle,
                            maxLines = 1,
                        )
                    }
                }
                if (takenOff) {
                    Text(
                        text = s.takenOff,
                        color = palette.sub,
                        fontSize = 12.sp,
                        lineHeight = 16.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                    )
                } else if (priceText != null) {
                    Text(
                        text = priceText,
                        color = palette.forestDark,
                        fontSize = 14.sp,
                        lineHeight = 16.sp,
                        style = MonoNumericStyle,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                    )
                }
            }
            Spacer(Modifier.height(2.dp))
            Text(
                text = titleText,
                color = palette.ink,
                fontSize = 15.sp,
                fontWeight = FontWeight.Bold,
                lineHeight = 19.sp,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            // Buffet counters (Beats&Bites) list several "<dish> auf <base>" pairs.
            val moreAtCounter = mealDate.meals?.alternativesFor(locale).orEmpty().size
            val moreLine: @Composable () -> Unit = {
                Text(
                    text = s.moreAtCounter(moreAtCounter),
                    color = palette.forest,
                    fontSize = 11.sp,
                    lineHeight = 16.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            // With sides as well, it gets a line of its own above them.
            if (moreAtCounter > 0 && sidesLine.isNotEmpty()) {
                Spacer(Modifier.height(2.dp))
                moreLine()
            }
            Spacer(Modifier.height(2.dp))
            // A one-line name leaves room: the bottom line stays level with the picture's edge.
            Spacer(Modifier.weight(1f))
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                    if (sidesLine.isNotEmpty()) {
                        // A favourite side keeps its star, in the line instead of a chip of its own.
                        val line = buildAnnotatedString {
                            sidesLine.forEachIndexed { i, (name, _, favorite) ->
                                if (i > 0) append(" · ")
                                if (favorite) {
                                    appendInlineContent(FAVORITE_SIDE_STAR, "★")
                                    withStyle(SpanStyle(color = palette.amberDark, fontWeight = FontWeight.SemiBold)) {
                                        append(" ")
                                        append(name)
                                    }
                                } else {
                                    append(name)
                                }
                            }
                        }
                        Text(
                            text = line,
                            color = palette.sub,
                            fontSize = 12.5.sp,
                            lineHeight = 16.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            // An icon, not a "★" character: not every platform's font has that glyph.
                            inlineContent = mapOf(
                                FAVORITE_SIDE_STAR to InlineTextContent(
                                    Placeholder(12.sp, 12.sp, PlaceholderVerticalAlign.TextCenter),
                                ) {
                                    Icon(Icons.Filled.Star, contentDescription = null, tint = palette.amber)
                                },
                            ),
                        )
                    } else if (moreAtCounter > 0) {
                        moreLine()
                    }
                }
                // The star takes a small slot in the line; the area to hit is larger than it.
                Box(modifier = Modifier.size(FavoriteSlot), contentAlignment = Alignment.Center) {
                    Box(
                        modifier = Modifier
                            .wrapContentSize(unbounded = true)
                            .size(32.dp)
                            .clip(CircleShape)
                            .clickable { onFavoriteToggle() },
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = if (isFavorite) Icons.Filled.Star else Icons.Outlined.StarOutline,
                            contentDescription = if (isFavorite) s.unfavorite else s.favorite,
                            tint = if (isFavorite) palette.amber else palette.sub,
                            modifier = Modifier.size(FavoriteSlot),
                        )
                    }
                }
            }
            if (isFavorite && favoriteHint != null) {
                Spacer(Modifier.height(6.dp))
                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(6.dp))
                        .background(palette.amberLight)
                        .padding(horizontal = 8.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Icon(
                        imageVector = Icons.Filled.Notifications,
                        contentDescription = null,
                        tint = palette.amberDark,
                        modifier = Modifier.size(11.dp),
                    )
                    Text(
                        text = favoriteHint,
                        color = palette.amberDark,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
            }
        }
    }
}

private const val FAVORITE_SIDE_STAR = "favorite-side-star"

/** The dish's picture; the text beside it fills exactly this height. */
private val PlateSize = 76.dp

/** The favourite star's place at the end of the bottom line. */
private val FavoriteSlot = 18.dp

// "4,2" / "4,3" — one decimal, comma separator (matches German conventions
// and the price text style). Inputs above 5 (impossible per spec) are
// clamped so a glitched value can't render as "12,3".
internal fun formatRating(value: Float): String {
    val clamped = value.coerceIn(0f, 5f)
    val tenths = (clamped * 10f + 0.5f).toInt()
    val whole = tenths / 10
    val frac = tenths % 10
    return "$whole,$frac"
}
