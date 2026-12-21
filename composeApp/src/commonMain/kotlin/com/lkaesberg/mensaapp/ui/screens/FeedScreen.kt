package com.lkaesberg.mensaapp.ui.screens

import androidx.compose.foundation.text.selection.DisableSelection
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.snapping.SnapPosition
import androidx.compose.foundation.gestures.snapping.rememberSnapFlingBehavior
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CalendarMonth
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.PhotoCamera
import androidx.compose.material.icons.filled.CloudOff
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material3.Icon
import com.lkaesberg.mensaapp.photo.photoCaptureSupported
import com.lkaesberg.mensaapp.ui.components.aiImageUrl
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.lkaesberg.mensaapp.Canteen
import com.lkaesberg.mensaapp.FEED_PAST_DAYS
import com.lkaesberg.mensaapp.MealDate
import com.lkaesberg.mensaapp.MealPeriod
import com.lkaesberg.mensaapp.MealsAppState
import com.lkaesberg.mensaapp.ShelfLife
import com.lkaesberg.mensaapp.containsFavorite
import com.lkaesberg.mensaapp.defaultPeriod
import com.lkaesberg.mensaapp.feedDays
import com.lkaesberg.mensaapp.indexAtOrAfter
import com.lkaesberg.mensaapp.normalizeFavoriteKey
import com.lkaesberg.mensaapp.mealMatchesDietaryFilters
import com.lkaesberg.mensaapp.monthNeedsSaying
import com.lkaesberg.mensaapp.periodHours
import com.lkaesberg.mensaapp.separateMealsByPeriod
import com.lkaesberg.mensaapp.shouldHideAfternoonMealsForCanteenOnDate
import com.lkaesberg.mensaapp.data.CanteenStaticData
import com.lkaesberg.mensaapp.data.PriceResolver
import com.lkaesberg.mensaapp.data.MealEnrichment
import com.lkaesberg.mensaapp.data.MenuSection
import com.lkaesberg.mensaapp.data.MenuStructure
import com.lkaesberg.mensaapp.i18n.sideKindLabel
import com.lkaesberg.mensaapp.ui.MensaTheme
import com.lkaesberg.mensaapp.ui.components.CounterCard
import com.lkaesberg.mensaapp.ui.components.DateChip
import com.lkaesberg.mensaapp.ui.components.EmptyState
import com.lkaesberg.mensaapp.ui.components.FilterChipsRow
import com.lkaesberg.mensaapp.ui.components.HeaderFold
import com.lkaesberg.mensaapp.ui.components.UnfoldWhenListFits
import com.lkaesberg.mensaapp.ui.components.foldOnWheel
import com.lkaesberg.mensaapp.ui.components.PullToReload
import com.lkaesberg.mensaapp.ui.components.foldsAway
import com.lkaesberg.mensaapp.ui.components.rememberFoldOnScroll
import com.lkaesberg.mensaapp.ui.components.MealCard
import com.lkaesberg.mensaapp.ui.components.MenuSectionHeader
import com.lkaesberg.mensaapp.ui.components.SideGroupCard
import com.lkaesberg.mensaapp.ui.components.PeriodOption
import com.lkaesberg.mensaapp.ui.components.PeriodSwitch
import com.lkaesberg.mensaapp.ui.components.TimeSeparator
import kotlin.time.Clock
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.DayOfWeek
import kotlinx.datetime.LocalDate
import kotlinx.datetime.TimeZone
import kotlinx.datetime.atStartOfDayIn
import kotlinx.datetime.isoDayNumber
import kotlinx.datetime.minus
import kotlinx.datetime.plus
import kotlinx.datetime.todayIn
import kotlinx.datetime.toLocalDateTime

