package com.lkaesberg.mensaapp.ui.screens

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedButton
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
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.lkaesberg.mensaapp.MealsAppState
import com.lkaesberg.mensaapp.community.UploadResult
import com.lkaesberg.mensaapp.data.MealEnrichment
import com.lkaesberg.mensaapp.data.MenuStructure
import com.lkaesberg.mensaapp.i18n.LocalAppLocale
import com.lkaesberg.mensaapp.i18n.LocalStrings
import com.lkaesberg.mensaapp.i18n.titleFor
import com.lkaesberg.mensaapp.photo.PhotoCapture
import com.lkaesberg.mensaapp.data.PhotographerNames
import com.lkaesberg.mensaapp.ui.MensaTheme
import com.lkaesberg.mensaapp.ui.components.Eyebrow
import com.lkaesberg.mensaapp.ui.components.PrivacyPolicyLink
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.decodeToImageBitmap

private sealed interface Step {
    data object Terms : Step
    data object Capture : Step
    data object Review : Step
    data object Uploading : Step
    data class Finished(val result: UploadResult) : Step
}

/**
 * Taking a photo of a dish: camera with the framing guide, a look at the shot,
 * then the automatic check. A photo the check isn't sure about leads straight
 * back to the camera.
 */
@Composable
fun MealPhotoScreen(
    state: MealsAppState,
    dateId: String,
    onClose: () -> Unit,
) {
    val mealsByDate by state.mealsByDate.collectAsState()
    val target = remember(mealsByDate, dateId) { mealsByDate.values.flatten().firstOrNull { it.id == dateId } }
    if (target == null) {
        LaunchedEffect(Unit) { onClose() }
        return
    }
    val locale = LocalAppLocale.current
    val title = target.meals?.titleFor(locale)?.takeIf { it.isNotBlank() }
        ?: MealEnrichment.enrich(target).cleanTitle.ifBlank { target.meals?.title.orEmpty() }
    PhotoUploadFlow(state = state, title = title, upload = { state.uploadPhoto(target, it) }, onClose = onClose)
}

/** The same for a side dish or dessert on that day's plan, by its [MenuStructure.sideKey]. */
@Composable
fun SidePhotoUploadScreen(
    state: MealsAppState,
    date: String,
    sideKey: String,
    onClose: () -> Unit,
) {
    val mealsByDate by state.mealsByDate.collectAsState()
    val name = remember(mealsByDate, date, sideKey) { sideNameOn(mealsByDate, date, sideKey) }
    if (name == null) {
        LaunchedEffect(Unit) { onClose() }
        return
    }
    PhotoUploadFlow(state = state, title = name, upload = { state.uploadSidePhoto(name, it) }, onClose = onClose)
}

