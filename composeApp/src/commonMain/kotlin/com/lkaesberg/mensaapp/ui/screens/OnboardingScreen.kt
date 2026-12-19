package com.lkaesberg.mensaapp.ui.screens

import com.lkaesberg.mensaapp.i18n.LocalStrings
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
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AccessTime
import androidx.compose.material.icons.filled.Apartment
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.lkaesberg.mensaapp.Meal
import com.lkaesberg.mensaapp.MealsAppState
import com.lkaesberg.mensaapp.WhatsNew
import com.lkaesberg.mensaapp.data.CanteenStaticData
import com.lkaesberg.mensaapp.ui.MensaPalette
import com.lkaesberg.mensaapp.ui.MensaTheme
import com.lkaesberg.mensaapp.ui.components.DietPip
import com.lkaesberg.mensaapp.ui.components.Plate
import kotlin.random.Random

@Composable
fun OnboardingScreen(
    state: MealsAppState,
    requestNotificationPermission: ((granted: Boolean) -> Unit) -> Unit,
    onComplete: () -> Unit,
) {
    val palette = MensaTheme.palette
    val scope = rememberCoroutineScope()
    var step by remember { mutableStateOf(0) }
    val canteens by state.canteens.collectAsState()
    val upcomingMap by state.upcomingAcrossCanteens.collectAsState()
    val notificationsSupported = remember { state.notificationScheduler.isSupported() }
    val stepCount = if (notificationsSupported) 4 else 3

    LaunchedEffect(Unit) {
        state.loadCanteens(scope)
        state.loadUpcomingAcrossCanteens(scope)
    }

    // Pick two random meals with real photos for the welcome hero. Stable
    // for the lifetime of the screen so the images don't flicker as the
    // user moves between steps; reseeds when fresh data arrives.
    val heroMeals = remember(upcomingMap.size) { pickHeroMeals(upcomingMap) }

    val finishOnboarding: () -> Unit = {
        state.settings.putBoolean("onboarded", true)
        // A new user has seen everything there is: no "what's new" after the onboarding.
        WhatsNew.markSeen(state.settings)
        onComplete()
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(palette.paper)
            .navigationBarsPadding()
            .padding(horizontal = 22.dp, vertical = 20.dp),
    ) {
        StepIndicator(step = step, totalSteps = stepCount, palette = palette)
        Spacer(Modifier.height(20.dp))

        Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
            when (step) {
                0 -> WelcomeStep(palette, heroMeals)
                1 -> FeaturesStep(palette)
                2 -> ChooseCanteenStep(state, palette)
                else -> NotificationsStep(palette)
            }
        }

        Spacer(Modifier.height(12.dp))
        when {
            step == stepCount - 1 && notificationsSupported -> {
                // Final step: enable notifications + finish
                Button(
                    onClick = {
                        // Optimistically enable; if the user declines the
                        // system dialog we revert so the master switch in
                        // Settings reflects reality.
                        state.settings.putBoolean("notif_favorites", true)
                        state.notificationScheduler.setEnabled(
                            enabled = true,
                            leadDays = state.settings.getInt("notif_lead_days", 3),
                            hourOfDay = state.settings.getInt("notif_time_hour", 9),
                        )
                        requestNotificationPermission { granted ->
                            if (!granted) {
                                state.settings.putBoolean("notif_favorites", false)
                                state.notificationScheduler.setEnabled(
                                    enabled = false,
                                    leadDays = state.settings.getInt("notif_lead_days", 3),
                                    hourOfDay = state.settings.getInt("notif_time_hour", 9),
                                )
                            }
                        }
                        finishOnboarding()
                    },
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(100.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = palette.forest, contentColor = palette.onAccent),
                    contentPadding = PaddingValues(vertical = 14.dp),
                ) {
                    Text(LocalStrings.current.settingsAllowNotifications, fontWeight = FontWeight.Bold, fontSize = 14.sp)
                }
                Spacer(Modifier.height(12.dp))
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { finishOnboarding() },
                    contentAlignment = Alignment.Center,
                ) {
                    Text(LocalStrings.current.settingsContinueWithoutNotifications, color = palette.sub, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                }
            }
            step == stepCount - 1 -> {
                // Last step but notifications aren't supported (iOS / wasm) —
                // just finish.
                Button(
                    onClick = { finishOnboarding() },
                    enabled = canContinue(step, state, canteens),
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(100.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = palette.forest, contentColor = palette.onAccent),
                    contentPadding = PaddingValues(vertical = 14.dp),
                ) {
                    Text(LocalStrings.current.onboardingStart, fontWeight = FontWeight.Bold, fontSize = 14.sp)
                }
                Spacer(Modifier.height(12.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(
                        modifier = Modifier.clickable { step -= 1 }.padding(8.dp),
                    ) {
                        Text(LocalStrings.current.back, color = palette.sub, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                    }
                }
            }
            else -> {
                Button(
                    onClick = { step += 1 },
                    enabled = canContinue(step, state, canteens),
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(100.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = palette.forest, contentColor = palette.onAccent),
                    contentPadding = PaddingValues(vertical = 14.dp),
                ) {
                    Text(LocalStrings.current.next, fontWeight = FontWeight.Bold, fontSize = 14.sp)
                }
                Spacer(Modifier.height(12.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (step > 0) {
                        Box(
                            modifier = Modifier.clickable { step -= 1 }.padding(8.dp),
                        ) {
                            Text(LocalStrings.current.back, color = palette.sub, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                        }
                    } else {
                        Spacer(Modifier.width(0.dp))
                    }
                    Box(
                        modifier = Modifier.clickable { finishOnboarding() }.padding(8.dp),
                    ) {
                        Text(LocalStrings.current.skip, color = palette.sub, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                    }
                }
            }
        }
    }
}

private fun canContinue(step: Int, state: MealsAppState, canteens: List<com.lkaesberg.mensaapp.Canteen>): Boolean = when (step) {
    2 -> state.selectedCanteen.value != null || canteens.isEmpty()
    else -> true
}

@Composable
private fun StepIndicator(step: Int, totalSteps: Int, palette: MensaPalette) {
    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        repeat(totalSteps) { i ->
            Box(
                modifier = Modifier
                    .weight(1f)
                    .height(3.dp)
                    .clip(RoundedCornerShape(2.dp))
                    .background(if (i <= step) palette.forest else palette.hair)
            )
        }
    }
}

// ── Step 0 — welcome ───────────────────────────────────────────────────────
@Composable
private fun WelcomeStep(palette: MensaPalette, heroMeals: List<Meal>) {
    Column(modifier = Modifier.fillMaxSize()) {
        Hero(palette, heroMeals)
        Spacer(Modifier.height(8.dp))
        Text(
            text = LocalStrings.current.onboardingTagline,
            color = palette.ink,
            fontSize = 28.sp,
            fontWeight = FontWeight.ExtraBold,
            letterSpacing = (-0.6).sp,
        )
        Text(
            text = LocalStrings.current.onboardingTaglineRest,
            color = palette.forest,
            fontSize = 28.sp,
            fontWeight = FontWeight.ExtraBold,
            letterSpacing = (-0.6).sp,
        )
        Spacer(Modifier.height(12.dp))
        Text(
            text = LocalStrings.current.onboardingIntro,
            color = palette.sub,
            fontSize = 14.sp,
            lineHeight = 20.sp,
        )
    }
}

@Composable
private fun Hero(palette: MensaPalette, heroMeals: List<Meal>) {
    Box(
        modifier = Modifier.fillMaxWidth().height(200.dp),
        contentAlignment = Alignment.Center,
    ) {
        Box(
            modifier = Modifier
                .size(180.dp)
                .clip(CircleShape)
                .background(palette.moss)
        )
        Box(
            modifier = Modifier
                .padding(start = 100.dp, top = 30.dp)
                .size(70.dp)
                .clip(CircleShape)
                .background(palette.amberLight)
        )
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            HeroPlateCard(heroMeals.getOrNull(0), -7f, "vegan", palette)
            Spacer(Modifier.width(0.dp))
            HeroPlateCard(heroMeals.getOrNull(1), 5f, "vegetarisch", palette)
        }
    }
}

@Composable
private fun HeroPlateCard(meal: Meal?, rotation: Float, fallbackDietKind: String, palette: MensaPalette) {
    val dietKind = meal?.icons?.firstOrNull() ?: fallbackDietKind
    Column(
        modifier = Modifier
            .clip(RoundedCornerShape(18.dp))
            .background(palette.surface)
            .border(1.dp, palette.hair, RoundedCornerShape(18.dp))
            .rotate(rotation)
            .padding(8.dp),
    ) {
        Plate(meal = meal, size = 80.dp, radius = 12.dp)
        Row(
            modifier = Modifier.padding(top = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            DietPip(kind = dietKind, size = 12.dp)
            Text("★", color = palette.amber, fontSize = 11.sp, fontWeight = FontWeight.Bold)
        }
    }
}

private fun pickHeroMeals(
    upcomingMap: Map<Pair<com.lkaesberg.mensaapp.Canteen, kotlinx.datetime.LocalDate>, List<com.lkaesberg.mensaapp.MealDate>>,
): List<Meal> {
    val all = upcomingMap.values.asSequence()
        .flatten()
        .mapNotNull { it.meals }
        .distinctBy { it.id }
        .toList()
    // Prefer real photos (imagePath), but fall back to the generic per-category
    // image so the welcome hero almost always has actual food on it instead of
    // the tinted placeholder box.
    val realPhotos = all.filter { !it.imagePath.isNullOrBlank() }
    val pool = if (realPhotos.size >= 2) realPhotos
        else all.filter { !it.imagePath.isNullOrBlank() || !it.imagePathGeneric.isNullOrBlank() }
    if (pool.size < 2) return pool
    val rng = Random.Default
    val first = pool.random(rng)
    val second = (pool - first).random(rng)
    return listOf(first, second)
}

// ── Step 1 — features ──────────────────────────────────────────────────────
@Composable
private fun FeaturesStep(palette: MensaPalette) {
    Column(modifier = Modifier.fillMaxSize()) {
        Text(
            text = LocalStrings.current.onboardingHowItHelps,
            color = palette.ink,
            fontSize = 26.sp,
            fontWeight = FontWeight.ExtraBold,
            letterSpacing = (-0.5).sp,
        )
        Spacer(Modifier.height(8.dp))
        Text(
            text = LocalStrings.current.onboardingFeaturesIntro,
            color = palette.sub,
            fontSize = 14.sp,
            lineHeight = 20.sp,
        )
        Spacer(Modifier.height(20.dp))
        FeatureBullet(
            icon = Icons.Filled.Star,
            title = LocalStrings.current.onboardingFeatureFavorites,
            subtitle = LocalStrings.current.onboardingFeatureFavoritesHint,
            palette = palette,
        )
        Spacer(Modifier.height(12.dp))
        FeatureBullet(
            icon = Icons.Filled.AccessTime,
            title = LocalStrings.current.onboardingFeaturePlan,
            subtitle = LocalStrings.current.onboardingFeaturePlanHint,
            palette = palette,
        )
        Spacer(Modifier.height(12.dp))
        FeatureBullet(
            icon = Icons.Filled.Notifications,
            title = LocalStrings.current.onboardingFeaturePush,
            subtitle = LocalStrings.current.onboardingFeaturePushHint,
            palette = palette,
        )
    }
}

@Composable
private fun FeatureBullet(icon: ImageVector, title: String, subtitle: String, palette: MensaPalette) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.Top,
    ) {
        Box(
            modifier = Modifier
                .size(38.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(palette.moss),
            contentAlignment = Alignment.Center,
        ) {
            Icon(icon, null, tint = palette.forestDark, modifier = Modifier.size(19.dp))
        }
        Column(modifier = Modifier.weight(1f)) {
            Text(title, color = palette.ink, fontSize = 14.sp, fontWeight = FontWeight.Bold)
            Text(subtitle, color = palette.sub, fontSize = 12.sp, lineHeight = 17.sp)
        }
    }
}

// ── Step 2 — pick a canteen ────────────────────────────────────────────────
@Composable
private fun ChooseCanteenStep(state: MealsAppState, palette: MensaPalette) {
    val scope = rememberCoroutineScope()
    val canteens by state.canteens.collectAsState()
    val selected by state.selectedCanteen.collectAsState()
    Column(modifier = Modifier.fillMaxSize()) {
        Text(
            text = LocalStrings.current.onboardingPickCanteen,
            color = palette.ink,
            fontSize = 26.sp,
            fontWeight = FontWeight.ExtraBold,
            letterSpacing = (-0.5).sp,
        )
        Spacer(Modifier.height(8.dp))
        Text(
            text = LocalStrings.current.onboardingPickCanteenHint,
            color = palette.sub,
            fontSize = 14.sp,
            lineHeight = 20.sp,
        )
        Spacer(Modifier.height(16.dp))
        if (canteens.isEmpty()) {
            Text(
                text = LocalStrings.current.onboardingLoadingCanteens,
                color = palette.sub,
                fontSize = 13.sp,
            )
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                items(canteens.sortedBy { it.name.lowercase() }, key = { it.id }) { canteen ->
                    val info = CanteenStaticData.matchFor(canteen.name)
                    val isSelected = canteen.id == selected?.id
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(14.dp))
                            .background(palette.surface)
                            .border(
                                width = if (isSelected) 2.dp else 1.dp,
                                color = if (isSelected) palette.forest else palette.hair,
                                shape = RoundedCornerShape(14.dp),
                            )
                            .clickable { state.selectCanteen(scope, canteen) }
                            .padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Box(
                            modifier = Modifier
                                .size(36.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .background(if (isSelected) palette.forest else palette.moss),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                Icons.Filled.Apartment,
                                null,
                                tint = if (isSelected) palette.onAccent else palette.forestDark,
                                modifier = Modifier.size(18.dp),
                            )
                        }
                        Column(modifier = Modifier.weight(1f)) {
                            Text(canteen.name, color = palette.ink, fontSize = 14.sp, fontWeight = FontWeight.Bold)
                            if (info != null) {
                                Text(
                                    text = info.address.substringAfter(", ").take(40),
                                    color = palette.sub,
                                    fontSize = 11.sp,
                                )
                            }
                        }
                        if (isSelected) {
                            Icon(
                                Icons.Filled.CheckCircle,
                                null,
                                tint = palette.forest,
                                modifier = Modifier.size(20.dp),
                            )
                        }
                    }
                }
            }
        }
    }
}

