package com.lkaesberg.mensaapp.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.DisableSelection
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.lkaesberg.mensaapp.i18n.LocalStrings
import com.lkaesberg.mensaapp.sync.LinkCode
import com.lkaesberg.mensaapp.sync.LinkResult
import com.lkaesberg.mensaapp.ui.MensaTheme
import com.lkaesberg.mensaapp.ui.MonoNumericStyle
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.time.Clock
import kotlin.time.Instant

private enum class LinkStep { Choose, Show, Enter, Done }

/**
 * Settings → "Geräte verbinden": show a code here, or enter the other
 * device's. [createCode] and [linkWithCode] are [com.lkaesberg.mensaapp.MealsAppState]'s.
 */
@Composable
fun LinkDevicesDialog(
    createCode: suspend () -> LinkCode?,
    linkWithCode: suspend (String) -> LinkResult,
    onDismiss: () -> Unit,
) {
    val palette = MensaTheme.palette
    val s = LocalStrings.current.sync
    val scope = rememberCoroutineScope()
    var step by remember { mutableStateOf(LinkStep.Choose) }
    var code by remember { mutableStateOf<LinkCode?>(null) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var typed by remember { mutableStateOf("") }
    var secondsLeft by remember { mutableStateOf(0L) }

    fun newCode() {
        busy = true
        error = null
        scope.launch {
            code = createCode()
            if (code == null) error = s.offline
            busy = false
        }
    }

    fun connect() {
        if (typed.length < CODE_LENGTH || busy) return
        busy = true
        error = null
        scope.launch {
            when (linkWithCode(typed)) {
                is LinkResult.Linked -> step = LinkStep.Done
                LinkResult.WrongCode -> error = s.wrongCode
                LinkResult.TooManyAttempts -> error = s.tooManyAttempts
                LinkResult.Offline -> error = s.offline
            }
            busy = false
        }
    }

    // The code's remaining time, for the countdown under it.
    LaunchedEffect(code) {
        val until = code?.expiresAt?.let { runCatching { Instant.parse(it) }.getOrNull() } ?: return@LaunchedEffect
        while (true) {
            secondsLeft = (until - Clock.System.now()).inWholeSeconds.coerceAtLeast(0)
            if (secondsLeft == 0L) break
            delay(1000)
        }
    }

    // A dialog is its own layer: the web app's page-wide SelectionContainer must not reach in.
    DisableSelection {
        AlertDialog(
            onDismissRequest = { if (!busy) onDismiss() },
            containerColor = palette.paper,
            shape = RoundedCornerShape(20.dp),
            title = { Text(s.row, color = palette.ink, fontSize = 18.sp, fontWeight = FontWeight.ExtraBold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    when (step) {
                        LinkStep.Choose -> {
                            Body(s.intro)
                            ChoiceButton(s.showCode, primary = true) {
                                step = LinkStep.Show
                                newCode()
                            }
                            ChoiceButton(s.enterCode, primary = false) { step = LinkStep.Enter }
                        }
                        LinkStep.Show -> {
                            val shown = code
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(14.dp))
                                    .background(palette.surface)
                                    .border(1.dp, palette.hair, RoundedCornerShape(14.dp))
                                    .padding(vertical = 18.dp),
                                contentAlignment = Alignment.Center,
                            ) {
                                when {
                                    busy -> CircularProgressIndicator(color = palette.forest, strokeWidth = 2.dp)
                                    shown != null && secondsLeft > 0 -> Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                        Text(
                                            shown.code,
                                            style = MonoNumericStyle,
                                            color = palette.ink,
                                            fontSize = 30.sp,
                                            fontWeight = FontWeight.Bold,
                                            letterSpacing = 2.sp,
                                            modifier = Modifier.semantics { contentDescription = shown.code.toList().joinToString(" ") },
                                        )
                                        Spacer(Modifier.height(4.dp))
                                        Text(
                                            "${secondsLeft / 60}:${(secondsLeft % 60).toString().padStart(2, '0')}",
                                            style = MonoNumericStyle,
                                            color = palette.sub,
                                            fontSize = 12.sp,
                                        )
                                    }
                                    shown != null -> Text(s.codeExpired, color = palette.sub, fontSize = 14.sp)
                                    else -> Text("–", color = palette.sub, fontSize = 14.sp)
                                }
                            }
                            Body(s.codeHint)
                        }
                        LinkStep.Enter -> {
                            Body(s.enterHint)
                            OutlinedTextField(
                                value = typed,
                                onValueChange = { value ->
                                    typed = value.uppercase().filter { it.isLetterOrDigit() }.take(CODE_LENGTH)
                                    error = null
                                },
                                label = { Text(s.codeField) },
                                placeholder = { Text("K7QMZ4P2X", style = MonoNumericStyle, color = palette.hair) },
                                singleLine = true,
                                enabled = !busy,
                                textStyle = MonoNumericStyle.copy(fontSize = 22.sp, letterSpacing = 2.sp, color = palette.ink),
                                keyboardOptions = KeyboardOptions(
                                    capitalization = KeyboardCapitalization.Characters,
                                    autoCorrectEnabled = false,
                                    imeAction = ImeAction.Done,
                                ),
                                keyboardActions = KeyboardActions(onDone = { connect() }),
                                colors = OutlinedTextFieldDefaults.colors(
                                    focusedBorderColor = palette.forest,
                                    focusedLabelColor = palette.forest,
                                    cursorColor = palette.forest,
                                    unfocusedBorderColor = palette.hair,
                                ),
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }
                        LinkStep.Done -> Body(s.linked)
                    }
                    error?.let { Text(it, color = palette.closed, fontSize = 13.sp, fontWeight = FontWeight.SemiBold) }
                }
            },
            confirmButton = {
                when (step) {
                    LinkStep.Enter -> TextButton(onClick = ::connect, enabled = typed.length == CODE_LENGTH && !busy) {
                        if (busy) CircularProgressIndicator(color = palette.forest, strokeWidth = 2.dp, modifier = Modifier.height(18.dp))
                        else Text(s.connect, color = if (typed.length == CODE_LENGTH) palette.forest else palette.sub, fontWeight = FontWeight.Bold)
                    }
                    LinkStep.Show -> if (!busy && (code == null || secondsLeft == 0L)) {
                        TextButton(onClick = ::newCode) { Text(s.newCode, color = palette.forest, fontWeight = FontWeight.Bold) }
                    } else {
                        TextButton(onClick = onDismiss) { Text(s.close, color = palette.forest, fontWeight = FontWeight.Bold) }
                    }
                    else -> TextButton(onClick = onDismiss) { Text(s.close, color = palette.forest, fontWeight = FontWeight.Bold) }
                }
            },
            dismissButton = {
                if (step == LinkStep.Show || step == LinkStep.Enter) {
                    TextButton(onClick = { step = LinkStep.Choose; error = null }, enabled = !busy) {
                        Text(s.back, color = palette.sub, fontWeight = FontWeight.SemiBold)
                    }
                }
            },
        )
    }
}

@Composable
private fun Body(text: String) {
    Text(text, color = MensaTheme.palette.ink, fontSize = 14.sp, lineHeight = 20.sp)
}

@Composable
private fun ChoiceButton(label: String, primary: Boolean, onClick: () -> Unit) {
    val palette = MensaTheme.palette
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(100.dp))
            .background(if (primary) palette.forest else palette.paper)
            .border(1.dp, if (primary) Color.Transparent else palette.hair, RoundedCornerShape(100.dp))
            .clickable(onClick = onClick)
            .padding(vertical = 12.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            label,
            color = if (primary) palette.onAccent else palette.ink,
            fontSize = 14.sp,
            fontWeight = FontWeight.Bold,
            textAlign = TextAlign.Center,
        )
    }
}

private const val CODE_LENGTH = 9
