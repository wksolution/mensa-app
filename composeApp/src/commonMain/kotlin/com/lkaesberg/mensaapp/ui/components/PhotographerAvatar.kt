package com.lkaesberg.mensaapp.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.lkaesberg.mensaapp.data.PhotoLevel
import com.lkaesberg.mensaapp.data.PhotographerNames

/** Soft backgrounds, light enough for the emoji to read on, in light and dark mode. */
private val AvatarColors = listOf(
    Color(0xFFE2ECDD), // sage
    Color(0xFFF6E6C4), // butter
    Color(0xFFF4D9CC), // peach
    Color(0xFFDCE6F1), // sky
    Color(0xFFE8DFF1), // lilac
    Color(0xFFF2DDE2), // rose
    Color(0xFFD9ECE7), // mint
    Color(0xFFECE5D8), // oat
)

/** The ring colours: warm bronze, cool silver, deep gold. */
private fun levelColor(level: PhotoLevel): Color? = when (level) {
    PhotoLevel.None -> null
    PhotoLevel.Bronze -> Color(0xFFB87A4B)
    PhotoLevel.Silver -> Color(0xFF9AA3AD)
    PhotoLevel.Gold -> Color(0xFFD4A017)
}

/**
 * The photographer's picture: the emoji of their name's noun ("Kecker Uhu"
 * → 🦉) on a colour from their number. Nothing to choose or upload, so
 * nothing gives anyone away. [level] draws a ring around it (see
 * [PhotoLevel]); [crown] puts a small crown on its top right, for the
 * week's most-seen photographer.
 */
@Composable
fun PhotographerAvatar(
    seed: Int,
    size: Dp,
    modifier: Modifier = Modifier,
    level: PhotoLevel = PhotoLevel.None,
    crown: Boolean = false,
) {
    val density = LocalDensity.current
    val ring = levelColor(level)
    // A thin ring on small avatars stays visible: never under 1.5 dp.
    val ringWidth = maxOf(size * 0.08f, 1.5.dp)
    val face = if (ring != null) size - ringWidth * 2 - 1.dp * 2 else size
    val fontSize = with(density) { (face * 0.58f).toSp() }
    Box(modifier = modifier.size(size), contentAlignment = Alignment.Center) {
        if (ring != null) {
            Box(Modifier.size(size).border(ringWidth, ring, CircleShape))
        }
        Box(
            modifier = Modifier
                .size(face)
                .clip(CircleShape)
                .background(AvatarColors[PhotographerNames.avatarColor(seed) % AvatarColors.size]),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = PhotographerNames.emoji(seed),
                style = TextStyle(
                    fontSize = fontSize,
                    lineHeight = fontSize,
                    lineHeightStyle = LineHeightStyle(LineHeightStyle.Alignment.Center, LineHeightStyle.Trim.Both),
                ),
            )
        }
        if (crown) {
            val crownSize = with(density) { (size * 0.46f).toSp() }
            Text(
                text = "👑",
                style = TextStyle(
                    fontSize = crownSize,
                    lineHeight = crownSize,
                    lineHeightStyle = LineHeightStyle(LineHeightStyle.Alignment.Center, LineHeightStyle.Trim.Both),
                ),
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .offset(x = size * 0.16f, y = -size * 0.2f)
                    .rotate(18f),
            )
        }
    }
}
