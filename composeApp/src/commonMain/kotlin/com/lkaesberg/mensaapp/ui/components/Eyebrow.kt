package com.lkaesberg.mensaapp.ui.components

import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.sp
import com.lkaesberg.mensaapp.ui.MensaTheme

/** Small-caps eyebrow label, e.g. "MENÜ 1" or "STATUS". */
@Composable
fun Eyebrow(
    text: String,
    modifier: Modifier = Modifier,
    color: Color? = null,
    /** One line with "…" where the label must not push its row taller. */
    maxLines: Int = Int.MAX_VALUE,
    /** The line's height where a row is counted out; unset, it is the theme's body line (24sp). */
    lineHeight: TextUnit = TextUnit.Unspecified,
) {
    val palette = MensaTheme.palette
    Text(
        text = text.uppercase(),
        color = color ?: palette.forest,
        fontSize = 10.sp,
        fontWeight = FontWeight.Bold,
        letterSpacing = 0.6.sp,
        maxLines = maxLines,
        lineHeight = lineHeight,
        overflow = TextOverflow.Ellipsis,
        modifier = modifier,
    )
}