@Composable
fun FeedScreen(
    state: MealsAppState,
    onOpenCanteenPicker: () -> Unit,
    onOpenSearch: () -> Unit,
    onOpenNotifications: () -> Unit,
    onOpenMenu: () -> Unit,
    onOpenMealDetail: (MealDate) -> Unit,
    /** Opens the sides overview for an ISO date. */
    onOpenSides: (String) -> Unit,
    /** Opens the desserts overview for an ISO date. */
    onOpenDesserts: (String) -> Unit,
) {
    val palette = MensaTheme.palette
    val scope = rememberCoroutineScope()
    val canteens by state.canteens.collectAsState()
    val selectedCanteen by state.selectedCanteen.collectAsState()
    val mealsByDate by state.mealsByDate.collectAsState()
    val favoriteIds by state.favoritesManager.favorites.collectAsState()
    val favoriteSides by state.favoritesManager.sideFavorites.collectAsState()
    val sidePhotos by state.sidePhotos.collectAsState()
    val userRole by state.userRole.collectAsState()
    val loadFailed by state.loadFailed.collectAsState()
    val refreshing by state.refreshing.collectAsState()
    // Saveable so a filter survives opening a dish and coming back (and a
    // rotation): plain remember is dropped when the feed leaves the screen.
    val selectedFilters = rememberSaveable(
        saver = listSaver(save = { it.value.toList() }, restore = { mutableStateOf(it.toSet()) }),
    ) { mutableStateOf<Set<String>>(emptySet()) }
    // Same set the repository sorted by; recomputed here to draw the section headers.
    val staples = remember(mealsByDate) { MenuStructure.staples(mealsByDate.values.flatten()) }

    // On this screen while it can be seen (also unfocused, as a browser tab
    // beside another window): fetch what has got old (nothing at all inside
    // its shelf life), on arriving and then every few minutes, so a menu left
    // open keeps up with the kitchen.
    val lifecycleOwner = LocalLifecycleOwner.current
    LaunchedEffect(lifecycleOwner) {
        lifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (true) {
                state.loadCanteens(scope)
                delay(ShelfLife.check)
            }
        }
    }
    val reloading by state.reloading.collectAsState()

    val tz = remember { TimeZone.currentSystemDefault() }
    val today = remember(Clock.System.todayIn(tz)) { Clock.System.todayIn(tz) }
    // "Pictures marked KI are made up": until it's closed, on today's page.
    var photoHintClosed by remember { mutableStateOf(state.settings.getBoolean(PHOTO_HINT_CLOSED_KEY, false)) }
    // Every day the feed can show: the days with a plan from two weeks back
    // (to look something up) to the last one the plan covers, and today. A day
    // without a plan — a Sunday, a holiday — isn't one of them, so the date
    // strip and a swipe go straight to the next day something is served.
    val firstDate = remember(today) { today.minus(FEED_PAST_DAYS, DateTimeUnit.DAY) }
    val datesWithData: Set<LocalDate> = remember(mealsByDate, firstDate) {
        mealsByDate.filter { (day, meals) -> day >= firstDate && meals.isNotEmpty() }.keys
    }
    val allDates: List<LocalDate> = remember(today, datesWithData, firstDate) {
        feedDays(today, datesWithData, firstDate, placeholderDays = VISIBLE_DAYS)
    }
    val todayIndex = allDates.indexOf(today).coerceAtLeast(0)
    // The six days the date strip opens on: today and the next five with a plan.
    val openingDays = remember(allDates, todayIndex) { allDates.drop(todayIndex).take(VISIBLE_DAYS) }
    // The day in view outlives the list changing under it (the plan arriving,
    // a day dropping out, midnight): pages are numbered, the day is what counts.
    val dayInView = rememberSaveable(
        saver = Saver<DayInView, String>(save = { it.day.toString() }, restore = { DayInView(LocalDate.parse(it)) }),
    ) { DayInView(today) }
    val pagerState = key(allDates) {
        rememberPagerState(initialPage = indexAtOrAfter(allDates, dayInView.day)) { allDates.size }
    }
    val selectedDate = allDates.getOrElse(pagerState.currentPage) { today }
    SideEffect { dayInView.day = selectedDate }
    // The date strip opens on today and the five days after it. Like the pager it
    // is set up anew when the list of days changes, at the day it showed first:
    // a position kept by number would point at another day (the menu arriving
    // from the device's copy turned "today, first of six" into the first of
    // two weeks ago).
    val stripFirstDay = remember { mutableStateOf<LocalDate?>(null) }
    val stripState = key(allDates) {
        rememberLazyListState(
            initialFirstVisibleItemIndex = stripFirstDay.value?.let { allDates.indexOf(it) }?.takeIf { it >= 0 } ?: todayIndex,
        )
    }
    LaunchedEffect(stripState) {
        snapshotFlow { stripState.firstVisibleItemIndex }.collect { stripFirstDay.value = allDates.getOrNull(it) }
    }
    val selectedChipInView by remember(stripState, pagerState) {
        derivedStateOf {
            val first = stripState.firstVisibleItemIndex
            pagerState.currentPage in first until first + VISIBLE_DAYS
        }
    }

    val canteenInfo = remember(selectedCanteen) {
        selectedCanteen?.name?.let { CanteenStaticData.matchFor(it) }
    }
    val isCanteenPastClosing = selectedCanteen?.let { state.pastClosingTime(it) } ?: false

    // Once per session per canteen: if today is over (the canteen has closed)
    // or has nothing on the plan, open on the next day something is served.
    // The user can still swipe / tap back to today.
    var autoBumpedForCanteen by rememberSaveable { mutableStateOf<String?>(null) }
    val planLoaded = mealsByDate.isNotEmpty() && !refreshing
    val todayEmpty = planLoaded && mealsByDate[today].isNullOrEmpty()
    LaunchedEffect(selectedCanteen?.id, isCanteenPastClosing, planLoaded, todayEmpty, pagerState) {
        val canteenId = selectedCanteen?.id ?: return@LaunchedEffect
        if (autoBumpedForCanteen == canteenId) return@LaunchedEffect
        if (!isCanteenPastClosing && !todayEmpty) {
            // Nothing to skip. Settled once the plan is there; until then today may still turn out empty.
            if (planLoaded) autoBumpedForCanteen = canteenId
            return@LaunchedEffect
        }
        autoBumpedForCanteen = canteenId
        if (selectedDate == today) {
            val next = allDates.indexOfFirst { it > today }
            if (next >= 0) pagerState.scrollToPage(next)
        }
    }

    // Scrolling down a day's list folds everything but the date strip away.
    val fold = remember { HeaderFold() }
    // Another day starts with the header out.
    LaunchedEffect(pagerState.currentPage) { fold.unfold() }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(palette.paper)
    ) {
        var showDatePicker by remember { mutableStateOf(false) }
        Column(modifier = Modifier.foldsAway(folded = { fold.topFolded }, onHeight = { fold.topHeight = it })) {
        TopBar(
            canteenName = selectedCanteen?.name ?: "—",
            onMenuClick = onOpenMenu,
            onCanteenClick = onOpenCanteenPicker,
            onSearchClick = onOpenSearch,
            onNotificationClick = onOpenNotifications,
            onCalendarClick = { showDatePicker = true },
            unreadDot = (favoriteIds.isNotEmpty()),
        )
        StatusRow(
            state = state,
            canteen = selectedCanteen,
            // Dishes only — side and dessert counters aren't separate meals.
            mealCount = mealsByDate[selectedDate]?.count { !MenuStructure.isCounter(it) } ?: 0,
        )
        }
        Spacer(Modifier.height(8.dp))
        DateStrip(
            state = stripState,
            dates = allDates,
            selected = selectedDate,
            today = today,
            mealsByDate = mealsByDate,
            favoriteIds = favoriteIds,
            favoriteSides = favoriteSides,
            onSelect = { d ->
                val idx = allDates.indexOf(d).coerceAtLeast(0)
                scope.launch { pagerState.animateScrollToPage(idx) }
            },
        )
        // The strip says "Heute" and the weekdays itself. Further away (an
        // earlier day, one picked in the calendar, the first day after a
        // closed stretch) or with the selected day scrolled out of the strip,
        // the full date tells where you are.
        val beyondAWeek = selectedDate > today.plus(VISIBLE_DAYS, DateTimeUnit.DAY)
        AnimatedVisibility(visible = selectedDate !in openingDays || beyondAWeek || !selectedChipInView) {
            SelectedDateHeader(
                date = selectedDate,
                today = today,
                modifier = Modifier.padding(top = 6.dp),
                // The strip follows the pager back to its usual six days.
                onToday = if (selectedDate == today) null else {
                    { scope.launch { pagerState.animateScrollToPage(todayIndex) } }
                },
            )
        }
        if (showDatePicker) {
            DatePickerSheet(
                today = today,
                selected = selectedDate,
                datesWithData = datesWithData,
                tz = tz,
                onDismiss = { showDatePicker = false },
                onPick = { picked ->
                    showDatePicker = false
                    val idx = allDates.indexOf(picked)
                    if (idx >= 0) scope.launch { pagerState.animateScrollToPage(idx) }
                },
            )
        }
        Spacer(Modifier.height(8.dp))

        // The service each day was switched to. A day nobody switched opens on
        // the one that fits the time of day.
        var periodChoice by rememberSaveable(
            selectedCanteen?.id,
            stateSaver = listSaver<Map<String, String>, String>(
                save = { it.flatMap { (date, period) -> listOf(date, period) } },
                restore = { it.chunked(2).associate { (date, period) -> date to period } },
            ),
        ) { mutableStateOf<Map<String, String>>(emptyMap()) }
        // Subscribe so hours loading triggers recomposition of the page below.
        val canteenHoursMap by state.canteenHours.collectAsState()
        HorizontalPager(
            state = pagerState,
            modifier = Modifier.fillMaxSize(),
            // By day, so what a page remembers (its scroll position) stays with its day.
            key = { allDates.getOrNull(it)?.toString() ?: it },
        ) { pageIdx ->
            val pageDate = allDates.getOrElse(pageIdx) { today }
            val isBeforeOpening = selectedCanteen?.let { state.beforeOpeningToday(it) } ?: false
            // The day's opening hours: they decide whether there is an afternoon
            // service at all, and give both services their times.
            val openClose = selectedCanteen?.let { state.openCloseFor(it, pageDate) }
            val pageBuckets = remember(mealsByDate, pageDate, selectedFilters.value, selectedCanteen?.id, openClose) {
                // Note: we deliberately do *not* hide DB-deactivated rows on
                // today before opening any more. The scraper's deactivation
                // pass races with the upstream's morning publish, so the
                // entire day's menu can carry `deactivated_at` even though it
                // will be served. Filtering here would empty the screen
                // before lunch. The `keepTodayActive` flag below handles the
                // visual side: those rows render at full opacity until the
                // canteen actually closes.
                // Diet filters pick the main dish. Side and dessert counters mix
                // vegan and non-vegan options under one headline flag, so they
                // stay listed — as long as at least one main still matches.
                val filters = selectedFilters.value
                val all = mealsByDate[pageDate].orEmpty()
                    .filter { MenuStructure.isCounter(it) || mealMatchesDietaryFilters(it, filters) }
                    .takeIf { kept -> filters.isEmpty() || kept.any { !MenuStructure.isCounter(it) } }
                    .orEmpty()
                val hideAfternoon = shouldHideAfternoonMealsForCanteenOnDate(selectedCanteen, all, openClose?.second)
                separateMealsByPeriod(all, hideAfternoon)
            }
            val lunchMeals = pageBuckets.lunch
            val afternoonMeals = pageBuckets.afternoon
            val activeMeals = (lunchMeals + afternoonMeals).distinctBy { it.id }
            // Only treat today as "closed" once the canteen has actually opened
            // and is now past closing — before opening, the menu is still
            // mutable upstream so dimming the cards would be misleading.
            val showAsClosed = pageDate == today && isCanteenPastClosing && !isBeforeOpening
            // While the canteen is open today, force every card to render
            // active even if its `deactivated_at` is set. The scraper's
            // deactivation pass can race with the upstream's morning publish,
            // leaving real menu items flagged stale until the next scrape —
            // dimming them mid-service is misleading. After close we restore
            // the dimmed-history behaviour.
            val keepTodayActive = pageDate == today && !isCanteenPastClosing

            val s = com.lkaesberg.mensaapp.i18n.LocalStrings.current
            val locale = com.lkaesberg.mensaapp.i18n.LocalAppLocale.current
            // Two services that day: the switch picks which one the list shows.
            val twoServices = lunchMeals.isNotEmpty() && afternoonMeals.isNotEmpty()
            val now = Clock.System.now().toLocalDateTime(tz).time
            val shownPeriod = when {
                twoServices -> periodChoice[pageDate.toString()]?.let { name -> MealPeriod.entries.find { it.name == name } }
                    ?: defaultPeriod(isToday = pageDate == today, now = now)
                afternoonMeals.isNotEmpty() -> MealPeriod.Afternoon
                else -> MealPeriod.Lunch
            }
            // Lunch runs from opening to the standard German Mittagstisch
            // cutoff (14:30), the afternoon from there to closing. A day
            // without an afternoon service is one long lunch.
            val hasAfternoon = !shouldHideAfternoonMealsForCanteenOnDate(
                selectedCanteen,
                mealsByDate[pageDate].orEmpty(),
                openClose?.second,
            )
            fun hoursOf(period: MealPeriod) =
                openClose?.let { (open, close) -> periodHours(period, open, close, hasAfternoon) }

            Column(modifier = Modifier.fillMaxSize()) {
                Column(
                    modifier = Modifier.foldsAway(
                        folded = { fold.pageFolded },
                        // The page in view says how much there is to fold.
                        onHeight = { if (pageIdx == pagerState.currentPage) fold.pageHeight = it },
                    ),
                ) {
                if (twoServices) {
                    val servingNow = pageDate == today && (selectedCanteen?.let { state.openNow(it) } ?: false)
                    val periods = listOf(
                        Triple(MealPeriod.Lunch, s.periodLunch, lunchMeals),
                        Triple(MealPeriod.Afternoon, s.periodAfternoon, afternoonMeals),
                    )
                    PeriodSwitch(
                        options = periods.map { (period, name, meals) ->
                            val running = servingNow && defaultPeriod(isToday = true, now = now) == period
                            val hours = hoursOf(period)?.let { (from, to) -> "${fmtTime(from)}–${fmtTime(to)}" }
                            // Dishes only — side and dessert counters aren't separate meals.
                            val tail = if (running) s.periodRunning
                            else s.dishesCount(meals.count { !MenuStructure.isCounter(it) })
                            PeriodOption(name = name, detail = listOfNotNull(hours, tail).joinToString(" · "), runningNow = running)
                        },
                        selected = periods.indexOfFirst { it.first == shownPeriod },
                        onSelect = {
                            periodChoice = periodChoice + (pageDate.toString() to periods[it].first.name)
                            scope.launch { fold.unfold() }
                        },
                        modifier = Modifier.padding(horizontal = 12.dp),
                    )
                    Spacer(Modifier.height(8.dp))
                }
                FilterChipsRow(
                    selected = selectedFilters.value,
                    onToggle = { kind ->
                        selectedFilters.value = if (kind in selectedFilters.value)
                            selectedFilters.value - kind else selectedFilters.value + kind
                    }
                )
                Spacer(Modifier.height(4.dp))
                }

                // Nothing here yet and an answer still to come: that's loading, not an empty plan.
                val loading = mealsByDate.isEmpty() && !loadFailed && (refreshing || selectedCanteen == null)
                // Without a list there is no scrolling to bring the header back: it stays out.
                if ((loading || activeMeals.isEmpty()) && pageIdx == pagerState.currentPage) {
                    LaunchedEffect(Unit) { fold.unfold() }
                }
                PullToReload(reloading = reloading, onReload = { state.reload(scope) }) {
                if (loading) {
                    Box(modifier = Modifier.fillMaxSize().padding(top = 56.dp), contentAlignment = Alignment.TopCenter) {
                        CircularProgressIndicator(
                            color = palette.forest,
                            strokeWidth = 2.5.dp,
                            modifier = Modifier.size(28.dp),
                        )
                    }
                } else if (activeMeals.isEmpty() && loadFailed) {
                    // Scrollable, so that an empty page can be pulled down too.
                    Box(modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
                        EmptyState(
                            title = s.offlineTitle,
                            subtitle = s.offlineHint,
                            icon = Icons.Filled.CloudOff,
                            actionLabel = s.reload,
                            actionEnabled = !refreshing,
                            onAction = { state.refreshAll(scope) },
                        )
                    }
                } else if (activeMeals.isEmpty()) {
                    Box(modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
                        EmptyState(
                            title = when {
                                pageDate < today -> s.emptyPast
                                pageDate > today -> s.emptyFuture
                                else -> s.emptyToday
                            },
                            subtitle = if (pageDate < today) s.emptyPastHint else s.emptyTodayHint,
                        )
                    }
                } else {
                    val meals = if (shownPeriod == MealPeriod.Afternoon) afternoonMeals else lunchMeals
                    // Switching the service starts its list at the top.
                    val listState = rememberSaveable(shownPeriod, saver = LazyListState.Saver) { LazyListState() }
                    UnfoldWhenListFits(fold, listState, enabled = pageIdx == pagerState.currentPage)
                    LazyColumn(
                        state = listState,
                        modifier = Modifier
                            .fillMaxSize()
                            .nestedScroll(rememberFoldOnScroll(fold, listState))
                            .foldOnWheel(fold, listState),
                        contentPadding = PaddingValues(start = 12.dp, end = 12.dp, top = 4.dp, bottom = 8.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        // The switch carries the times. A day with one service says them here.
                        if (!twoServices) {
                            item(key = "sep") {
                                val word = (if (shownPeriod == MealPeriod.Afternoon) s.periodAfternoon else s.periodLunch).uppercase()
                                val hours = hoursOf(shownPeriod)?.let { (from, to) -> " · ${fmtTime(from)} – ${fmtTime(to)}" }
                                TimeSeparator(label = word + hours.orEmpty())
                            }
                        }
                        if (pageDate == today && photoCaptureSupported && !photoHintClosed &&
                            meals.any { it.meals?.photoPaths.isNullOrEmpty() && aiImageUrl(it.meals) != null }
                        ) {
                            item(key = "photo-hint") {
                                GeneratedPhotoHint(onClose = {
                                    photoHintClosed = true
                                    state.settings.putBoolean(PHOTO_HINT_CLOSED_KEY, true)
                                })
                            }
                        }
                        // Already in MenuStructure.feedOrder: mains, staples, sides, desserts.
                        // Desserts need no header: the card itself is labelled "Dessert".
                        val bySection = meals.groupBy { MenuStructure.sectionOf(it, staples) }
                        // Sides by kind, with the mains' sides sorted in (merged into
                        // the matching counter where there is one).
                        val sideGroups = MenuStructure.sideBoard(meals, locale) { s.sideKindLabel(it) }
                        val shownNames =
                            if (locale == com.lkaesberg.mensaapp.data.Locale.De) emptyMap() else MenuStructure.englishNames(meals)
                        for (section in MenuSection.entries) {
                            val sectionMeals = if (section == MenuSection.Sides) emptyList() else bySection[section].orEmpty()
                            if (sectionMeals.isEmpty() && (section != MenuSection.Sides || sideGroups.isEmpty())) continue
                            val header = when (section) {
                                MenuSection.Staples -> s.sectionStaples
                                MenuSection.Sides -> s.sectionSides
                                MenuSection.Mains, MenuSection.Desserts -> null
                            }
                            if (header != null) {
                                item(key = "hdr-$section") {
                                    MenuSectionHeader(label = header)
                                }
                            }
                            items(sectionMeals, key = { it.id }) { md ->
                                FeedMealCard(
                                    state = state,
                                    md = md,
                                    favoriteIds = favoriteIds,
                                    favoriteSides = favoriteSides,
                                    userRole = userRole,
                                    showAsClosed = showAsClosed,
                                    forceActive = keepTodayActive,
                                    onOpenMealDetail = onOpenMealDetail,
                                    onOpenDesserts = onOpenDesserts,
                                )
                            }
                            if (section == MenuSection.Sides) {
                                items(sideGroups, key = { "side-${it.kind}-${it.counter?.id ?: "menus"}" }) { group ->
                                    val counter = group.counter
                                    val info = state.selectedInfo()
                                    SideGroupCard(
                                        group = group,
                                        favoriteSides = favoriteSides,
                                        sidePhotos = sidePhotos,
                                        onClick = { onOpenSides(pageDate.toString()) },
                                        // A counter has its own price; sides from the menus use
                                        // the canteen's published side price for their kind.
                                        priceText = (counter?.let { PriceResolver.forMealDate(it, info) }
                                            ?: PriceResolver.forSideKind(group.kind, info))
                                            ?.textFor(userRole)?.takeIf { it.isNotBlank() },
                                        // Same rule as the dish cards: dimmed once the canteen has closed.
                                        deactivated = !keepTodayActive &&
                                            (showAsClosed || counter?.deactivatedAt != null),
                                        takenOff = counter?.takenOff == true,
                                        shownNames = shownNames,
                                    )
                                }
                            }
                        }
                    }
                }
                }
            }
        }
    }
}

