package com.lkaesberg.mensaapp.ui.components

import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.sp
import com.lkaesberg.mensaapp.ui.MensaTheme

/**
 * The standing note under allergens and diet labels: whose data it is and what
 * it doesn't promise. Never collapsed and never hidden with the data it
 * belongs to, see [com.lkaesberg.mensaapp.i18n.LegalStrings].
 */
@Composable
fun FoodInfoNotice(text: String, modifier: Modifier = Modifier) {
    Text(
        text = text,
        color = MensaTheme.palette.sub,
        fontSize = 12.sp,
        lineHeight = 17.sp,
        modifier = modifier,
    )
}
