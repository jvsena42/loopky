package com.github.jvsena42.loopky.ui.community

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTagsAsResourceId
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.github.jvsena42.loopky.R
import com.github.jvsena42.loopky.presentation.importflow.RequestReplyPrompt
import com.github.jvsena42.loopky.ui.theme.LoopkyTheme

/**
 * Asks before answering a Community request with [prompt]'s deck, showing the exact reply. The
 * lead is localized here and handed to [onConfirm], so the preview and the post are one string.
 */
@Composable
fun RequestReplyDialog(prompt: RequestReplyPrompt, onConfirm: (lead: String) -> Unit, onDismiss: () -> Unit) {
    val colors = LoopkyTheme.colors
    val lead = stringResource(R.string.community_reply_lead)
    AlertDialog(
        onDismissRequest = { if (!prompt.isPosting) onDismiss() },
        containerColor = colors.surfaceCard,
        modifier = Modifier.semantics { testTagsAsResourceId = true },
        title = {
            Text(
                text = stringResource(R.string.community_reply_prompt_title),
                color = colors.foregroundPrimary,
                fontSize = 18.sp,
                fontWeight = FontWeight.ExtraBold,
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(
                    text = stringResource(R.string.community_reply_prompt_body, prompt.deckTitle),
                    color = colors.foregroundSecondary,
                )
                Text(
                    text = RequestReplyPrompt.compose(lead, prompt.deckUrl),
                    color = colors.foregroundPrimary,
                    fontSize = 14.sp,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(colors.surfacePrimary)
                        .padding(12.dp)
                        .testTag("request_reply_preview"),
                )
            }
        },
        confirmButton = {
            TextButton(
                onClick = { onConfirm(lead) },
                enabled = !prompt.isPosting,
                modifier = Modifier.testTag("request_reply_confirm"),
            ) {
                Text(
                    text = stringResource(R.string.community_reply_prompt_confirm),
                    color = colors.accentPrimary,
                    fontWeight = FontWeight.Bold,
                )
            }
        },
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                enabled = !prompt.isPosting,
                modifier = Modifier.testTag("request_reply_dismiss"),
            ) {
                Text(stringResource(R.string.community_reply_prompt_dismiss), color = colors.foregroundMuted)
            }
        },
    )
}
