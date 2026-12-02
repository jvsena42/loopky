package com.github.jvsena42.loopky.ui.community

import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTagsAsResourceId
import androidx.compose.ui.text.font.FontWeight
import com.github.jvsena42.loopky.R
import com.github.jvsena42.loopky.domain.model.CommunityPost
import com.github.jvsena42.loopky.domain.model.PubkyUri
import com.github.jvsena42.loopky.domain.model.Tag
import com.github.jvsena42.loopky.presentation.community.CommunityComposerViewModel
import com.github.jvsena42.loopky.presentation.community.ComposerMode
import com.github.jvsena42.loopky.ui.components.AddTagSheet
import com.github.jvsena42.loopky.ui.components.ReportSheetHost
import com.github.jvsena42.loopky.ui.components.announceReport
import com.github.jvsena42.loopky.ui.theme.LoopkyTheme
import org.koin.compose.viewmodel.koinViewModel

/** The sheets and dialogs a post raises, held by the screen that shows the posts. */
@Stable
class CommunitySheets internal constructor(restoreComposer: Boolean = false) {
    var composer by mutableStateOf<ComposerMode?>(null)

    /** The composer was open when the activity was recreated; its mode comes back from its ViewModel. */
    internal var restoreComposer by mutableStateOf(restoreComposer)
    internal var tagging by mutableStateOf<PubkyUri?>(null)
    internal var deleting by mutableStateOf<CommunityPost?>(null)
    internal var reporting by mutableStateOf<CommunityPost?>(null)

    fun reply(post: CommunityPost) {
        composer = ComposerMode.Reply(post.uri)
    }

    fun edit(post: CommunityPost) {
        composer = ComposerMode.Edit(post)
    }

    fun tag(post: CommunityPost) {
        tagging = post.uri
    }

    fun delete(post: CommunityPost) {
        deleting = post
    }

    fun report(post: CommunityPost) {
        reporting = post
    }
}

/**
 * Saves only whether the composer was open: the ViewModel outlives a rotation and still holds the
 * mode and the text, so the sheet reopens on them rather than on a fresh start.
 */
@Composable
fun rememberCommunitySheets(): CommunitySheets = rememberSaveable(
    saver = Saver(save = { it.composer != null }, restore = { CommunitySheets(restoreComposer = it) }),
) { CommunitySheets() }

/**
 * Draws whatever [sheets] has raised. [findPost] reads the post back from the screen's current
 * state, so the tag sheet shows a label the moment it is added.
 */
@Composable
fun CommunitySheetsHost(
    sheets: CommunitySheets,
    topic: Tag?,
    findPost: (PubkyUri) -> CommunityPost?,
    onAddTag: (CommunityPost, String) -> Unit,
    onToggleTag: (CommunityPost, Tag) -> Unit,
    onDelete: (CommunityPost) -> Unit,
    onBlocked: (String) -> Unit,
) {
    val context = LocalContext.current
    if (sheets.restoreComposer) {
        val composerViewModel = koinViewModel<CommunityComposerViewModel>()
        LaunchedEffect(Unit) {
            sheets.composer = composerViewModel.state.value.mode
            sheets.restoreComposer = false
        }
    }
    sheets.composer?.let { mode ->
        ComposerSheet(mode = mode, topic = topic, onDismiss = { sheets.composer = null })
    }
    sheets.tagging?.let(findPost)?.let { post ->
        AddTagSheet(
            tags = post.tags.filter { it.mine }.map { it.tag.value },
            onAddTag = { onAddTag(post, it) },
            onRemoveTag = { onToggleTag(post, Tag(it)) },
            onDismiss = { sheets.tagging = null },
            modifier = Modifier.semantics { testTagsAsResourceId = true },
        )
    }
    sheets.deleting?.let { post ->
        DeleteDialog(
            onConfirm = {
                sheets.deleting = null
                onDelete(post)
            },
            onDismiss = { sheets.deleting = null },
        )
    }
    sheets.reporting?.let { post ->
        ReportSheetHost(
            accountPubky = post.authorPubky,
            deck = null,
            postUri = post.uri.value,
            onDismiss = { sheets.reporting = null },
            onSent = { blocked ->
                sheets.reporting = null
                context.announceReport(blocked) { onBlocked(post.authorPubky) }
            },
        )
    }
}

@Composable
private fun DeleteDialog(onConfirm: () -> Unit, onDismiss: () -> Unit) {
    val colors = LoopkyTheme.colors
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = colors.surfaceCard,
        modifier = Modifier.semantics { testTagsAsResourceId = true },
        title = {
            Text(
                text = stringResource(R.string.community_delete_title),
                color = colors.foregroundPrimary,
                fontWeight = FontWeight.ExtraBold,
            )
        },
        text = { Text(stringResource(R.string.community_delete_body), color = colors.foregroundSecondary) },
        confirmButton = {
            TextButton(onClick = onConfirm, modifier = Modifier.testTag("community_delete_confirm")) {
                Text(stringResource(R.string.community_delete), color = colors.danger, fontWeight = FontWeight.Bold)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.community_cancel), color = colors.foregroundMuted)
            }
        },
    )
}
