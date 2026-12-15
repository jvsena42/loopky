package com.github.jvsena42.loopky.ui.importflow

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.CenterAlignedTopAppBar
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.github.jvsena42.loopky.R
import com.github.jvsena42.loopky.platform.OnDeviceModelStatus
import com.github.jvsena42.loopky.presentation.importflow.MaterialImportEffect
import com.github.jvsena42.loopky.presentation.importflow.MaterialImportUiState
import com.github.jvsena42.loopky.presentation.importflow.MaterialImportViewModel
import com.github.jvsena42.loopky.ui.layout.PaneWidth
import com.github.jvsena42.loopky.ui.layout.WindowWidthClass
import com.github.jvsena42.loopky.ui.layout.contentPane
import com.github.jvsena42.loopky.ui.layout.windowWidthClass
import com.github.jvsena42.loopky.ui.theme.LoopkyTheme
import org.koin.compose.viewmodel.koinViewModel

/** Who writes the cards: the model on this device, or the reader's own AI app given a prompt. */
private enum class AiSource { Device, App }

/**
 * "Ask your AI". On a device with a model the cards can be written here, from the reader's notes;
 * everywhere, the screen also gives the prompt for an AI app to build the deck through the CLI.
 */
@Composable
internal fun AskAiRoute(onBack: () -> Unit, onReview: () -> Unit) {
    val viewModel = koinViewModel<MaterialImportViewModel>()
    val state by viewModel.state.collectAsStateWithLifecycle()
    val currentBack by rememberUpdatedState(onBack)
    val currentReview by rememberUpdatedState(onReview)
    var chosen by rememberSaveable { mutableStateOf<AiSource?>(null) }

    LaunchedEffect(viewModel) {
        viewModel.effects.collect { effect ->
            when (effect) {
                MaterialImportEffect.NavigateReview -> currentReview()
                MaterialImportEffect.NavigateBack -> currentBack()
            }
        }
    }
    LifecycleResumeEffect(viewModel) {
        viewModel.refreshModelStatus()
        onPauseOrDispose {}
    }
    KeepScreenOn(whileTrue = state.isBusy)

    AskAiScreen(
        state = state,
        chosen = chosen,
        onSourceChange = { chosen = it },
        onBack = viewModel::onCancelClick,
        devicePane = { modifier -> MaterialPane(viewModel, state, modifier) },
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AskAiScreen(
    state: MaterialImportUiState,
    chosen: AiSource?,
    onSourceChange: (AiSource) -> Unit,
    onBack: () -> Unit,
    devicePane: @Composable (Modifier) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = LoopkyTheme.colors
    // Null until the device has answered, so the screen does not open on the prompt and then jump.
    val offersDevice = state.modelStatus?.let { it != OnDeviceModelStatus.Unavailable }
    val source = if (offersDevice == true) chosen ?: AiSource.Device else AiSource.App

    Scaffold(
        modifier = modifier,
        containerColor = colors.surfacePrimary,
        topBar = {
            CenterAlignedTopAppBar(
                title = { Text(stringResource(R.string.create_deck_ask_ai)) },
                navigationIcon = {
                    IconButton(onClick = onBack, modifier = Modifier.testTag("ask_ai_back")) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = stringResource(R.string.publish_back),
                            tint = colors.foregroundPrimary,
                        )
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = colors.surfacePrimary,
                    titleContentColor = colors.foregroundPrimary,
                ),
            )
        },
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                // Scaffold's padding already holds the navigation bar, which imePadding would count
                // a second time as a band of empty cream above the keyboard.
                .consumeWindowInsets(padding)
                .imePadding()
                .contentPane(PaneWidth.Reading)
                .padding(horizontal = 20.dp),
        ) {
            if (offersDevice == null) return@Column
            if (offersDevice) {
                // Switching away mid-run would drop the run's progress from the screen.
                SourceSwitch(source, enabled = !state.isBusy, onSourceChange = onSourceChange)
            }
            when (source) {
                AiSource.Device -> devicePane(Modifier.weight(1f).padding(vertical = 12.dp))
                AiSource.App -> PromptPane(Modifier.weight(1f))
            }
        }
    }
}

@Composable
private fun SourceSwitch(source: AiSource, enabled: Boolean, onSourceChange: (AiSource) -> Unit) {
    val colors = LoopkyTheme.colors
    SingleChoiceSegmentedButtonRow(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 8.dp)
            .testTag("ask_ai_source"),
    ) {
        AiSource.entries.forEachIndexed { index, option ->
            SegmentedButton(
                selected = option == source,
                onClick = { onSourceChange(option) },
                enabled = enabled,
                shape = SegmentedButtonDefaults.itemShape(index = index, count = AiSource.entries.size),
                modifier = Modifier.testTag("ask_ai_source_${option.name.lowercase()}"),
                colors = SegmentedButtonDefaults.colors(
                    activeContainerColor = colors.accentPrimarySoft,
                    activeContentColor = colors.accentPrimary,
                    activeBorderColor = colors.accentPrimary,
                    inactiveContainerColor = Color.Transparent,
                    inactiveContentColor = colors.foregroundSecondary,
                    inactiveBorderColor = colors.borderSubtle,
                ),
                label = {
                    Text(
                        text = stringResource(
                            when (option) {
                                AiSource.Device -> R.string.ask_ai_source_device
                                AiSource.App -> R.string.ask_ai_source_app
                            },
                        ),
                        fontSize = 14.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                },
            )
        }
    }
}

@Composable
private fun PromptPane(modifier: Modifier = Modifier) {
    var promptIdea by rememberSaveable { mutableStateOf(PromptIdea.Anime) }
    var promptRequest by rememberSaveable { mutableStateOf<String?>(null) }
    Column(modifier = modifier.verticalScroll(rememberScrollState())) {
        Spacer(Modifier.height(12.dp))
        AgentPromptCard(
            idea = promptIdea,
            request = promptRequest,
            onIdeaChange = {
                // Picking an idea replaces whatever was typed, as on the landing page.
                promptIdea = it
                promptRequest = null
            },
            onRequestChange = { promptRequest = it },
            detailed = windowWidthClass() != WindowWidthClass.Compact,
        )
        Spacer(Modifier.height(24.dp))
    }
}

@Preview
@Composable
private fun AskAiAppPreview() {
    LoopkyTheme {
        AskAiScreen(
            state = MaterialImportUiState(modelStatus = OnDeviceModelStatus.Ready),
            chosen = AiSource.App,
            onSourceChange = {},
            onBack = {},
            devicePane = {},
        )
    }
}

@Preview
@Composable
private fun AskAiNoModelPreview() {
    LoopkyTheme {
        AskAiScreen(
            state = MaterialImportUiState(modelStatus = OnDeviceModelStatus.Unavailable),
            chosen = null,
            onSourceChange = {},
            onBack = {},
            devicePane = {},
        )
    }
}
