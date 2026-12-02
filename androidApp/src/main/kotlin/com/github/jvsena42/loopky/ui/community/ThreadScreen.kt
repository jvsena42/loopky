package com.github.jvsena42.loopky.ui.community

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTagsAsResourceId
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.github.jvsena42.loopky.R
import com.github.jvsena42.loopky.data.pubky.SessionProvider
import com.github.jvsena42.loopky.domain.model.CommunityPost
import com.github.jvsena42.loopky.domain.model.Deck
import com.github.jvsena42.loopky.presentation.community.CommunityThreadUiState
import com.github.jvsena42.loopky.presentation.community.CommunityThreadViewModel
import com.github.jvsena42.loopky.presentation.community.DeckLinkPreview
import com.github.jvsena42.loopky.presentation.community.DeckPicker
import com.github.jvsena42.loopky.ui.components.BlockedAccountNotice
import com.github.jvsena42.loopky.ui.components.LoopkyErrorBlock
import com.github.jvsena42.loopky.ui.components.LoopkyPullToRefreshBox
import com.github.jvsena42.loopky.ui.components.errorMessage
import com.github.jvsena42.loopky.ui.discover.SectionSpinner
import com.github.jvsena42.loopky.ui.layout.PaneWidth
import com.github.jvsena42.loopky.ui.layout.ScreenBottomInsetSpacer
import com.github.jvsena42.loopky.ui.layout.contentPane
import com.github.jvsena42.loopky.ui.layout.withoutBottom
import com.github.jvsena42.loopky.ui.theme.LoopkyTheme
import org.koin.compose.koinInject
import org.koin.compose.viewmodel.koinViewModel
import org.koin.core.parameter.parametersOf

/** A post and its replies, three levels deep; deeper replies open a thread of their own. */
@Composable
fun ThreadRoute(uri: String, navigation: CommunityNavigation, onBack: () -> Unit) {
    val viewModel = koinViewModel<CommunityThreadViewModel>(key = "thread:$uri") { parametersOf(uri) }
    val me = koinInject<SessionProvider>().current()?.identity?.pubky
    CollectCommunityEffects(viewModel.effects, navigation)
    val state by viewModel.state.collectAsStateWithLifecycle()
    val previews by viewModel.deckPreviews.collectAsStateWithLifecycle()
    val sheets = rememberCommunitySheets()
    val content = state as? CommunityThreadUiState.Content
    CommunitySheetsHost(
        sheets = sheets,
        topic = null,
        findPost = { target -> content?.rows?.firstOrNull { it.post.uri == target }?.post },
        onAddTag = viewModel::onAddTag,
        onToggleTag = viewModel::onToggleTag,
        onDelete = viewModel::onDelete,
        onBlocked = viewModel::onAuthorBlocked,
    )
    content?.deckPicker?.let { picker ->
        DeckPickerSheet(picker, onPick = viewModel::onDeckPicked, onDismiss = viewModel::onDeckPickerDismiss)
    }
    content?.deckAnswer?.let { prompt ->
        RequestReplyDialog(
            prompt = prompt,
            onConfirm = viewModel::onDeckAnswerConfirm,
            onDismiss = viewModel::onDeckAnswerDismiss,
        )
    }
    ThreadScreen(
        state = state,
        me = me,
        deckPreviews = previews,
        actions = PostActions(
            onAuthor = viewModel::onAuthorClick,
            onDeck = viewModel::onDeckClick,
            onDeckShown = viewModel::onDeckLinkShown,
            onToggleTag = viewModel::onToggleTag,
            onAddTag = sheets::tag,
            onReply = sheets::reply,
            onMakeDeck = { viewModel.onMakeDeck() },
            onEdit = sheets::edit,
            onDelete = sheets::delete,
            onReport = sheets::report,
        ),
        onOpenSubthread = viewModel::onOpenSubthread,
        onAnswerWithDeck = viewModel::onAnswerWithDeck,
        onRefresh = viewModel::onRefresh,
        onRetry = viewModel::onRetry,
        onBack = onBack,
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Suppress("LongParameterList")
@Composable
private fun ThreadScreen(
    state: CommunityThreadUiState,
    me: String?,
    deckPreviews: Map<String, DeckLinkPreview>,
    actions: PostActions,
    onOpenSubthread: (CommunityPost) -> Unit,
    onAnswerWithDeck: () -> Unit,
    onRefresh: () -> Unit,
    onRetry: () -> Unit,
    onBack: () -> Unit,
) {
    val colors = LoopkyTheme.colors
    Scaffold(
        modifier = Modifier.testTag("community_thread_screen"),
        containerColor = colors.surfacePrimary,
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        text = stringResource(R.string.community_thread_title),
                        fontSize = 20.sp,
                        fontWeight = FontWeight.ExtraBold,
                        color = colors.foregroundPrimary,
                    )
                },
                navigationIcon = {
                    IconButton(onClick = onBack, modifier = Modifier.testTag("community_thread_back")) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = stringResource(R.string.community_back),
                            tint = colors.foregroundPrimary,
                        )
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = colors.surfacePrimary),
            )
        },
    ) { padding ->
        // A scrolling list passes under the navigation bar, so only the top bar's edge is padded here.
        Box(modifier = Modifier.fillMaxSize().padding(padding.withoutBottom())) {
            when (state) {
                CommunityThreadUiState.Loading -> SectionSpinner(Modifier.align(Alignment.Center))
                CommunityThreadUiState.Hidden -> BlockedAccountNotice(
                    Modifier.contentPane(PaneWidth.Reading).padding(24.dp).testTag("community_thread_hidden"),
                )
                is CommunityThreadUiState.Error -> LoopkyErrorBlock(
                    reason = state.reason,
                    onRetry = onRetry,
                    modifier = Modifier.align(Alignment.Center),
                )
                is CommunityThreadUiState.Content -> LoopkyPullToRefreshBox(
                    isRefreshing = state.isRefreshing,
                    onRefresh = onRefresh,
                    modifier = Modifier.fillMaxSize(),
                ) {
                    ThreadList(state, me, deckPreviews, actions, onOpenSubthread, onAnswerWithDeck)
                }
            }
        }
    }
}

