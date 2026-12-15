package com.github.jvsena42.loopky.ui.importflow

import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.github.jvsena42.loopky.R
import com.github.jvsena42.loopky.presentation.importflow.MaterialImportError
import com.github.jvsena42.loopky.presentation.importflow.MaterialImportUiState
import com.github.jvsena42.loopky.ui.components.LoopkyOutlinedButton
import com.github.jvsena42.loopky.ui.theme.LoopkyTheme
import java.text.NumberFormat

@Composable
internal fun MaterialNotices(state: MaterialImportUiState, onDownloadModel: () -> Unit) {
    val colors = LoopkyTheme.colors
    when {
        state.needsDownload -> NoticeCard(stringResource(R.string.material_download_body)) {
            LoopkyOutlinedButton(
                label = stringResource(R.string.material_download),
                onClick = onDownloadModel,
                enabled = !state.isBusy,
                modifier = Modifier.fillMaxWidth().testTag("material_download"),
            )
        }
        state.isSystemDownloading -> NoticeCard(stringResource(R.string.material_system_downloading))
        state.isModelUnavailable -> NoticeCard(stringResource(R.string.material_error_unavailable))
    }
    if (state.isOverLimit) {
        val limit = NumberFormat.getIntegerInstance().format(state.maxChars)
        MaterialCaption(stringResource(R.string.material_over_limit, limit))
    }
    if (state.isAgentPrompt) {
        val message = if (state.agentRequest != null) R.string.material_agent_prompt else R.string.material_agent_prompt_empty
        NoticeCard(stringResource(message))
    }
    state.skipped?.let {
        NoticeCard(stringResource(R.string.material_skipped, it.skippedSections, it.sections))
    }
    state.error?.let {
        Text(
            text = stringResource(it.message()),
            fontSize = 14.sp,
            color = colors.danger,
            modifier = Modifier.fillMaxWidth().testTag("material_error"),
        )
    }
}

@Composable
internal fun MaterialProgress(state: MaterialImportUiState) {
    val colors = LoopkyTheme.colors
    val percent = state.downloadPercent
    val drafting = state.progress
    val label = when {
        percent != null -> stringResource(R.string.material_downloading, percent)
        drafting == null -> stringResource(R.string.material_reading)
        drafting.sections == 0 -> stringResource(R.string.material_starting)
        else -> stringResource(R.string.material_progress, drafting.section, drafting.sections)
    }
    Column(
        modifier = Modifier.fillMaxWidth().testTag("material_progress"),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(label, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = colors.foregroundPrimary)
            if (drafting != null && drafting.cards > 0) {
                Text(
                    pluralStringResource(R.plurals.card_count, drafting.cards, drafting.cards),
                    fontSize = 14.sp,
                    color = colors.foregroundMuted,
                )
            }
        }
        val fraction = when {
            percent != null -> percent / PERCENT
            drafting != null && drafting.sections > 0 -> (drafting.section - 1f) / drafting.sections
            else -> null
        }
        if (fraction == null || fraction == 0f) {
            LinearProgressIndicator(
                modifier = Modifier.fillMaxWidth(),
                color = colors.accentPrimary,
                trackColor = colors.accentPrimarySoft,
            )
        } else {
            LinearProgressIndicator(
                progress = { fraction },
                modifier = Modifier.fillMaxWidth(),
                color = colors.accentPrimary,
                trackColor = colors.accentPrimarySoft,
            )
        }
        if (drafting != null) MaterialCaption(stringResource(R.string.material_keep_open))
    }
}

@Composable
private fun NoticeCard(text: String, action: @Composable () -> Unit = {}) {
    val colors = LoopkyTheme.colors
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(colors.surfaceCard)
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text(text, fontSize = 14.sp, color = colors.foregroundSecondary)
        action()
    }
}

@Composable
internal fun MaterialCaption(text: String) {
    Text(
        text = text,
        fontSize = 12.sp,
        color = LoopkyTheme.colors.foregroundMuted,
        textAlign = TextAlign.Center,
        modifier = Modifier.fillMaxWidth(),
    )
}

@StringRes
private fun MaterialImportError.message(): Int = when (this) {
    MaterialImportError.Unreadable -> R.string.material_error_unreadable
    MaterialImportError.TooLarge -> R.string.material_error_too_large
    MaterialImportError.NoText -> R.string.material_error_no_text
    MaterialImportError.ModelUnavailable -> R.string.material_error_unavailable
    MaterialImportError.DownloadFailed -> R.string.material_error_download
    MaterialImportError.LanguageUnsupported -> R.string.material_error_language
    MaterialImportError.Refused -> R.string.material_error_refused
    MaterialImportError.Busy -> R.string.material_error_busy
    MaterialImportError.QuotaReached -> R.string.material_error_quota
    MaterialImportError.NoCards -> R.string.material_error_no_cards
    MaterialImportError.Failed -> R.string.material_error_failed
}

private const val PERCENT = 100f