private const val PHOTO_HINT_CLOSED_KEY = "feed_photo_hint_closed"

/** Says what the camera tag on the cards means and asks for real photos. */
@Composable
private fun GeneratedPhotoHint(onClose: () -> Unit) {
    val palette = MensaTheme.palette
    val s = com.lkaesberg.mensaapp.i18n.LocalStrings.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(palette.moss)
            .padding(start = 12.dp, top = 10.dp, bottom = 10.dp, end = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Icon(Icons.Filled.PhotoCamera, contentDescription = null, tint = palette.forest, modifier = Modifier.size(18.dp))
        Text(
            text = s.community.photoFeedHint,
            color = palette.forestDark,
            fontSize = 12.sp,
            lineHeight = 16.sp,
            fontWeight = FontWeight.Medium,
            modifier = Modifier.weight(1f),
        )
        Box(
            modifier = Modifier.size(32.dp).clip(CircleShape).clickable(onClick = onClose),
            contentAlignment = Alignment.Center,
        ) {
            Icon(Icons.Filled.Close, contentDescription = s.done, tint = palette.sub, modifier = Modifier.size(16.dp))
        }
    }
}

@Composable
private fun FeedMealCard(
    state: MealsAppState,
    md: MealDate,
    favoriteIds: Set<String>,
    favoriteSides: Set<String>,
    userRole: com.lkaesberg.mensaapp.data.UserRole,
    showAsClosed: Boolean,
    forceActive: Boolean = false,
    onOpenMealDetail: (MealDate) -> Unit,
    onOpenDesserts: (String) -> Unit,
) {
    val enriched = remember(md.id) { MealEnrichment.enrich(md) }
    val sidePhotos by state.sidePhotos.collectAsState()
    val key = enriched.cleanTitle.ifBlank { md.meals?.title ?: md.mealId }
    val isFav = favoriteIds.containsFavorite(key) || favoriteIds.containsFavorite(md.meals?.title ?: "")
    val info = state.selectedInfo()
    val resolved = PriceResolver.forMealDate(md, info)
    val per100g = com.lkaesberg.mensaapp.i18n.LocalStrings.current.per100g
    val priceText = resolved?.textFor(userRole)?.takeIf { it.isNotBlank() }
        ?.let { if (MenuStructure.isPricedPer100g(md)) "$it $per100g" else it }
    // Side and salad counters are drawn by the side board; this is the dessert.
    if (MenuStructure.isCounter(md)) {
        CounterCard(
            mealDate = md,
            onClick = { onOpenDesserts(md.servedOn) },
            priceText = priceText,
            favoriteSides = favoriteSides,
            forceDeactivated = showAsClosed,
            forceActive = forceActive,
            sidePhotos = sidePhotos,
        )
        return
    }
    MealCard(
        mealDate = md,
        isFavorite = isFav,
        onClick = { onOpenMealDetail(md) },
        onFavoriteToggle = {
            // Toggle by clean title so the same dish stays starred across visits.
            state.favoritesManager.toggleFavorite(key)
        },
        priceText = priceText,
        favoriteHint = null,
        enriched = enriched,
        forceDeactivated = showAsClosed,
        forceActive = forceActive,
        favoriteSides = favoriteSides,
    )
}

