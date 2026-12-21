package com.lkaesberg.mensaapp.ui.components

import androidx.compose.foundation.text.selection.DisableSelection
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.lkaesberg.mensaapp.Highlight
import com.lkaesberg.mensaapp.i18n.LocalAppLocale
import com.lkaesberg.mensaapp.i18n.LocalStrings
import com.lkaesberg.mensaapp.ui.MensaTheme
import kotlinx.coroutines.launch

/** The once-per-update overview of [com.lkaesberg.mensaapp.WhatsNew]. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun WhatsNewSheet(highlights: List<Highlight>, onDismiss: () -> Unit) {
    val palette = MensaTheme.palette
    val s = LocalStrings.current
    val locale = LocalAppLocale.current
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val scope = rememberCoroutineScope()

    // Dialogs and sheets are their own layer: the web app's page-wide SelectionContainer
    // (wasmJsMain/main.kt) must not reach in, a press on their text crashes it there.
    DisableSelection {
        ModalBottomSheet(
            onDismissRequest = onDismiss,
            sheetState = sheetState,
            containerColor = palette.paper,
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(start = 22.dp, end = 22.dp, bottom = 20.dp),
            ) {
                Text(
                    text = s.whatsNewTitle,
                    color = palette.ink,
                    fontSize = 22.sp,
                    fontWeight = FontWeight.ExtraBold,
                    letterSpacing = (-0.4).sp,
                )
                Spacer(Modifier.height(18.dp))
                Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
                    highlights.forEach { h ->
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
                                Icon(h.icon, null, tint = palette.forestDark, modifier = Modifier.size(19.dp))
                            }
                            Column(modifier = Modifier.weight(1f)) {
                                Text(h.title(locale), color = palette.ink, fontSize = 14.sp, fontWeight = FontWeight.Bold)
                                Spacer(Modifier.height(2.dp))
                                Text(h.text(locale), color = palette.sub, fontSize = 13.sp, lineHeight = 18.sp)
                            }
                        }
                    }
                }
                Spacer(Modifier.height(24.dp))
                Button(
                    onClick = {
                        scope.launch {
                            runCatching { sheetState.hide() }
                            onDismiss()
                        }
                    },
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(100.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = palette.forest, contentColor = palette.onAccent),
                    contentPadding = PaddingValues(vertical = 14.dp),
                ) {
                    Text(s.whatsNewGotIt, fontWeight = FontWeight.Bold, fontSize = 14.sp)
                }
            }
        }
    }
}
