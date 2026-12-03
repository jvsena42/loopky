package com.github.jvsena42.loopky.ui.kids

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.github.jvsena42.loopky.presentation.settings.KidsModeViewModel
import org.koin.compose.viewmodel.koinViewModel

/**
 * Whether Kids mode is on, provided once above the nav host so any screen — deeplinked ones
 * included — can hide a social surface without its ViewModel knowing about it. The ViewModels that
 * open pubky.app refuse on their own as well; this is what keeps the control from being drawn.
 */
val LocalKidsMode = compositionLocalOf { false }

@Composable
fun ProvideKidsMode(content: @Composable () -> Unit) {
    val state by koinViewModel<KidsModeViewModel>().state.collectAsStateWithLifecycle()
    CompositionLocalProvider(LocalKidsMode provides state.isOn, content = content)
}
