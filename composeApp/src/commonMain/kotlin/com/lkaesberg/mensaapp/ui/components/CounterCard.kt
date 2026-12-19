package com.lkaesberg.mensaapp.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.lkaesberg.mensaapp.MealDate
import com.lkaesberg.mensaapp.containsSide
import com.lkaesberg.mensaapp.data.Locale
import com.lkaesberg.mensaapp.data.MenuStructure
import com.lkaesberg.mensaapp.data.SideGroup
import com.lkaesberg.mensaapp.i18n.LocalAppLocale
import com.lkaesberg.mensaapp.i18n.LocalStrings
import com.lkaesberg.mensaapp.ui.MensaTheme
import com.lkaesberg.mensaapp.ui.MonoNumericStyle

/**
 * Card for a side, salad or dessert counter: the counter name, its price,
 * and everything it offers. These aren't dishes on their own — at Mensa am
 * Turm the "Stärkebeilage" is Senf-Kartoffeln, Pommes frites, Tomatennudeln
 * and Kräuterpüree, one of which you pick — so every option gets the same
 * row with its own small picture, not one photo of whichever upstream
 * happened to list first. Favourite sides carry a star.
 */
@Composable
fun CounterCard(
    mealDate: MealDate,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    priceText: String? = null,
    favoriteSides: Set<String> = emptySet(),
    /** Same contract as [MealCard]. */
    forceDeactivated: Boolean = false,
    forceActive: Boolean = false,
    /** Guest photos by [MenuStructure.sideKey]; the newest replaces the generated picture. */
    sidePhotos: Map<String, List<String>> = emptyMap(),
) {
    val locale = LocalAppLocale.current
    val isDeactivated = mealDate.takenOff || (!forceActive && (mealDate.deactivatedAt != null || forceDeactivated))
    val options = remember(mealDate.id, mealDate.meals, locale) { MenuStructure.counterOptions(mealDate, locale) }
    // Favourites and pictures are keyed by the German name; line the English
    // options up by position when both lists match, otherwise use what's shown.
    val german = remember(mealDate.id, mealDate.meals, locale) {
        val de = if (locale == Locale.De) options else MenuStructure.counterOptions(mealDate, Locale.De)
        options.mapIndexed { i, shown -> if (de.size == options.size) de[i] else shown }
    }
    val favorites = remember(german, favoriteSides) { german.map { favoriteSides.containsSide(it) } }
    OptionsCard(
        label = MenuStructure.displayCategory(mealDate.category, com.lkaesberg.mensaapp.i18n.LocalAppLocale.current),
        options = options,
        pictures = german,
        favorites = favorites,
        priceText = priceText,
        deactivated = isDeactivated,
        takenOff = mealDate.takenOff,
        onClick = onClick,
        modifier = modifier,
        sidePhotos = sidePhotos,
    )
}

/**
 * A group of the day's sides ([MenuStructure.sideBoard]): a side counter with
 * the matching sides of the mains merged in, or the mains' sides of one kind
 * where there's no counter. Names are German — favourites and photos use them.
 */
@Composable
fun SideGroupCard(
    group: SideGroup,
    favoriteSides: Set<String>,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    priceText: String? = null,
    deactivated: Boolean = false,
    /** The group's counter was taken off during service: "Nicht mehr da" instead of the price. */
    takenOff: Boolean = false,
    /** Guest photos by [MenuStructure.sideKey]; the newest replaces the generated picture. */
    sidePhotos: Map<String, List<String>> = emptyMap(),
    /** What to show for a German name ([MenuStructure.englishNames]); the German name where it has none. */
    shownNames: Map<String, String> = emptyMap(),
) {
    OptionsCard(
        label = group.label,
        options = group.items.map { shownNames[it.trim().lowercase()] ?: it },
        pictures = group.items,
        favorites = group.items.map { favoriteSides.containsSide(it) },
        priceText = priceText,
        deactivated = deactivated || takenOff,
        takenOff = takenOff,
        onClick = onClick,
        modifier = modifier,
        sidePhotos = sidePhotos,
    )
}

// Same shell as MealCard. Each option shows its own picture, so there's no
// photo or icon tile on the left.
@Composable
private fun OptionsCard(
    label: String,
    options: List<String>,
    /** German name of each option: its picture and favourite key. */
    pictures: List<String>,
    favorites: List<Boolean>,
    priceText: String?,
    deactivated: Boolean,
    takenOff: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    sidePhotos: Map<String, List<String>> = emptyMap(),
) {
    val palette = MensaTheme.palette
    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(palette.surface)
            .border(1.dp, palette.hair, RoundedCornerShape(16.dp))
            .alpha(if (deactivated) 0.5f else 1f)
            .clickable { onClick() }
            .padding(12.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Eyebrow(text = label, modifier = Modifier.weight(1f, fill = false))
            if (takenOff) {
                Text(
                    text = LocalStrings.current.takenOff,
                    color = palette.sub,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                )
            } else if (priceText != null) {
                Text(
                    text = priceText,
                    color = palette.forestDark,
                    fontSize = 14.sp,
                    style = MonoNumericStyle,
                    fontWeight = FontWeight.Bold,
                )
            }
        }
        Spacer(Modifier.height(8.dp))
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            options.forEachIndexed { i, option ->
                val picture = pictures.getOrElse(i) { option }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    SidePhoto(
                        name = picture,
                        modifier = Modifier.size(32.dp),
                        radius = 8.dp,
                        guestPath = sidePhotos[MenuStructure.sideKey(picture)]?.firstOrNull(),
                    )
                    Spacer(Modifier.width(10.dp))
                    Text(
                        text = option,
                        color = palette.ink,
                        fontSize = 13.sp,
                        lineHeight = 17.sp,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                    if (favorites.getOrElse(i) { false }) {
                        Spacer(Modifier.width(4.dp))
                        Icon(Icons.Filled.Star, contentDescription = null, tint = palette.amber, modifier = Modifier.size(12.dp))
                    }
                }
            }
        }
    }
}

/** Small left-aligned header between the mains and the side/dessert counters. */
@Composable
fun MenuSectionHeader(label: String, modifier: Modifier = Modifier) {
    Text(
        text = label,
        color = MensaTheme.palette.sub,
        fontSize = 10.sp,
        fontWeight = FontWeight.Bold,
        letterSpacing = 1.sp,
        modifier = modifier.padding(start = 4.dp, top = 6.dp),
    )
}
