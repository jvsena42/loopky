package com.github.jvsena42.loopky.ui.importflow

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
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
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.github.jvsena42.loopky.R
import com.github.jvsena42.loopky.ui.layout.PaneWidth
import com.github.jvsena42.loopky.ui.layout.WindowWidthClass
import com.github.jvsena42.loopky.ui.layout.contentPane
import com.github.jvsena42.loopky.ui.layout.windowWidthClass
import com.github.jvsena42.loopky.ui.theme.LoopkyTheme

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun AskAiScreen(onBack: () -> Unit, modifier: Modifier = Modifier) {
    val colors = LoopkyTheme.colors
    var promptIdea by rememberSaveable { mutableStateOf(PromptIdea.Anime) }
    var promptRequest by rememberSaveable { mutableStateOf<String?>(null) }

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
                .contentPane(PaneWidth.Reading)
                .padding(horizontal = 20.dp)
                // The request field sits near the bottom: without this the scroll container keeps
                // its full height behind the keyboard and the field cannot be scrolled clear.
                .imePadding()
                .verticalScroll(rememberScrollState()),
        ) {
            Spacer(Modifier.height(8.dp))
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
}

@Preview
@Composable
private fun AskAiScreenPreview() {
    LoopkyTheme { AskAiScreen(onBack = {}) }
}