@Composable
private fun PhotoUploadFlow(
    state: MealsAppState,
    title: String,
    upload: suspend (ByteArray) -> UploadResult,
    onClose: () -> Unit,
) {
    // The rules come first, once per install (Play's user-generated content policy).
    var step by remember { mutableStateOf(if (state.photoTermsAccepted.value) Step.Capture else Step.Terms) }
    var photo by remember { mutableStateOf<ByteArray?>(null) }
    val scope = rememberCoroutineScope()

    fun send() {
        val bytes = photo ?: return
        step = Step.Uploading
        scope.launch { step = Step.Finished(upload(bytes)) }
    }

    if (step == Step.Terms) {
        PhotoTerms(
            onAgree = {
                state.acceptPhotoTerms()
                step = Step.Capture
            },
            onCancel = onClose,
        )
        return
    }

    val shot = photo
    if (step == Step.Capture || shot == null) {
        PhotoCapture(
            onCaptured = {
                photo = it
                step = Step.Review
            },
            onCancel = onClose,
        )
        return
    }

    val palette = MensaTheme.palette
    val s = LocalStrings.current
    val bitmap = remember(shot) { runCatching { shot.decodeToImageBitmap() }.getOrNull() }
    val current = step

    Column(
        modifier = Modifier.fillMaxSize().background(palette.paper).navigationBarsPadding().padding(16.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                modifier = Modifier
                    .size(38.dp)
                    .clip(CircleShape)
                    .background(palette.surface)
                    .border(1.dp, palette.hair, CircleShape)
                    .clickable(enabled = current != Step.Uploading) { onClose() },
                contentAlignment = Alignment.Center,
            ) {
                Icon(Icons.Filled.Close, s.cancel, tint = palette.ink, modifier = Modifier.size(20.dp))
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Eyebrow(text = s.photoAdd)
                Text(
                    text = title,
                    color = palette.ink,
                    fontSize = 16.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        Spacer(Modifier.height(16.dp))
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(1f)
                .clip(RoundedCornerShape(16.dp))
                .background(palette.moss)
                .border(1.dp, palette.hair, RoundedCornerShape(16.dp)),
            contentAlignment = Alignment.Center,
        ) {
            if (bitmap != null) {
                val dimmed = current == Step.Uploading ||
                    (current is Step.Finished && current.result !is UploadResult.Approved)
                Image(
                    bitmap = bitmap,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize().alpha(if (dimmed) 0.45f else 1f),
                )
            }
            if (current == Step.Uploading) {
                CircularProgressIndicator(color = palette.forest, strokeWidth = 3.dp, modifier = Modifier.size(40.dp))
            }
        }
        Spacer(Modifier.height(16.dp))
        val photoInfo by state.photoInfo.collectAsState()
        val (message, emphasis) = when (current) {
            Step.Review -> s.photoReviewHint to false
            Step.Uploading -> s.photoChecking to false
            is Step.Finished -> when (val r = current.result) {
                is UploadResult.Approved -> {
                    val name = photoInfo[r.photoPath]?.photographer
                        ?.let { PhotographerNames.name(it, LocalAppLocale.current) }
                    (if (name != null) s.photoApproved + "\n\n" + s.community.photoApprovedAs(name) else s.photoApproved) to true
                }
                is UploadResult.Rejected -> s.photoRejected(r.reason) to true
                UploadResult.RateLimited -> s.photoRateLimited to true
                UploadResult.Failed -> s.photoFailed to true
            }
            Step.Terms, Step.Capture -> "" to false
        }
        Text(
            text = message,
            color = if (emphasis) palette.ink else palette.sub,
            fontSize = if (emphasis) 15.sp else 13.sp,
            fontWeight = if (emphasis) FontWeight.SemiBold else FontWeight.Normal,
            lineHeight = 20.sp,
        )
        Spacer(Modifier.weight(1f))
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
            val retake = { step = Step.Capture }
            when (current) {
                Step.Review, Step.Uploading -> {
                    SecondaryAction(s.photoRetake, enabled = current == Step.Review, onClick = retake, modifier = Modifier.weight(1f))
                    PrimaryAction(s.photoUpload, enabled = current == Step.Review, onClick = ::send, modifier = Modifier.weight(1f))
                }
                is Step.Finished -> when (current.result) {
                    is UploadResult.Approved, UploadResult.RateLimited ->
                        PrimaryAction(s.done, onClick = onClose, modifier = Modifier.weight(1f))
                    // A new photo won't change these.
                    is UploadResult.Rejected -> if (current.result.reason in finalRejections) {
                        PrimaryAction(s.done, onClick = onClose, modifier = Modifier.weight(1f))
                    } else {
                        SecondaryAction(s.cancel, onClick = onClose, modifier = Modifier.weight(1f))
                        PrimaryAction(s.photoTryAgain, onClick = retake, modifier = Modifier.weight(1f))
                    }
                    UploadResult.Failed -> {
                        SecondaryAction(s.cancel, onClick = onClose, modifier = Modifier.weight(1f))
                        PrimaryAction(s.retry, onClick = ::send, modifier = Modifier.weight(1f))
                    }
                }
                Step.Terms, Step.Capture -> Unit
            }
        }
    }
}