@Composable
private fun TopBar(
    canteenName: String,
    onMenuClick: () -> Unit,
    onCanteenClick: () -> Unit,
    onSearchClick: () -> Unit,
    onNotificationClick: () -> Unit,
    onCalendarClick: () -> Unit,
    unreadDot: Boolean,
) {
    val palette = MensaTheme.palette
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Box(
            modifier = Modifier
                .size(40.dp)
                .clip(RoundedCornerShape(12.dp))
                .background(palette.moss)
                .clickable { onMenuClick() },
            contentAlignment = Alignment.Center,
        ) {
            Icon(Icons.Filled.Menu, null, tint = palette.forestDark, modifier = Modifier.size(20.dp))
        }
        Row(
            modifier = Modifier
                .clip(RoundedCornerShape(100.dp))
                .background(palette.moss)
                .clickable { onCanteenClick() }
                .padding(horizontal = 14.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Text(
                text = canteenName,
                color = palette.forestDark,
                fontSize = 15.sp,
                fontWeight = FontWeight.SemiBold,
            )
            Icon(Icons.Filled.KeyboardArrowDown, null, tint = palette.forest, modifier = Modifier.size(16.dp))
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(0.dp)) {
            Box(
                modifier = Modifier.size(40.dp).clickable { onSearchClick() },
                contentAlignment = Alignment.Center,
            ) {
                Icon(Icons.Filled.Search, null, tint = palette.forest, modifier = Modifier.size(20.dp))
            }
            Box(
                modifier = Modifier.size(40.dp).clickable { onCalendarClick() },
                contentAlignment = Alignment.Center,
            ) {
                Icon(Icons.Filled.CalendarMonth, null, tint = palette.forest, modifier = Modifier.size(20.dp))
            }
            Box(
                modifier = Modifier.size(40.dp).clickable { onNotificationClick() },
                contentAlignment = Alignment.Center,
            ) {
                Icon(Icons.Filled.Notifications, null, tint = palette.forest, modifier = Modifier.size(20.dp))
                if (unreadDot) {
                    Box(
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .padding(end = 8.dp, top = 8.dp)
                            .size(8.dp)
                            .clip(CircleShape)
                            .background(palette.amber)
                    )
                }
            }
        }
    }
}

