package com.github.jvsena42.loopky.ui.community

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextFieldColors
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTagsAsResourceId
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.github.jvsena42.loopky.R
import com.github.jvsena42.loopky.domain.model.CommunityLimits
import com.github.jvsena42.loopky.domain.model.Tag
import com.github.jvsena42.loopky.presentation.community.CommunityComposerUiState
import com.github.jvsena42.loopky.presentation.community.CommunityComposerViewModel
import com.github.jvsena42.loopky.presentation.community.ComposerMode
import com.github.jvsena42.loopky.presentation.community.TopicInputError
import com.github.jvsena42.loopky.ui.components.CharacterCounter
import com.github.jvsena42.loopky.ui.components.LoopkyPrimaryButton
import com.github.jvsena42.loopky.ui.components.TagChip
import com.github.jvsena42.loopky.ui.components.TagFilterChip
import com.github.jvsena42.loopky.ui.components.errorMessage
import com.github.jvsena42.loopky.ui.theme.LoopkyTheme
import org.koin.compose.viewmodel.koinViewModel

/**
 * Writes a new post, a reply or an edit. [topic] preselects the feed's topic on a new post, so a
 * post written while browsing a topic lands in it.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ComposerSheet(mode: ComposerMode, topic: Tag?, onDismiss: () -> Unit) {
    val viewModel = koinViewModel<CommunityComposerViewModel>()
    // Saveable, so a rotation does not start the sheet over the draft the ViewModel still holds.
    rememberSaveable(mode) {
        viewModel.start(mode, topic)
        true
    }
    val state by viewModel.state.collectAsStateWithLifecycle()
    var text by rememberSaveable(mode) { mutableStateOf(viewModel.state.value.text) }
    val colors = LoopkyTheme.colors

    val dismiss by rememberUpdatedState(onDismiss)
    LaunchedEffect(state.isSent) { if (state.isSent) dismiss() }

    // A post still sending keeps its sheet: its error, or the next sheet's state, has nowhere else to go.
    val posting by rememberUpdatedState(state.isPosting)
    ModalBottomSheet(
        onDismissRequest = { if (!posting) onDismiss() },
        sheetState = rememberModalBottomSheetState(
            skipPartiallyExpanded = true,
            confirmValueChange = { it != SheetValue.Hidden || !posting },
        ),
        containerColor = colors.surfaceCard,
        shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp),
        modifier = Modifier.semantics { testTagsAsResourceId = true },
    ) {
        ComposerContent(
            state = state,
            text = text,
            onTextChange = {
                text = it
                viewModel.onTextChange(it)
            },
            onToggleTopic = viewModel::onToggleTopic,
            onTopicInputChange = viewModel::onTopicInputChange,
            onAddTopic = viewModel::onAddTopicInput,
            onSubmit = viewModel::onSubmit,
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ComposerContent(
    state: CommunityComposerUiState,
    text: String,
    onTextChange: (String) -> Unit,
    onToggleTopic: (Tag) -> Unit,
    onTopicInputChange: (String) -> Unit,
    onAddTopic: () -> Unit,
    onSubmit: () -> Unit,
) {
    val colors = LoopkyTheme.colors
    val fieldColors = OutlinedTextFieldDefaults.colors(
        focusedBorderColor = colors.accentPrimary,
        unfocusedBorderColor = colors.borderSubtle,
        cursorColor = colors.accentPrimary,
        focusedTextColor = colors.foregroundPrimary,
        unfocusedTextColor = colors.foregroundPrimary,
        focusedPlaceholderColor = colors.foregroundMuted,
        unfocusedPlaceholderColor = colors.foregroundMuted,
    )
    val (title, placeholder, submit) = when (state.mode) {
        ComposerMode.NewPost -> Triple(
            R.string.community_composer_new_title,
            R.string.community_composer_placeholder,
            R.string.community_composer_post,
        )
        is ComposerMode.Reply -> Triple(
            R.string.community_composer_reply_title,
            R.string.community_composer_reply_placeholder,
            R.string.community_composer_reply_submit,
        )
        is ComposerMode.Edit -> Triple(
            R.string.community_composer_edit_title,
            R.string.community_composer_placeholder,
            R.string.community_composer_save,
        )
    }
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("community_composer")
            .imePadding(),
    ) {
        // Post sits beside the title, pinned above the scrolling form: inside this sheet the keyboard
        // covers the bottom of the scroll range, so a button under the form could not be reached
        // while typing.
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(start = 20.dp, end = 20.dp, bottom = 16.dp),
        ) {
            Text(
                text = stringResource(title),
                fontSize = 20.sp,
                fontWeight = FontWeight.ExtraBold,
                color = colors.foregroundPrimary,
                modifier = Modifier.weight(1f),
            )
            LoopkyPrimaryButton(
                label = stringResource(submit),
                onClick = onSubmit,
                enabled = state.canSubmit,
                loading = state.isPosting,
                modifier = Modifier.width(IntrinsicSize.Max).testTag("community_composer_submit"),
            )
        }
        Column(
            modifier = Modifier
                .verticalScroll(rememberScrollState())
                .padding(start = 20.dp, end = 20.dp, bottom = 32.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Column(horizontalAlignment = Alignment.End) {
                OutlinedTextField(
                    value = text,
                    onValueChange = onTextChange,
                    enabled = !state.isPosting,
                    placeholder = { Text(stringResource(placeholder)) },
                    minLines = 4,
                    maxLines = 10,
                    shape = RoundedCornerShape(14.dp),
                    colors = fieldColors,
                    modifier = Modifier.fillMaxWidth().testTag("community_composer_input"),
                )
                CharacterCounter(
                    current = text.trim().length,
                    max = CommunityLimits.MAX_POST_LENGTH,
                    modifier = Modifier.padding(top = 4.dp, end = 4.dp),
                )
            }
            if (state.hasSignInLink) {
                Text(
                    text = stringResource(R.string.community_composer_sign_in_link),
                    color = colors.danger,
                    fontSize = 13.sp,
                )
            }
            if (state.showsTopics) {
                TopicPicker(state, fieldColors, onToggleTopic, onTopicInputChange, onAddTopic)
            }
            state.error?.let { reason ->
                Text(
                    text = errorMessage(reason),
                    color = colors.danger,
                    fontSize = 13.sp,
                    modifier = Modifier.testTag("community_composer_error"),
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun TopicPicker(
    state: CommunityComposerUiState,
    fieldColors: TextFieldColors,
    onToggleTopic: (Tag) -> Unit,
    onTopicInputChange: (String) -> Unit,
    onAddTopic: () -> Unit,
) {
    val colors = LoopkyTheme.colors
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            text = stringResource(R.string.community_composer_topics),
            fontSize = 11.sp,
            fontWeight = FontWeight.Bold,
            letterSpacing = 0.5.sp,
            color = colors.foregroundMuted,
        )
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            state.topics.forEach { topic ->
                TagChip(tag = topic.value, onRemove = { onToggleTopic(topic) })
            }
            if (state.canAddTopic) {
                state.suggestedTopics.forEach { topic ->
                    TagFilterChip(tag = topic.value, selected = false, onClick = { onToggleTopic(topic) })
                }
            }
        }
        // Above the field, not under it: the keyboard covers whatever sits below a focused field.
        state.topicError?.let { error ->
            Text(
                text = stringResource(error.message()),
                color = colors.danger,
                fontSize = 12.sp,
                modifier = Modifier.testTag("community_composer_tag_error"),
            )
        }
        if (state.canAddTopic) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(
                    value = state.topicInput,
                    onValueChange = onTopicInputChange,
                    singleLine = true,
                    placeholder = { Text(stringResource(R.string.community_composer_topic_input)) },
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                    keyboardActions = KeyboardActions(onDone = { onAddTopic() }),
                    isError = state.topicError != null,
                    shape = RoundedCornerShape(14.dp),
                    colors = fieldColors,
                    modifier = Modifier.weight(1f).testTag("community_composer_topic_input"),
                )
                TextButton(onClick = onAddTopic, modifier = Modifier.testTag("community_composer_topic_add")) {
                    Text(stringResource(R.string.community_composer_topic_add), color = colors.accentPrimary)
                }
            }
        } else {
            Text(
                text = stringResource(R.string.community_composer_topics_full),
                color = colors.foregroundMuted,
                fontSize = 12.sp,
            )
        }
    }
}

private fun TopicInputError.message(): Int = when (this) {
    TopicInputError.TooLong -> R.string.community_composer_tag_too_long
    TopicInputError.Reserved -> R.string.community_composer_tag_reserved
    TopicInputError.TooMany -> R.string.community_composer_topics_full
}
