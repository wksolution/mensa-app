package com.lkaesberg.mensaapp.ui.components

import androidx.compose.foundation.text.selection.DisableSelection
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Flag
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.RadioButton
import androidx.compose.material3.RadioButtonDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.lkaesberg.mensaapp.i18n.LocalStrings
import com.lkaesberg.mensaapp.ui.MensaTheme
import kotlinx.coroutines.launch

/** "Melden" next to a guest photo's label; opens [ReportPhotoDialog]. */
@Composable
fun ReportPhotoLink(onClick: () -> Unit, modifier: Modifier = Modifier) =
    PhotoActionLink(Icons.Outlined.Flag, LocalStrings.current.photoReport, onClick, modifier)

/** "Löschen" next to the label of a photo this install uploaded; opens [DeletePhotoDialog]. */
@Composable
fun DeletePhotoLink(onClick: () -> Unit, modifier: Modifier = Modifier) =
    PhotoActionLink(Icons.Outlined.Delete, LocalStrings.current.photoDelete, onClick, modifier)

@Composable
private fun PhotoActionLink(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    onClick: () -> Unit,
    modifier: Modifier,
) {
    val palette = MensaTheme.palette
    Row(
        modifier = modifier
            .clip(RoundedCornerShape(8.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 6.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Icon(icon, contentDescription = null, tint = palette.sub, modifier = Modifier.size(13.dp))
        Text(text = label, color = palette.sub, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
    }
}

/**
 * Asks why a guest photo should go, then reports it. [onReport] gets the
 * reason code and says whether the report went through; on success the
 * dialog thanks the guest (the photo is already gone from their screen).
 */
@Composable
fun ReportPhotoDialog(onReport: suspend (reason: String) -> Boolean, onDismiss: () -> Unit) {
    val palette = MensaTheme.palette
    val s = LocalStrings.current
    var reason by remember { mutableStateOf<String?>(null) }
    var sending by remember { mutableStateOf(false) }
    var failed by remember { mutableStateOf(false) }
    var done by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()

    // Dialogs and sheets are their own layer: the web app's page-wide SelectionContainer
    // (wasmJsMain/main.kt) must not reach in, a press on their text crashes it there.
    DisableSelection {
        AlertDialog(
            onDismissRequest = { if (!sending) onDismiss() },
            containerColor = palette.paper,
            shape = RoundedCornerShape(20.dp),
            title = {
                Text(s.photoReportTitle, color = palette.ink, fontSize = 18.sp, fontWeight = FontWeight.ExtraBold)
            },
            text = {
                if (done) {
                    Text(s.photoReportThanks, color = palette.ink, fontSize = 14.sp, lineHeight = 20.sp)
                } else {
                    Column {
                        s.photoReportReasons.forEach { (code, label) ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(10.dp))
                                    .selectable(
                                        selected = reason == code,
                                        enabled = !sending,
                                        role = Role.RadioButton,
                                        onClick = { reason = code },
                                    )
                                    .padding(vertical = 2.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                RadioButton(
                                    selected = reason == code,
                                    onClick = null,
                                    colors = RadioButtonDefaults.colors(selectedColor = palette.forest, unselectedColor = palette.sub),
                                    modifier = Modifier.padding(10.dp),
                                )
                                Text(label, color = palette.ink, fontSize = 14.sp, lineHeight = 18.sp)
                            }
                        }
                        if (failed) {
                            Spacer(Modifier.height(8.dp))
                            Text(s.photoReportFailed, color = palette.ink, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                        }
                    }
                }
            },
            confirmButton = {
                if (done) {
                    TextButton(onClick = onDismiss) {
                        Text(s.done, color = palette.forest, fontWeight = FontWeight.Bold)
                    }
                } else {
                    val picked = reason
                    TextButton(
                        enabled = picked != null && !sending,
                        onClick = {
                            if (picked == null) return@TextButton
                            sending = true
                            failed = false
                            scope.launch {
                                val ok = onReport(picked)
                                sending = false
                                if (ok) done = true else failed = true
                            }
                        },
                    ) {
                        Text(
                            s.photoReport,
                            color = if (picked != null && !sending) palette.forest else palette.sub,
                            fontWeight = FontWeight.Bold,
                        )
                    }
                }
            },
            dismissButton = {
                if (!done) {
                    TextButton(enabled = !sending, onClick = onDismiss) {
                        Text(s.cancel, color = palette.sub, fontWeight = FontWeight.SemiBold)
                    }
                }
            },
        )
    }
}

/**
 * Asks before deleting a photo this install uploaded. [onDelete] says whether
 * the server confirmed it; on success the dialog closes (the photo is already
 * gone from the gallery).
 */
@Composable
fun DeletePhotoDialog(onDelete: suspend () -> Boolean, onDismiss: () -> Unit) {
    val palette = MensaTheme.palette
    val s = LocalStrings.current
    var sending by remember { mutableStateOf(false) }
    var failed by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()

    // Dialogs and sheets are their own layer: the web app's page-wide SelectionContainer
    // (wasmJsMain/main.kt) must not reach in, a press on their text crashes it there.
    DisableSelection {
        AlertDialog(
            onDismissRequest = { if (!sending) onDismiss() },
            containerColor = palette.paper,
            shape = RoundedCornerShape(20.dp),
            title = {
                Text(s.photoDeleteTitle, color = palette.ink, fontSize = 18.sp, fontWeight = FontWeight.ExtraBold)
            },
            text = {
                Column {
                    Text(s.photoDeleteText, color = palette.ink, fontSize = 14.sp, lineHeight = 20.sp)
                    if (failed) {
                        Spacer(Modifier.height(8.dp))
                        Text(s.photoDeleteFailed, color = palette.ink, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                    }
                }
            },
            confirmButton = {
                TextButton(
                    enabled = !sending,
                    onClick = {
                        sending = true
                        failed = false
                        scope.launch {
                            val ok = onDelete()
                            sending = false
                            if (ok) onDismiss() else failed = true
                        }
                    },
                ) {
                    Text(s.photoDelete, color = if (sending) palette.sub else palette.closed, fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(enabled = !sending, onClick = onDismiss) {
                    Text(s.cancel, color = palette.sub, fontWeight = FontWeight.SemiBold)
                }
            },
        )
    }
}