@Composable
private fun StatusRow(
    state: MealsAppState,
    canteen: Canteen?,
    mealCount: Int,
) {
    val palette = MensaTheme.palette
    val occupancyMap by state.occupancy.collectAsState()
    val occupancyProfile by state.occupancyProfile.collectAsState()
    val isOpen = canteen?.let { state.openNow(it) } ?: false
    val closesAt = canteen?.let { state.closesAt(it) }
    val s = com.lkaesberg.mensaapp.i18n.LocalStrings.current
    val statusText = if (isOpen && closesAt != null) s.openUntil(closesAt) else s.closedLabel
    val statusColor = if (isOpen) palette.open else palette.closed
    // How busy it is compared to usual, while open. It takes the dish count's
    // place: on a day with two services the switch below counts the dishes.
    val busy = canteen?.id?.takeIf { isOpen }
        ?.let { state.liveOccupancy(it, occupancyMap, occupancyProfile) }
        ?.let { com.lkaesberg.mensaapp.ui.components.occupancyShort(it.level, s) }
    Row(
        modifier = Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 0.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Box(
            modifier = Modifier.size(6.dp).clip(CircleShape).background(statusColor),
        )
        Text(
            text = statusText,
            color = palette.sub,
            fontSize = 12.sp,
            fontWeight = FontWeight.Medium,
            maxLines = 1,
        )
        val detail = busy ?: s.dishesCount(mealCount).takeIf { mealCount > 0 }
        if (detail != null) {
            Text("·", color = palette.sub.copy(alpha = 0.5f), fontSize = 12.sp)
            Text(
                text = detail,
                color = palette.sub,
                fontSize = 12.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

/** How many days the date strip shows side by side. */
private const val VISIBLE_DAYS = 6

/** The day the feed shows. Plain, not state: only read when the pager is set up anew. */
private class DayInView(var day: LocalDate)

/**
 * The days as a strip that scrolls sideways. It opens on today and the five
 * days after it, each as wide as when the strip was fixed; earlier days (and
 * later ones) come in by swiping the strip. It follows the selected day only
 * when that leaves the six on screen — swiping the menu past either end takes
 * the strip along, anything inside leaves it where it is. Coming back to one
 * of the opening six puts all six back.
 */
@Composable
private fun DateStrip(
    state: LazyListState,
    dates: List<LocalDate>,
    selected: LocalDate,
    today: LocalDate,
    mealsByDate: Map<LocalDate, List<MealDate>>,
    favoriteIds: Set<String>,
    favoriteSides: Set<String>,
    onSelect: (LocalDate) -> Unit,
) {
    // Favourite sides and desserts mark a day too.
    val favoriteSideKeys = remember(favoriteSides) { favoriteSides.mapTo(HashSet()) { normalizeFavoriteKey(it) } }
    val s = com.lkaesberg.mensaapp.i18n.LocalStrings.current
    val labels = s.weekdaysShort
    val selectedIndex = dates.indexOf(selected)
    val todayIndex = dates.indexOf(today)
    // Keyed by the day: when the list changes under an unchanged day the strip stays put.
    LaunchedEffect(selected) {
        if (selectedIndex < 0) return@LaunchedEffect
        val first = state.firstVisibleItemIndex
        val firstIsCut = state.firstVisibleItemScrollOffset > 0
        val inView = selectedIndex in first until first + VISIBLE_DAYS && !(selectedIndex == first && firstIsCut)
        when {
            inView -> Unit
            // Back among today and the next five: show those six, as always.
            todayIndex >= 0 && selectedIndex in todayIndex until todayIndex + VISIBLE_DAYS ->
                state.animateScrollToItem(todayIndex)
            selectedIndex <= first -> state.animateScrollToItem(selectedIndex)
            else -> state.animateScrollToItem(selectedIndex - (VISIBLE_DAYS - 1))
        }
    }
    BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
        val edge = 12.dp
        val gap = 6.dp
        val chipWidth = (maxWidth - edge * 2 - gap * (VISIBLE_DAYS - 1)) / VISIBLE_DAYS
        LazyRow(
            state = state,
            contentPadding = PaddingValues(horizontal = edge),
            horizontalArrangement = Arrangement.spacedBy(gap),
            // Comes to rest on whole days, so six always fill the width.
            flingBehavior = rememberSnapFlingBehavior(state, SnapPosition.Start),
        ) {
            items(dates, key = { it.toString() }) { d ->
                val meals = mealsByDate[d].orEmpty()
                val pickable = remember(meals) { MenuStructure.pickableItems(meals) }
                val hasFav = meals.any { md ->
                    val key = MealEnrichment.enrich(md).cleanTitle.ifBlank { md.meals?.title ?: "" }
                    favoriteIds.containsFavorite(key) || favoriteIds.containsFavorite(md.meals?.title ?: "")
                } || pickable.any { it in favoriteSideKeys }
                DateChip(
                    label = when {
                        // Today says so itself, in place of a "Heute" line under the strip.
                        d == today -> s.today
                        // After a closed stretch into another month: "Jan 11", not a bare "Mo 11".
                        monthNeedsSaying(dates.getOrNull(dates.indexOf(d) - 1), d) ->
                            s.monthsShort.getOrElse(d.monthNumber - 1) { "" }
                        else -> labels[(d.dayOfWeek.isoDayNumber - 1).coerceAtLeast(0).coerceAtMost(6)]
                    },
                    day = d.dayOfMonth,
                    isToday = d == today,
                    isSelected = d == selected,
                    hasFavorite = hasFav,
                    modifier = Modifier.width(chipWidth),
                    onClick = { onSelect(d) },
                )
            }
        }
    }
}

@Composable
private fun SelectedDateHeader(
    date: LocalDate,
    today: LocalDate,
    modifier: Modifier = Modifier,
    /** Shown at the right as "Heute" when set: jumps back to today. */
    onToday: (() -> Unit)? = null,
) {
    val palette = MensaTheme.palette
    val s = com.lkaesberg.mensaapp.i18n.LocalStrings.current
    val diff = (date.toEpochDays() - today.toEpochDays()).toInt()
    val weekday = s.weekdaysLong.getOrElse((date.dayOfWeek.isoDayNumber - 1).coerceIn(0, 6)) { "" }
    val month = s.monthsShort.getOrElse((date.monthNumber - 1).coerceIn(0, 11)) { "" }
    val dayLine = "$weekday, ${date.dayOfMonth}. $month ${date.year}"
    val prefix = when (diff) {
        0 -> s.today
        1 -> s.tomorrow
        -1 -> s.yesterday
        else -> null
    }
    Row(
        modifier = modifier.fillMaxWidth().padding(horizontal = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        if (prefix != null) {
            Text(
                text = prefix.uppercase(),
                color = palette.forestDark,
                fontSize = 11.sp,
                fontWeight = FontWeight.ExtraBold,
                letterSpacing = 1.sp,
            )
            Text("·", color = palette.sub.copy(alpha = 0.5f), fontSize = 11.sp)
        }
        Text(
            text = dayLine,
            color = palette.ink,
            fontSize = 14.sp,
            fontWeight = FontWeight.Bold,
            letterSpacing = (-0.2).sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        if (onToday != null) {
            Text(
                text = s.today,
                color = palette.forest,
                fontSize = 13.sp,
                fontWeight = FontWeight.Bold,
                modifier = Modifier
                    .clip(RoundedCornerShape(8.dp))
                    .clickable(role = Role.Button, onClick = onToday)
                    .padding(horizontal = 8.dp, vertical = 4.dp),
            )
        }
    }
}

@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
private fun DatePickerSheet(
    today: LocalDate,
    selected: LocalDate,
    datesWithData: Set<LocalDate>,
    tz: TimeZone,
    onDismiss: () -> Unit,
    onPick: (LocalDate) -> Unit,
) {
    // Convert "available data" dates to UTC midnight epoch millis — Material's
    // DatePicker compares by UTC midnight. We use the system TZ for display.
    val allowedMillis = remember(datesWithData) {
        datesWithData.map {
            it.atStartOfDayIn(TimeZone.UTC).toEpochMilliseconds()
        }.toSet()
    }
    val initialMillis = remember(selected) {
        selected.atStartOfDayIn(TimeZone.UTC).toEpochMilliseconds()
    }
    val state = androidx.compose.material3.rememberDatePickerState(
        initialSelectedDateMillis = initialMillis,
        selectableDates = object : androidx.compose.material3.SelectableDates {
            override fun isSelectableDate(utcTimeMillis: Long): Boolean =
                utcTimeMillis in allowedMillis
            override fun isSelectableYear(year: Int): Boolean = true
        },
    )
    val s = com.lkaesberg.mensaapp.i18n.LocalStrings.current
    // Dialogs and sheets are their own layer: the web app's page-wide SelectionContainer
    // (wasmJsMain/main.kt) must not reach in, a press on their text crashes it there.
    DisableSelection {
        androidx.compose.material3.DatePickerDialog(
            onDismissRequest = onDismiss,
            confirmButton = {
                androidx.compose.material3.TextButton(onClick = {
                    val millis = state.selectedDateMillis ?: return@TextButton
                    val picked = kotlinx.datetime.Instant.fromEpochMilliseconds(millis)
                        .toLocalDateTime(TimeZone.UTC).date
                    onPick(picked)
                }) { Text("OK") }
            },
            dismissButton = {
                androidx.compose.material3.TextButton(onClick = onDismiss) { Text(s.back) }
            },
        ) {
            androidx.compose.material3.DatePicker(state = state)
        }
    }
}

private fun fmtTime(t: kotlinx.datetime.LocalTime): String =
    "${t.hour.toString().padStart(2, '0')}:${t.minute.toString().padStart(2, '0')}"