private val finalRejections = setOf("blocked", "not_served")

/** The photo rules, accepted once before the first upload. */
@Composable
private fun PhotoTerms(onAgree: () -> Unit, onCancel: () -> Unit) {
    val palette = MensaTheme.palette
    val s = LocalStrings.current
    Column(
        modifier = Modifier.fillMaxSize().background(palette.paper).navigationBarsPadding().padding(16.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                modifier = Modifier
                    .size(38.dp)
                    .clip(CircleShape)
                    .background(palette.surface)
                    .border(1.dp, palette.hair, CircleShape)
                    .clickable { onCancel() },
                contentAlignment = Alignment.Center,
            ) {
                Icon(Icons.Filled.Close, s.cancel, tint = palette.ink, modifier = Modifier.size(20.dp))
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Eyebrow(text = s.photoAdd)
                Text(text = s.photoTermsTitle, color = palette.ink, fontSize = 16.sp, fontWeight = FontWeight.Bold)
            }
        }
        Column(modifier = Modifier.weight(1f).verticalScroll(rememberScrollState())) {
            Spacer(Modifier.height(20.dp))
            Text(text = s.photoTermsIntro, color = palette.ink, fontSize = 14.sp, lineHeight = 20.sp)
            Spacer(Modifier.height(12.dp))
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(16.dp))
                    .background(palette.surface)
                    .border(1.dp, palette.hair, RoundedCornerShape(16.dp)),
            ) {
                s.photoTerms.forEachIndexed { i, (headline, text) ->
                    if (i > 0) Box(Modifier.fillMaxWidth().height(1.dp).background(palette.hair))
                    Column(Modifier.padding(horizontal = 14.dp, vertical = 12.dp)) {
                        Text(text = headline, color = palette.ink, fontSize = 14.sp, fontWeight = FontWeight.Bold)
                        Spacer(Modifier.height(3.dp))
                        Text(text = text, color = palette.sub, fontSize = 13.sp, lineHeight = 18.sp)
                    }
                }
            }
            Spacer(Modifier.height(8.dp))
            PrivacyPolicyLink(anchor = "photos-ratings")
            Spacer(Modifier.height(8.dp))
        }
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
            SecondaryAction(s.cancel, onClick = onCancel, modifier = Modifier.weight(1f))
            PrimaryAction(s.photoTermsAgree, onClick = onAgree, modifier = Modifier.weight(1f))
        }
    }
}

// Same pill as the feed's "Neu laden" button (EmptyState).
@Composable
internal fun PrimaryAction(
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    icon: ImageVector? = null,
) {
    val palette = MensaTheme.palette
    Button(
        onClick = onClick,
        enabled = enabled,
        shape = RoundedCornerShape(100.dp),
        colors = ButtonDefaults.buttonColors(containerColor = palette.forest, contentColor = palette.onAccent),
        contentPadding = PaddingValues(horizontal = 20.dp, vertical = 12.dp),
        modifier = modifier,
    ) {
        if (icon != null) {
            Icon(icon, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(8.dp))
        }
        Text(label, fontWeight = FontWeight.Bold, fontSize = 14.sp)
    }
}

@Composable
private fun SecondaryAction(label: String, onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true) {
    val palette = MensaTheme.palette
    OutlinedButton(
        onClick = onClick,
        enabled = enabled,
        shape = RoundedCornerShape(100.dp),
        border = androidx.compose.foundation.BorderStroke(1.dp, palette.hair),
        colors = ButtonDefaults.outlinedButtonColors(contentColor = palette.ink),
        contentPadding = PaddingValues(horizontal = 20.dp, vertical = 12.dp),
        modifier = modifier,
    ) {
        Text(label, fontWeight = FontWeight.Bold, fontSize = 14.sp)
    }
}
