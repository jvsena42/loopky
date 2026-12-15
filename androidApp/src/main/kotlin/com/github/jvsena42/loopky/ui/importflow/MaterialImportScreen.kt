package com.github.jvsena42.loopky.ui.importflow

import android.content.Context
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.FileProvider
import com.github.jvsena42.loopky.R
import com.github.jvsena42.loopky.platform.OnDeviceModelStatus
import com.github.jvsena42.loopky.presentation.importflow.DraftingProgress
import com.github.jvsena42.loopky.presentation.importflow.MaterialImportUiState
import com.github.jvsena42.loopky.presentation.importflow.MaterialImportViewModel
import com.github.jvsena42.loopky.presentation.importflow.SkippedMaterial
import com.github.jvsena42.loopky.ui.components.LoopkyOutlinedButton
import com.github.jvsena42.loopky.ui.components.LoopkyPrimaryButton
import com.github.jvsena42.loopky.ui.theme.LoopkyTheme
import kotlinx.coroutines.launch
import java.io.File

/**
 * Cards from the reader's own notes, written by the model on the device. [viewModel] is the one
 * the screen around it holds, since leaving the screen and reaching the review are decided there.
 */
@Composable
internal fun MaterialPane(viewModel: MaterialImportViewModel, state: MaterialImportUiState, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val reader = remember(context) { MaterialReader(context) }

    // [name] is null for a photo just taken, whose file name is ours and no title for a deck.
    fun read(name: (PickedFile) -> String?, pick: suspend () -> Result<PickedFile>) {
        viewModel.onReadStarted()
        scope.launch {
            pick().fold(
                onSuccess = { file ->
                    reader.read(file)
                        .onSuccess { viewModel.onTextRead(it, name(file)) }
                        .onFailure { viewModel.onReadFailed(it.toReadException().reason) }
                    file.delete()
                },
                onFailure = { viewModel.onReadFailed(it.toReadException().reason) },
            )
        }
    }

    // Anything is selectable, as in the bulk import: a chat app's `.pptx` often arrives with no
    // type at all, and a narrower filter greys it out. The reader looks at the bytes.
    val filePicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) read(PickedFile::name) { context.contentResolver.readPickedFile(uri, context.cacheDir) }
    }
    val camera = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { taken ->
        val photo = context.notesPhoto()
        if (taken) read({ null }) { Result.success(PickedFile(photo.name, photo.path, header = byteArrayOf())) }
    }

    MaterialPaneContent(
        state = state,
        onTextChanged = viewModel::onTextChanged,
        onAddFile = { filePicker.launch(arrayOf("*/*")) },
        onTakePhoto = {
            val photo = context.notesPhoto()
            // Throws on a device with no camera app at all.
            runCatching {
                camera.launch(FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", photo))
            }
        },
        onDownloadModel = viewModel::onDownloadModel,
        onCreateCards = viewModel::onCreateCards,
        onReviewAnyway = viewModel::onReviewAnyway,
        onStop = viewModel::onStop,
        modifier = modifier,
    )
}

/** One file, reused: the camera writes into it and the reader deletes it. */
private fun Context.notesPhoto(): File = File(cacheDir, "notes").apply { mkdirs() }.resolve("photo.jpg")

/** The model only runs for the app on screen, so a display that times out would end the run. */
@Composable
internal fun KeepScreenOn(whileTrue: Boolean) {
    val view = LocalView.current
    DisposableEffect(view, whileTrue) {
        view.keepScreenOn = whileTrue
        onDispose { view.keepScreenOn = false }
    }
}