@Composable
private fun ThreadList(
    state: CommunityThreadUiState.Content,
    me: String?,
    deckPreviews: Map<String, DeckLinkPreview>,
    actions: PostActions,
    onOpenSubthread: (CommunityPost) -> Unit,
    onAnswerWithDeck: () -> Unit,
) {
    val colors = LoopkyTheme.colors
    val root = state.root.post
    LazyColumn(
        modifier = Modifier.fillMaxSize().contentPane(PaneWidth.Reading),
        contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 4.dp, bottom = 32.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        items(state.rows, key = { it.post.uri.value }) { row ->
            Column(modifier = Modifier.padding(start = (row.depth * INDENT_DP).dp)) {
                if (row.depth == 0) {
                    PostCard(post = row.post, isOwn = row.post.authorPubky == me, deckPreviews = deckPreviews, actions = actions)
                    if (root.isAnswerableRequest && root.authorPubky != me) {
                        OutlinedButton(
                            onClick = onAnswerWithDeck,
                            modifier = Modifier.fillMaxWidth().padding(top = 8.dp).testTag("community_answer_with_deck"),
                        ) {
                            Text(stringResource(R.string.community_answer_with_deck), color = colors.accentPrimary)
                        }
                    }
                    Spacer(Modifier.height(8.dp))
                } else {
                    Row(modifier = Modifier.height(IntrinsicSize.Min)) {
                        Box(
                            modifier = Modifier
                                .padding(vertical = 4.dp)
                                .width(2.dp)
                                .fillMaxHeight()
                                .background(colors.borderSubtle),
                        )
                        Spacer(Modifier.width(10.dp))
                        PostCard(
                            post = row.post,
                            isOwn = row.post.authorPubky == me,
                            deckPreviews = deckPreviews,
                            actions = actions,
                            framed = false,
                        )
                    }
                    if (row.hasMoreBelow) {
                        TextButton(
                            onClick = { onOpenSubthread(row.post) },
                            modifier = Modifier.testTag("community_continue_${row.post.id}"),
                        ) {
                            Text(
                                text = pluralStringResource(
                                    R.plurals.community_continue_thread,
                                    row.post.replyCount,
                                    row.post.replyCount,
                                ),
                                color = colors.accentPrimary,
                            )
                        }
                    }
                }
            }
        }
        if (state.rows.size == 1) {
            item(key = "no_replies") {
                Text(
                    text = stringResource(R.string.community_no_replies),
                    color = colors.foregroundMuted,
                    fontSize = 14.sp,
                    modifier = Modifier.padding(vertical = 16.dp),
                )
            }
        }
        item(key = "bottom_inset") { ScreenBottomInsetSpacer() }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun DeckPickerSheet(picker: DeckPicker, onPick: (Deck) -> Unit, onDismiss: () -> Unit) {
    val colors = LoopkyTheme.colors
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = colors.surfaceCard,
        modifier = Modifier.semantics { testTagsAsResourceId = true },
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(start = 20.dp, end = 20.dp, bottom = 32.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text = stringResource(R.string.community_pick_deck_title),
                fontSize = 20.sp,
                fontWeight = FontWeight.ExtraBold,
                color = colors.foregroundPrimary,
            )
            val error = picker.error
            when {
                picker.isLoading -> SectionSpinner()
                error != null -> Text(errorMessage(error), color = colors.danger)
                picker.decks.isEmpty() -> Text(
                    text = stringResource(R.string.community_pick_deck_empty),
                    color = colors.foregroundMuted,
                )
                else -> LazyColumn(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    items(picker.decks, key = { it.id }) { deck -> PickableDeck(deck) { onPick(deck) } }
                }
            }
        }
    }
}

@Composable
private fun PickableDeck(deck: Deck, onClick: () -> Unit) {
    val colors = LoopkyTheme.colors
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(colors.surfacePrimary)
            .clickable(role = Role.Button, onClick = onClick)
            .testTag("community_pick_deck_${deck.id}")
            .padding(14.dp),
    ) {
        Text(text = deck.coverEmoji?.takeIf { it.isNotBlank() } ?: "📚", fontSize = 22.sp)
        Spacer(Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = deck.title,
                color = colors.foregroundPrimary,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = pluralStringResource(R.plurals.card_count, deck.cardCount, deck.cardCount),
                color = colors.foregroundMuted,
                fontSize = 12.sp,
            )
        }
    }
}

private const val INDENT_DP = 16
