package com.lkaesberg.mensaapp.ui.screens

import com.lkaesberg.mensaapp.i18n.roleShort
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.PhotoCamera
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.outlined.StarOutline
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.min
import androidx.compose.ui.unit.sp
import com.lkaesberg.mensaapp.MealDate
import com.lkaesberg.mensaapp.MealsAppState
import com.lkaesberg.mensaapp.containsFavorite
import com.lkaesberg.mensaapp.containsSide
import com.lkaesberg.mensaapp.photo.photoCaptureSupported
import com.lkaesberg.mensaapp.ui.components.PhotoCredit
import com.lkaesberg.mensaapp.ui.components.ReplaceGeneratedPhoto
import com.lkaesberg.mensaapp.ui.components.aiImageUrl
import com.lkaesberg.mensaapp.shownRating
import com.lkaesberg.mensaapp.data.Locale
import com.lkaesberg.mensaapp.data.MealEnrichment
import com.lkaesberg.mensaapp.data.MenuStructure
import com.lkaesberg.mensaapp.data.PriceResolver
import com.lkaesberg.mensaapp.data.UserRole
import com.lkaesberg.mensaapp.i18n.LocalAppLocale
import com.lkaesberg.mensaapp.i18n.LocalStrings
import com.lkaesberg.mensaapp.i18n.alternativesFor
import com.lkaesberg.mensaapp.i18n.sidesFor
import com.lkaesberg.mensaapp.i18n.titleFor
import com.lkaesberg.mensaapp.ui.MensaTheme
import com.lkaesberg.mensaapp.ui.MonoNumericStyle
import com.lkaesberg.mensaapp.ui.components.AllergenChips
import com.lkaesberg.mensaapp.ui.components.DietPip
import com.lkaesberg.mensaapp.ui.components.FoodInfoNotice
import com.lkaesberg.mensaapp.ui.components.PageDots
import com.lkaesberg.mensaapp.ui.components.SidePhoto
import com.lkaesberg.mensaapp.ui.components.DeletePhotoDialog
import com.lkaesberg.mensaapp.ui.components.DeletePhotoLink
import com.lkaesberg.mensaapp.ui.components.ReportPhotoDialog
import com.lkaesberg.mensaapp.ui.components.ReportPhotoLink
import com.lkaesberg.mensaapp.ui.components.PhotoGallery
import com.lkaesberg.mensaapp.ui.components.mealGallery
import kotlinx.coroutines.launch
import kotlin.time.Clock
import kotlinx.datetime.LocalDate
import kotlinx.datetime.TimeZone
import kotlinx.datetime.todayIn

/** Tallest the square hero gets; on wider screens the picture is cropped to this height. */
private val MAX_HERO_HEIGHT = 560.dp

