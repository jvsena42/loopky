package com.github.jvsena42.loopky.ui.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTagsAsResourceId
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.github.jvsena42.loopky.R
import com.github.jvsena42.loopky.presentation.settings.KidsPinEntry
import com.github.jvsena42.loopky.presentation.settings.KidsPinError
import com.github.jvsena42.loopky.presentation.settings.KidsPinStep
import com.github.jvsena42.loopky.ui.theme.LoopkyTheme

/** The PIN pad for turning Kids mode on (choose, then confirm) or off (enter). */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalComposeUiApi::class)
@Composable
fun KidsPinSheet(
    entry: KidsPinEntry,
    onPinEntered: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = LoopkyTheme.colors.surfaceCard,
        shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp),
        // A sheet is its own window, so the activity's `testTagsAsResourceId` does not reach it.
        modifier = Modifier.semantics { testTagsAsResourceId = true },
    ) {
        KidsPinSheetContent(entry = entry, onPinEntered = onPinEntered, onDismiss = onDismiss)
    }
}

@Composable
private fun KidsPinSheetContent(
    entry: KidsPinEntry,
    onPinEntered: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    val colors = LoopkyTheme.colors
    // Keyed on the whole entry: every step change, verdict or submission starts an empty field.
    var pin by remember(entry) { mutableStateOf("") }
    val focus = remember { FocusRequester() }
    val focusManager = LocalFocusManager.current
    val keyboard = LocalSoftwareKeyboardController.current
    // Again after every verdict, so a wrong PIN brings the keyboard back for the next try.
    LaunchedEffect(entry) { if (!entry.isWorking) runCatching { focus.requestFocus() } }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("kids_pin_sheet")
            .padding(start = 24.dp, end = 24.dp, bottom = 32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Text(
            text = stringResource(entry.step.titleRes()),
            fontSize = 20.sp,
            fontWeight = FontWeight.ExtraBold,
            color = colors.foregroundPrimary,
            textAlign = TextAlign.Center,
        )
        Text(
            text = stringResource(entry.step.bodyRes()),
            fontSize = 14.sp,
            lineHeight = 20.sp,
            color = colors.foregroundMuted,
            textAlign = TextAlign.Center,
        )
        OutlinedTextField(
            value = pin,
            onValueChange = { typed ->
                val digits = typed.filter { it in '0'..'9' }.take(entry.pinLength)
                pin = digits
                if (digits.length == entry.pinLength) {
                    // Let go of the keyboard first: a sheet that closes with it still attached
                    // hands focus to the first text field on the screen underneath.
                    keyboard?.hide()
                    focusManager.clearFocus()
                    onPinEntered(digits)
                }
            },
            // Read-only rather than disabled while checking: a disabled field gives up its focus.
            readOnly = entry.isWorking,
            singleLine = true,
            label = { Text(stringResource(R.string.kids_pin_field_label)) },
            visualTransformation = PasswordVisualTransformation(),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
            shape = RoundedCornerShape(14.dp),
            textStyle = TextStyle(fontSize = 24.sp, letterSpacing = 8.sp, textAlign = TextAlign.Center),
            colors = OutlinedTextFieldDefaults.colors(
                focusedBorderColor = colors.accentPrimary,
                unfocusedBorderColor = colors.borderSubtle,
                cursorColor = colors.accentPrimary,
                focusedTextColor = colors.foregroundPrimary,
                unfocusedTextColor = colors.foregroundPrimary,
                focusedLabelColor = colors.accentPrimary,
                unfocusedLabelColor = colors.foregroundMuted,
            ),
            modifier = Modifier
                .fillMaxWidth()
                .focusRequester(focus)
                .testTag("kids_pin_field"),
        )
        entry.error?.let { error ->
            Text(
                text = error.message(),
                fontSize = 13.sp,
                lineHeight = 18.sp,
                color = colors.danger,
                textAlign = TextAlign.Center,
                modifier = Modifier.testTag("kids_pin_error"),
            )
        }
        TextButton(onClick = onDismiss, modifier = Modifier.testTag("kids_pin_cancel")) {
            Text(
                text = stringResource(R.string.kids_pin_cancel),
                color = colors.accentPrimary,
                fontWeight = FontWeight.SemiBold,
            )
        }
    }
}

private fun KidsPinStep.titleRes(): Int = when (this) {
    KidsPinStep.Choose -> R.string.kids_pin_choose_title
    KidsPinStep.Confirm -> R.string.kids_pin_confirm_title
    KidsPinStep.Unlock -> R.string.kids_pin_unlock_title
}

private fun KidsPinStep.bodyRes(): Int = when (this) {
    KidsPinStep.Choose, KidsPinStep.Confirm -> R.string.kids_pin_choose_body
    KidsPinStep.Unlock -> R.string.kids_pin_unlock_body
}

@Composable
private fun KidsPinError.message(): String = when (this) {
    KidsPinError.Mismatch -> stringResource(R.string.kids_pin_error_mismatch)
    KidsPinError.Failed -> stringResource(R.string.kids_pin_error_failed)
    is KidsPinError.Wrong -> if (attemptsLeft > 0) {
        pluralStringResource(R.plurals.kids_pin_error_wrong, attemptsLeft, attemptsLeft)
    } else {
        stringResource(R.string.kids_pin_error_wrong_paused)
    }
    is KidsPinError.Locked -> {
        val minutes = ((retryInSeconds + SECONDS_PER_MINUTE - 1) / SECONDS_PER_MINUTE).toInt()
        pluralStringResource(R.plurals.kids_pin_error_locked, minutes, minutes)
    }
}

private const val SECONDS_PER_MINUTE = 60L

@Preview
@Composable
private fun KidsPinSheetPreview() {
    LoopkyTheme {
        Box(Modifier.background(LoopkyTheme.colors.surfaceCard).size(width = 380.dp, height = 420.dp)) {
            KidsPinSheetContent(
                entry = KidsPinEntry(KidsPinStep.Unlock, KidsPinError.Wrong(attemptsLeft = 3)),
                onPinEntered = {},
                onDismiss = {},
            )
        }
    }
}
