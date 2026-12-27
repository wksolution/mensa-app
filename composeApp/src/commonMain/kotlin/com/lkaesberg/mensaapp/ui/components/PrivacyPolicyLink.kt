package com.lkaesberg.mensaapp.ui.components

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.lkaesberg.mensaapp.IMPRINT_URL
import com.lkaesberg.mensaapp.i18n.LocalAppLocale
import com.lkaesberg.mensaapp.i18n.LocalStrings
import com.lkaesberg.mensaapp.privacyPolicyUrl
import com.lkaesberg.mensaapp.ui.MensaTheme

/** "Datenschutzerklärung ↗": opens the privacy policy in the browser, at [anchor] if given. Play wants it linked in the app. */
@Composable
fun PrivacyPolicyLink(modifier: Modifier = Modifier, anchor: String? = null) {
    LegalLink(LocalStrings.current.privacyPolicy, privacyPolicyUrl(LocalAppLocale.current, anchor), modifier)
}

/** "Impressum ↗": who runs the app and how to reach them. */
@Composable
fun ImprintLink(modifier: Modifier = Modifier) {
    LegalLink(LocalStrings.current.legal.imprint, IMPRINT_URL, modifier)
}

@Composable
private fun LegalLink(label: String, url: String, modifier: Modifier = Modifier) {
    val palette = MensaTheme.palette
    val uriHandler = LocalUriHandler.current
    Row(
        modifier = modifier
            .clip(RoundedCornerShape(8.dp))
            .clickable { runCatching { uriHandler.openUri(url) } }
            .padding(vertical = 6.dp, horizontal = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        Text(label, color = palette.forest, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
        Icon(Icons.AutoMirrored.Filled.OpenInNew, contentDescription = null, tint = palette.forest, modifier = Modifier.size(14.dp))
    }
}