@Composable
fun MealDetailScreen(
    state: MealsAppState,
    dateId: String,
    onBack: () -> Unit,
    onAddPhoto: () -> Unit = {},
    onOpenLeaderboard: () -> Unit = {},
    /** Opens a side's own page: the day it is served and its [MenuStructure.sideKey]. */
    onOpenSide: (date: String, sideKey: String) -> Unit = { _, _ -> },
) {
    val palette = MensaTheme.palette
    val mealsByDate by state.mealsByDate.collectAsState()
    val favoriteIds by state.favoritesManager.favorites.collectAsState()
    val sideFavorites by state.favoritesManager.sideFavorites.collectAsState()
    val sidePhotos by state.sidePhotos.collectAsState()
    val history by state.history.collectAsState()
    val canteenInfo = state.selectedInfo()
    val userRole by state.userRole.collectAsState()
    val scope = rememberCoroutineScope()
    val selectedCanteen by state.selectedCanteen.collectAsState()
    // Force a fresh history load on every entry — the shared `state.history`
    // can carry stale data from another screen (e.g. AllMealsArchive uses a
    // 365-day window, so re-entering MealDetail without re-fetching could
    // surface a "zuletzt" that's older than necessary or, worse, picked up
    // before the repo's `lt today` filter was applied to the cached set).
    LaunchedEffect(selectedCanteen?.id, Unit) {
        if (selectedCanteen != null) state.loadHistoryForSelected(scope)
    }
    val today = remember { Clock.System.todayIn(TimeZone.currentSystemDefault()) }

    val target = remember(mealsByDate, dateId) {
        mealsByDate.values.flatten().firstOrNull { it.id == dateId }
    }
    if (target == null) {
        Box(modifier = Modifier.fillMaxSize().background(palette.paper), contentAlignment = Alignment.Center) {
            Text(LocalStrings.current.mealNotFound, color = palette.ink)
        }
        return
    }
    val enriched = remember(target.id) { MealEnrichment.enrich(target) }
    val key = enriched.cleanTitle.ifBlank { target.meals?.title ?: target.mealId }
    val isFav = favoriteIds.containsFavorite(key) || favoriteIds.containsFavorite(target.meals?.title ?: "")
    val myRatings by state.myRatings.collectAsState()
    var ratingError by remember(dateId) { mutableStateOf(false) }
    val servedOn = remember(target.servedOn) { runCatching { LocalDate.parse(target.servedOn) }.getOrNull() }
    // Sides with their own page that day: the page looks the name up on the
    // day's plan, so only those open.
    val openableSides = remember(mealsByDate, servedOn) {
        servedOn?.let { mealsByDate[it] }?.let(MenuStructure::sideAndDessertNames).orEmpty()
            .mapTo(HashSet()) { MenuStructure.sideKey(it) }
    }
    // A side/dessert counter is several dishes under one name: nothing to photograph or rate as one.
    val isCounterTarget = MenuStructure.isCounter(target)
    // Photos only while the dish is on a plan (today, or yesterday evening's upload);
    // ratings once it has been served — the server enforces both too.
    val canAddPhoto = photoCaptureSupported && !isCounterTarget && servedOn != null &&
        servedOn.toEpochDays() in (today.toEpochDays() - 1)..today.toEpochDays()
    val canRate = !isCounterTarget && servedOn != null && servedOn <= today
    val priceTriple = remember(target.id, target.priceStudents, target.priceEmployees, target.priceGuests, canteenInfo?.slug) {
        PriceResolver.forMealDate(target, canteenInfo)
            ?.let { Triple(it.students, it.employees, it.guests) }
    }

    // Guest photos (newest first), then the generated image; swipeable when there are several.
    val gallery = remember(target.meals?.photoPaths, target.meals?.imagePath, target.meals?.imagePathGeneric) {
        mealGallery(target.meals)
    }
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

    Box(modifier = Modifier.fillMaxSize()) {
    LazyColumn(
        modifier = Modifier.fillMaxSize().background(palette.paper),
        contentPadding = PaddingValues(bottom = 96.dp),
    ) {
        item {
            // Square like the photos and generated images, so the whole picture
            // shows without pulling; capped on wide screens (web, tablets).
            BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(min(maxWidth, MAX_HERO_HEIGHT)),
            ) {
                PhotoGallery(images = gallery, pagerState = pagerState, modifier = Modifier.fillMaxSize())
                // Only behind the buttons, so the photo itself stays uncovered.
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(96.dp)
                        .background(Brush.verticalGradient(listOf(Color.Black.copy(alpha = 0.25f), Color.Transparent)))
                )
                Row(
                    modifier = Modifier.fillMaxWidth().padding(12.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Box(
                        modifier = Modifier
                            .size(38.dp)
                            .clip(CircleShape)
                            .background(palette.paper.copy(alpha = 0.92f))
                            .clickable { onBack() },
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, null, tint = palette.ink, modifier = Modifier.size(20.dp))
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (canAddPhoto) {
                            Box(
                                modifier = Modifier
                                    .size(38.dp)
                                    .clip(CircleShape)
                                    .background(palette.paper.copy(alpha = 0.92f))
                                    .clickable { onAddPhoto() },
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(
                                    Icons.Filled.PhotoCamera,
                                    LocalStrings.current.photoAdd,
                                    tint = palette.ink,
                                    modifier = Modifier.size(20.dp),
                                )
                            }
                        }
                        Box(
                            modifier = Modifier
                                .size(38.dp)
                                .clip(CircleShape)
                                .background(palette.paper.copy(alpha = 0.92f))
                                .clickable { state.favoritesManager.toggleFavorite(key) },
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                if (isFav) Icons.Filled.Star else Icons.Outlined.StarOutline,
                                null,
                                tint = if (isFav) palette.amber else palette.ink,
                                modifier = Modifier.size(20.dp),
                            )
                        }
                    }
                }
                // Category pill and page dots share one line, centred on each other.
                Row(
                    modifier = Modifier
                        .align(Alignment.BottomStart)
                        .fillMaxWidth()
                        .padding(16.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(100.dp))
                            .background(palette.amber)
                            .padding(horizontal = 10.dp, vertical = 4.dp),
                    ) {
                        Text(
                            text = "${MenuStructure.displayCategory(target.category, LocalAppLocale.current).uppercase()} · ${(if ((target.mealPeriod ?: "lunch").lowercase() == "afternoon") LocalStrings.current.periodAfternoon else LocalStrings.current.periodLunch).uppercase()}",
                            color = palette.onAccent,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Bold,
                            letterSpacing = 0.6.sp,
                        )
                    }
                    // A small dark backing keeps the dots readable on light and
                    // dark photos alike.
                    if (gallery.size > 1) {
                        PageDots(
                            count = gallery.size,
                            current = pagerState.currentPage,
                            color = palette.onAccent,
                            modifier = Modifier
                                .clip(RoundedCornerShape(100.dp))
                                .background(Color.Black.copy(alpha = 0.35f))
                                .padding(horizontal = 8.dp, vertical = 7.dp),
                        )
                    }
                }
            }
            }
        }
        item {
            Column(modifier = Modifier.padding(horizontal = 16.dp)) {
                // The photo ends in a hard edge now, so the title needs room.
                Spacer(Modifier.height(16.dp))
                val locale = LocalAppLocale.current
                // A side/dessert counter is titled by the counter, not by
                // whichever of its options upstream happened to list first.
                val isCounter = MenuStructure.isCounter(target)
                Text(
                    text = if (isCounter) MenuStructure.displayCategory(target.category, LocalAppLocale.current)
                    else target.meals?.titleFor(locale)?.takeIf { it.isNotBlank() }
                        ?: enriched.cleanTitle.ifBlank { target.meals?.title.orEmpty() },
                    color = palette.ink,
                    fontSize = 24.sp,
                    fontWeight = FontWeight.ExtraBold,
                    letterSpacing = (-0.3).sp,
                    lineHeight = 28.sp,
                )
                val lastServed = remember(history, target.id, enriched.cleanTitle, today) {
                    val titleKey = enriched.cleanTitle.ifBlank { target.meals?.title ?: "" }
                    val legacy = target.meals?.title ?: ""
                    val todayEpoch = today.toEpochDays()
                    history.asSequence()
                        .filter { md ->
                            md.id != target.id && run {
                                val k = md.meals?.cleanTitle ?: md.meals?.title ?: ""
                                k == titleKey || md.meals?.title == legacy
                            }
                        }
                        .mapNotNull { runCatching { LocalDate.parse(it.servedOn) }.getOrNull() }
                        .filter { it.toEpochDays() < todayEpoch }
                        .maxByOrNull { it.toEpochDays() }
                }
                if (lastServed != null && !isCounter) {
                    Spacer(Modifier.height(8.dp))
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Filled.History,
                            contentDescription = null,
                            tint = palette.sub,
                            modifier = Modifier.size(13.dp),
                        )
                        Text(
                            text = LocalStrings.current.lastServed(relativeAgo(today, lastServed, LocalStrings.current)),
                            color = palette.sub,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Medium,
                        )
                    }
                }
                // Our own ratings once there are any; the Studentenwerk's until then.
                val shownRating = target.meals?.shownRating()
                if (shownRating != null) {
                    Spacer(Modifier.height(8.dp))
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Star,
                            contentDescription = null,
                            tint = palette.amber,
                            modifier = Modifier.size(14.dp),
                        )
                        Text(
                            text = com.lkaesberg.mensaapp.ui.components.formatRating(shownRating.average) + " / 5,0",
                            color = palette.sub,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                            style = MonoNumericStyle,
                        )
                        if (shownRating.count != null) {
                            Text(
                                text = "· " + LocalStrings.current.ratingsCount(shownRating.count),
                                color = palette.sub,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Medium,
                            )
                        }
                    }
                }
                // Which picture is showing: a guest photo and who took it, or the generated one.
                val shownImage = gallery.getOrNull(pagerState.currentPage)
                if (shownImage != null && !shownImage.isPlaceholder && (shownImage.byGuests || aiImageUrl(target.meals) != null)) {
                    Spacer(Modifier.height(8.dp))
                    PhotoCredit(
                        shown = shownImage,
                        info = shownImage.path?.let { photoInfo[it] },
                        mine = shownImage.path != null && shownImage.path in myPhotos,
                        onDelete = { deletePath = shownImage.path },
                        onReport = { reportPath = shownImage.path },
                        onOpenLeaderboard = onOpenLeaderboard,
                        onToggleLike = { shownImage.path?.let(state::togglePhotoLike) },
                    )
                }
                // Only a made-up picture so far: ask those eating it for a real one.
                if (canAddPhoto && gallery.none { it.byGuests } && aiImageUrl(target.meals) != null) {
                    Spacer(Modifier.height(12.dp))
                    ReplaceGeneratedPhoto(onTakePhoto = onAddPhoto)
                }
                Spacer(Modifier.height(12.dp))
                val dietLabels = target.meals?.icons.orEmpty()
                if (dietLabels.isEmpty()) {
                    // No pill reads as "no meat", "no lactose": say that nothing arrived.
                    Text(LocalStrings.current.legal.noLabelsProvided, color = palette.ink, fontSize = 13.sp)
                }
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    dietLabels.forEach { kind ->
                        Row(
                            modifier = Modifier
                                .clip(RoundedCornerShape(100.dp))
                                .background(palette.moss)
                                .border(1.dp, palette.hair, RoundedCornerShape(100.dp))
                                .padding(horizontal = 10.dp, vertical = 5.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            DietPip(kind = kind, size = 14.dp)
                            Text(
                                text = com.lkaesberg.mensaapp.ui.DietColors.longLabel(kind, LocalStrings.current),
                                color = palette.forestDark,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.SemiBold,
                            )
                        }
                    }
                }
                Spacer(Modifier.height(8.dp))
                FoodInfoNotice(LocalStrings.current.legal.dietNotice)
            }
        }
        if (canRate) {
            item {
                YourRating(
                    stars = myRatings[target.mealId],
                    onRate = { stars ->
                        scope.launch {
                            if (!state.rateMeal(target.mealId, stars)) ratingError = true
                        }
                        ratingError = false
                    },
                    error = ratingError,
                )
            }
        }
        // Sides — locale-aware (English variants from <essen2_eng>, with
        // German fallback) and falling back to the enrichment-derived list
        // for legacy rows where structured sides aren't populated. A side or
        // dessert counter lists what it offers instead: those aren't sides of
        // the headline item but alternatives to it.
        item {
            val locale = LocalAppLocale.current
            val strings = LocalStrings.current
            if (MenuStructure.isCounter(target)) {
                BulletList(strings.counterOptions, MenuStructure.counterOptions(target, locale))
            } else {
                // Real sides get a star; favourites are keyed by the German name,
                // lined up by position when the English list has the same length.
                // A buffet lists what's on it — not sides to pick, so no stars there.
                val isBuffet = MenuStructure.isPricedPer100g(target)
                // A Frittenchef plate: what it lists is the choice of topping, one dish
                // with the fries. A row per option, but no stars and no side pictures.
                val combined = MenuStructure.isCombinedDish(target)
                val separable = !isBuffet && !combined
                val shown = target.meals?.sidesFor(locale).orEmpty().ifEmpty { enriched.sides }
                val german = target.meals?.sidesFor(Locale.De).orEmpty().ifEmpty { enriched.sides }
                // A choice ("Maisgemüse oder Bohnensalat mit Schmand") is a row per
                // side, so each gets its own picture, star and page, the same as on
                // the sides screen. When the English text doesn't split the same
                // way, the choice stays one row.
                val rows = remember(shown, german, isBuffet, locale) {
                    shown.flatMapIndexed { i, side ->
                        val de = if (german.size == shown.size) german[i] else side
                        val deParts = MenuStructure.choiceParts(de)
                        val shownParts = MenuStructure.choiceParts(side, locale)
                        if (!isBuffet && deParts.size > 1 && shownParts.size == deParts.size) {
                            shownParts.zip(deParts).map { (text, name) -> SideLine(text, name) }
                        } else {
                            listOf(SideLine(side, de))
                        }
                    }
                }
                BulletList(
                    label = if (combined) strings.counterOptions else strings.sides,
                    entries = rows.map { it.text },
                    favoriteKeys = rows.map { row -> row.german.takeIf { separable && MenuStructure.isRealSide(it) } },
                    favoriteSides = sideFavorites,
                    onToggleFavorite = { state.favoritesManager.toggleSideFavorite(it) },
                    pictures = rows.map { if (separable) MenuStructure.sideChoices(it.german) else emptyList() },
                    sidePhotos = sidePhotos,
                    openableSides = openableSides,
                    onOpenSide = { key -> servedOn?.let { onOpenSide(it.toString(), key) } },
                )
                BulletList(strings.alsoAtCounter, target.meals?.alternativesFor(locale).orEmpty())
            }
        }
        if (priceTriple != null) {
            item {
                Column(
                    modifier = Modifier
                        .padding(horizontal = 16.dp, vertical = 8.dp)
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .background(palette.surface)
                        .border(1.dp, palette.hair, RoundedCornerShape(14.dp))
                        .padding(16.dp)
                ) {
                    Text(
                        text = if (MenuStructure.isPricedPer100g(target)) LocalStrings.current.pricePer100g
                        else LocalStrings.current.price,
                        color = palette.sub,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = 1.sp,
                    )
                    Spacer(Modifier.height(10.dp))
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceAround) {
                        PriceCell(LocalStrings.current.roleShort(UserRole.Studierend), priceTriple.first, userRole == UserRole.Studierend, palette)
                        Box(modifier = Modifier.width(1.dp).height(48.dp).background(palette.hair))
                        PriceCell(LocalStrings.current.roleShort(UserRole.Bedienstet), priceTriple.second, userRole == UserRole.Bedienstet, palette)
                        Box(modifier = Modifier.width(1.dp).height(48.dp).background(palette.hair))
                        PriceCell(LocalStrings.current.roleShort(UserRole.Gast), priceTriple.third, userRole == UserRole.Gast, palette)
                    }
                }
            }
        }
        // Always there: a missing block would read as "no allergens".
        item {
            val legal = LocalStrings.current.legal
            Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
                Text(
                    text = LocalStrings.current.allergens,
                    color = palette.sub,
                    fontSize = 10.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 1.sp,
                )
                Spacer(Modifier.height(8.dp))
                if (enriched.allergens.isEmpty()) {
                    Text(
                        text = if (enriched.additives.isEmpty()) legal.nothingProvided else legal.noAllergensProvided,
                        color = palette.ink,
                        fontSize = 13.sp,
                    )
                    if (enriched.additives.isNotEmpty()) Spacer(Modifier.height(8.dp))
                }
                if (enriched.allergens.isNotEmpty() || enriched.additives.isNotEmpty()) {
                    AllergenChips(allergens = enriched.allergens, additives = enriched.additives)
                }
                Spacer(Modifier.height(10.dp))
                FoodInfoNotice(
                    if (isCounterTarget) legal.allergenNotice + " " + legal.counterNotice else legal.allergenNotice,
                )
            }
        }
        if (isFav) {
            item {
                Row(
                    modifier = Modifier
                        .padding(horizontal = 16.dp, vertical = 8.dp)
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(palette.amberLight)
                        .border(1.dp, Color(0xFFEAD7A8), RoundedCornerShape(12.dp))
                        .padding(14.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.Top,
                ) {
                    Box(
                        modifier = Modifier
                            .size(32.dp)
                            .clip(CircleShape)
                            .background(palette.amber),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(Icons.Filled.Notifications, null, tint = palette.onAccent, modifier = Modifier.size(16.dp))
                    }
                    Column {
                        Text(
                            LocalStrings.current.reminderTitle,
                            color = palette.amberDark,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Bold,
                        )
                        Text(
                            text = LocalStrings.current.reminderText,
                            color = palette.amberDark.copy(alpha = 0.9f),
                            fontSize = 12.sp,
                            lineHeight = 16.sp,
                        )
                    }
                }
            }
        }
    }

    } // wrapper Box
}