@Composable
private fun MaterialPaneContent(
    state: MaterialImportUiState,
    onTextChanged: (String) -> Unit,
    onAddFile: () -> Unit,
    onTakePhoto: () -> Unit,
    onDownloadModel: () -> Unit,
    onCreateCards: () -> Unit,
    onReviewAnyway: () -> Unit,
    onStop: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = LoopkyTheme.colors
    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(12.dp)) {
        OutlinedTextField(
            value = state.text,
            onValueChange = onTextChanged,
            enabled = !state.isBusy,
            modifier = Modifier
                .testTag("material_input")
                .fillMaxWidth()
                .weight(1f),
            textStyle = TextStyle(fontSize = 14.sp, color = colors.foregroundPrimary),
            placeholder = {
                Text(stringResource(R.string.material_placeholder), fontSize = 15.sp, color = colors.foregroundMuted)
            },
            shape = RoundedCornerShape(16.dp),
            colors = OutlinedTextFieldDefaults.colors(
                focusedBorderColor = colors.accentPrimary,
                unfocusedBorderColor = colors.borderSubtle,
                disabledBorderColor = colors.borderSubtle,
                cursorColor = colors.accentPrimary,
                focusedContainerColor = colors.surfaceCard,
                unfocusedContainerColor = colors.surfaceCard,
                disabledContainerColor = colors.surfaceCard,
            ),
        )
        SourceButtons(enabled = !state.isBusy, onAddFile = onAddFile, onTakePhoto = onTakePhoto)
        MaterialNotices(state, onDownloadModel)
        MainAction(state, onCreateCards, onReviewAnyway, onStop)
    }
}

@Composable
private fun SourceButtons(enabled: Boolean, onAddFile: () -> Unit, onTakePhoto: () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            LoopkyOutlinedButton(
                label = stringResource(R.string.material_add_file),
                onClick = onAddFile,
                enabled = enabled,
                modifier = Modifier.weight(1f).testTag("material_add_file"),
            )
            LoopkyOutlinedButton(
                label = stringResource(R.string.material_take_photo),
                onClick = onTakePhoto,
                enabled = enabled,
                modifier = Modifier.weight(1f).testTag("material_take_photo"),
            )
        }
        MaterialCaption(stringResource(R.string.material_formats))
    }
}

/** One button that is always the next thing to do, with the progress of whatever is running above it. */
@Composable
private fun MainAction(
    state: MaterialImportUiState,
    onCreateCards: () -> Unit,
    onReviewAnyway: () -> Unit,
    onStop: () -> Unit,
) {
    when {
        state.isBusy -> {
            MaterialProgress(state)
            LoopkyOutlinedButton(
                label = stringResource(R.string.material_stop),
                onClick = onStop,
                modifier = Modifier.fillMaxWidth().testTag("material_stop"),
            )
        }
        state.skipped != null -> LoopkyPrimaryButton(
            label = stringResource(R.string.material_review),
            onClick = onReviewAnyway,
            modifier = Modifier.fillMaxWidth().testTag("material_review"),
        )
        else -> {
            MaterialCaption(stringResource(R.string.material_privacy))
            LoopkyPrimaryButton(
                label = stringResource(R.string.material_create),
                onClick = onCreateCards,
                enabled = state.canCreate,
                modifier = Modifier.fillMaxWidth().testTag("material_create"),
            )
        }
    }
}

@Composable
private fun PreviewScreen(state: MaterialImportUiState) {
    LoopkyTheme {
        MaterialPaneContent(state, {}, {}, {}, {}, {}, {}, {}, Modifier.padding(20.dp))
    }
}

@Preview
@Composable
private fun MaterialDownloadPreview() = PreviewScreen(MaterialImportUiState(modelStatus = OnDeviceModelStatus.Downloadable))

@Preview
@Composable
private fun MaterialDraftingPreview() = PreviewScreen(
    MaterialImportUiState(
        text = "Plates move 2 to 10 cm per year.",
        modelStatus = OnDeviceModelStatus.Ready,
        progress = DraftingProgress(section = 3, sections = 5, cards = 9),
    ),
)

@Preview
@Composable
private fun MaterialSkippedPreview() = PreviewScreen(
    MaterialImportUiState(
        text = "Plates move 2 to 10 cm per year.",
        modelStatus = OnDeviceModelStatus.Ready,
        skipped = SkippedMaterial(cards = 12, skippedSections = 1, sections = 5),
    ),
)