// ── Step 3 — notifications ────────────────────────────────────────────────
@Composable
private fun NotificationsStep(palette: MensaPalette) {
    Column(modifier = Modifier.fillMaxSize()) {
        Text(
            text = LocalStrings.current.settingsNotificationsToggle,
            color = palette.ink,
            fontSize = 26.sp,
            fontWeight = FontWeight.ExtraBold,
            letterSpacing = (-0.5).sp,
        )
        Spacer(Modifier.height(8.dp))
        Text(
            text = LocalStrings.current.onboardingPushHint,
            color = palette.sub,
            fontSize = 14.sp,
            lineHeight = 20.sp,
        )
        Spacer(Modifier.height(20.dp))
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(14.dp))
                .background(palette.surface)
                .border(1.dp, palette.hair, RoundedCornerShape(14.dp))
                .padding(12.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.Top,
        ) {
            Box(
                modifier = Modifier.size(38.dp).clip(RoundedCornerShape(10.dp)).background(palette.forest),
                contentAlignment = Alignment.Center,
            ) {
                Icon(Icons.Filled.Notifications, null, tint = palette.onAccent, modifier = Modifier.size(18.dp))
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(LocalStrings.current.onboardingPreviewLabel, color = palette.sub, fontSize = 9.sp, fontWeight = FontWeight.Bold, letterSpacing = 0.6.sp)
                Spacer(Modifier.height(2.dp))
                Text(LocalStrings.current.onboardingPreviewTitle, color = palette.ink, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                Text("Zentralmensa · 3,80 €", color = palette.sub, fontSize = 11.sp)
            }
        }
        Spacer(Modifier.height(12.dp))
        Text(
            text = LocalStrings.current.onboardingPushLater,
            color = palette.sub,
            fontSize = 12.sp,
            lineHeight = 17.sp,
        )
    }
}