/** Five stars to rate the dish; filled up to the rating this install gave. */
@Composable
private fun YourRating(stars: Int?, onRate: (Int) -> Unit, error: Boolean) {
    val palette = MensaTheme.palette
    val s = LocalStrings.current
    Column(modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 22.dp)) {
        Text(
            text = s.yourRating,
            color = palette.sub,
            fontSize = 10.sp,
            fontWeight = FontWeight.Bold,
            letterSpacing = 1.sp,
        )
        Spacer(Modifier.height(4.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(2.dp)) {
            for (n in 1..5) {
                val filled = stars != null && n <= stars
                Box(
                    modifier = Modifier.size(40.dp).clip(CircleShape).clickable { onRate(n) },
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = if (filled) Icons.Filled.Star else Icons.Outlined.StarOutline,
                        contentDescription = s.rateStars(n),
                        tint = if (filled) palette.amber else palette.sub,
                        modifier = Modifier.size(28.dp),
                    )
                }
            }
        }
        if (error) {
            Text(s.ratingFailed, color = palette.closed, fontSize = 12.sp)
        }
    }
}

@Composable
private fun BulletList(
    label: String,
    entries: List<String>,
    /** Per entry: the side's favourite key, or null for no star (sauces, garnish). */
    favoriteKeys: List<String?> = emptyList(),
    favoriteSides: Set<String> = emptySet(),
    onToggleFavorite: (String) -> Unit = {},
    /** Per entry: German names of the real sides it offers, each shown as a picture in place of the dot. */
    pictures: List<List<String>> = emptyList(),
    /** Guest photos by [MenuStructure.sideKey]; the newest replaces the generated picture. */
    sidePhotos: Map<String, List<String>> = emptyMap(),
    /** [MenuStructure.sideKey]s of the pictured sides that have their own page. */
    openableSides: Set<String> = emptySet(),
    onOpenSide: (sideKey: String) -> Unit = {},
) {
    if (entries.isEmpty()) return
    val palette = MensaTheme.palette
    Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 22.dp)) {
        Text(
            text = label,
            color = palette.sub,
            fontSize = 10.sp,
            fontWeight = FontWeight.Bold,
            letterSpacing = 1.sp,
        )
        Spacer(Modifier.height(8.dp))
        entries.forEachIndexed { i, entry ->
            val choices = pictures.getOrNull(i).orEmpty()
            // The row opens its first side; with a choice, each picture opens its own.
            val rowKey = choices.map { MenuStructure.sideKey(it) }.firstOrNull { it in openableSides }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .then(
                        if (rowKey != null) Modifier.clip(RoundedCornerShape(10.dp)).clickable { onOpenSide(rowKey) }
                        else Modifier,
                    )
                    .padding(vertical = if (pictures.any { it.isNotEmpty() }) 8.dp else 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                if (choices.isNotEmpty()) {
                    // A choice the English text doesn't split the same way stays
                    // one row: two pictures, each opening its own side.
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        choices.forEach { choice ->
                            val key = MenuStructure.sideKey(choice)
                            SidePhoto(
                                name = choice,
                                modifier = Modifier
                                    .size(40.dp)
                                    .then(
                                        if (choices.size > 1 && key in openableSides) {
                                            Modifier.clip(RoundedCornerShape(10.dp)).clickable { onOpenSide(key) }
                                        } else {
                                            Modifier
                                        },
                                    ),
                                radius = 10.dp,
                                guestPath = sidePhotos[key]?.firstOrNull(),
                            )
                        }
                    }
                } else if (pictures.any { it.isNotEmpty() }) {
                    // A sauce among pictured sides: the dot sits where a picture would.
                    Box(modifier = Modifier.size(40.dp), contentAlignment = Alignment.Center) {
                        Box(modifier = Modifier.size(6.dp).clip(CircleShape).background(palette.forest))
                    }
                } else {
                    Box(modifier = Modifier.size(6.dp).clip(CircleShape).background(palette.forest))
                }
                Text(entry, color = palette.ink, fontSize = 14.sp, modifier = Modifier.weight(1f))
                val key = favoriteKeys.getOrNull(i)
                if (key != null) {
                    val isFavorite = favoriteSides.containsSide(key)
                    Box(
                        modifier = Modifier.size(28.dp).clip(CircleShape).clickable { onToggleFavorite(key) },
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = if (isFavorite) Icons.Filled.Star else Icons.Outlined.StarOutline,
                            contentDescription = if (isFavorite) LocalStrings.current.unfavorite else LocalStrings.current.favorite,
                            tint = if (isFavorite) palette.amber else palette.sub,
                            modifier = Modifier.size(18.dp),
                        )
                    }
                }
            }
            if (i < entries.size - 1) {
                Box(modifier = Modifier.fillMaxWidth().height(1.dp).background(palette.hair))
            }
        }
    }
}

/** One row of a dish's sides: the text shown and its German name (picture, star, page). */
private data class SideLine(val text: String, val german: String)

@Composable
private fun PriceCell(label: String, value: String, highlight: Boolean, palette: com.lkaesberg.mensaapp.ui.MensaPalette) {
    val display = if (value.isBlank()) "—" else "$value €"
    val available = value.isNotBlank()
    Column(
        modifier = Modifier.padding(horizontal = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(label, color = palette.sub, fontSize = 10.sp, fontWeight = FontWeight.SemiBold)
        Spacer(Modifier.height(4.dp))
        Text(
            text = display,
            color = if (highlight && available) palette.forestDark else palette.sub,
            fontSize = if (highlight && available) 22.sp else 18.sp,
            fontWeight = FontWeight.ExtraBold,
            style = MonoNumericStyle,
        )
    }
}

