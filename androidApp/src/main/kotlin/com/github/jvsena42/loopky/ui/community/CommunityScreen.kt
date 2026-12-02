package com.github.jvsena42.loopky.ui.community

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.github.jvsena42.loopky.R
import com.github.jvsena42.loopky.data.pubky.SessionProvider
import com.github.jvsena42.loopky.domain.model.CommunityFilter
import com.github.jvsena42.loopky.domain.model.CommunityPost
import com.github.jvsena42.loopky.domain.model.CommunityPostKind
import com.github.jvsena42.loopky.domain.model.PubkyIdentity
import com.github.jvsena42.loopky.domain.model.PubkyUri
import com.github.jvsena42.loopky.domain.model.Tag
import com.github.jvsena42.loopky.presentation.community.CommunityFeedUiState
import com.github.jvsena42.loopky.presentation.community.CommunityFeedViewModel
import com.github.jvsena42.loopky.presentation.community.ComposerMode
import com.github.jvsena42.loopky.presentation.community.DeckLinkPreview
import com.github.jvsena42.loopky.ui.components.LoadMoreFooter
import com.github.jvsena42.loopky.ui.components.LoopkyErrorBlock
import com.github.jvsena42.loopky.ui.components.LoopkyPullToRefreshBox
import com.github.jvsena42.loopky.ui.discover.SectionSpinner
import com.github.jvsena42.loopky.ui.discover.TopicRow
import com.github.jvsena42.loopky.ui.layout.PaneWidth
import com.github.jvsena42.loopky.ui.layout.ScreenBottomInsetSpacer
import com.github.jvsena42.loopky.ui.layout.ScreenTopInsetSpacer
import com.github.jvsena42.loopky.ui.layout.StatusBarScrim
import com.github.jvsena42.loopky.ui.layout.contentPane
import com.github.jvsena42.loopky.ui.layout.screenBottom
import com.github.jvsena42.loopky.ui.layout.screenSides
import com.github.jvsena42.loopky.ui.theme.LoopkyTheme
import org.koin.compose.koinInject
import org.koin.compose.viewmodel.koinViewModel

/** The Community tab: a feed of posts, filtered by whose and narrowed by topic. */
@Composable
fun CommunityRoute(navigation: CommunityNavigation) {
    val viewModel = koinViewModel<CommunityFeedViewModel>()
    val me = koinInject<SessionProvider>().current()?.identity?.pubky
    LaunchedEffect(viewModel) { viewModel.onStart() }
    CollectCommunityEffects(viewModel.effects, navigation)
    val state by viewModel.state.collectAsStateWithLifecycle()
    val previews by viewModel.deckPreviews.collectAsStateWithLifecycle()
    val sheets = rememberCommunitySheets()
    CommunitySheetsHost(
        sheets = sheets,
        topic = state.topic,
        findPost = { uri -> state.posts.firstOrNull { it.uri == uri } },
        onAddTag = viewModel::onAddTag,
        onToggleTag = viewModel::onToggleTag,
        onDelete = viewModel::onDelete,
        onBlocked = viewModel::onAuthorBlocked,
    )
    CommunityScreen(
        state = state,
        me = me,
        deckPreviews = previews,
        actions = PostActions(
            onOpen = viewModel::onPostClick,
            onAuthor = viewModel::onAuthorClick,
            onDeck = viewModel::onDeckClick,
            onDeckShown = viewModel::onDeckLinkShown,
            onToggleTag = viewModel::onToggleTag,
            onAddTag = sheets::tag,
            onReply = sheets::reply,
            onMakeDeck = viewModel::onMakeDeck,
            onEdit = sheets::edit,
            onDelete = sheets::delete,
            onReport = sheets::report,
        ),
        onFilterSelected = viewModel::onFilterSelected,
        onTopicSelected = viewModel::onTopicSelected,
        onRefresh = viewModel::onRefresh,
        onRetry = viewModel::onRetry,
        onLoadMore = viewModel::onLoadMore,
        onNewPost = { sheets.composer = ComposerMode.NewPost },
    )
}

@Suppress("LongParameterList")
@Composable
private fun CommunityScreen(
    state: CommunityFeedUiState,
    me: String?,
    deckPreviews: Map<String, DeckLinkPreview>,
    actions: PostActions,
    onFilterSelected: (CommunityFilter) -> Unit,
    onTopicSelected: (Tag?) -> Unit,
    onRefresh: () -> Unit,
    onRetry: () -> Unit,
    onLoadMore: () -> Unit,
    onNewPost: () -> Unit,
) {
    val colors = LoopkyTheme.colors
    Box(
        modifier = Modifier
            .fillMaxSize()
            .testTag("community_screen")
            .background(colors.surfacePrimary)
            .windowInsetsPadding(WindowInsets.screenSides),
    ) {
        LoopkyPullToRefreshBox(
            isRefreshing = state.isRefreshing,
            onRefresh = onRefresh,
            modifier = Modifier.fillMaxSize(),
        ) {
            LazyColumn(
                modifier = Modifier.fillMaxSize().contentPane(PaneWidth.Reading),
                contentPadding = PaddingValues(start = 20.dp, end = 20.dp, bottom = 96.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                item(key = "header") {
                    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                        ScreenTopInsetSpacer()
                        Text(
                            text = stringResource(R.string.community_title),
                            color = colors.foregroundPrimary,
                            fontSize = 28.sp,
                            lineHeight = 34.sp,
                            fontWeight = FontWeight.ExtraBold,
                        )
                        FilterRow(selected = state.filter, onSelected = onFilterSelected)
                    }
                }
                if (state.topics.isNotEmpty()) {
                    item(key = "topics") {
                        TopicRow(
                            tags = state.topics,
                            selectedTags = listOfNotNull(state.topic),
                            onTagSelected = onTopicSelected,
                        )
                    }
                }
                feedBody(state, me, deckPreviews, actions, onRetry, onLoadMore)
                item(key = "bottom_inset") { ScreenBottomInsetSpacer() }
            }
        }
        StatusBarScrim(color = colors.surfacePrimary)
        ExtendedFloatingActionButton(
            onClick = onNewPost,
            icon = { Icon(Icons.Rounded.Edit, contentDescription = null) },
            text = { Text(stringResource(R.string.community_new_post)) },
            containerColor = colors.accentPrimary,
            contentColor = colors.foregroundOnAccent,
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .windowInsetsPadding(WindowInsets.screenBottom)
                .padding(20.dp)
                .testTag("community_new_post"),
        )
    }
}

@Suppress("LongParameterList")
private fun LazyListScope.feedBody(
    state: CommunityFeedUiState,
    me: String?,
    deckPreviews: Map<String, DeckLinkPreview>,
    actions: PostActions,
    onRetry: () -> Unit,
    onLoadMore: () -> Unit,
) {
    val error = state.error
    when {
        state.isLoading -> item(key = "loading") { SectionSpinner(Modifier.testTag("community_loading")) }
        error != null -> item(key = "error") {
            LoopkyErrorBlock(reason = error, onRetry = onRetry, modifier = Modifier.padding(top = 40.dp))
        }
        state.isEmpty -> item(key = "empty") { EmptyFeed(state.filter, state.topic) }
        else -> {
            items(state.posts, key = { it.uri.value }) { post ->
                PostCard(
                    post = post,
                    isOwn = post.authorPubky == me,
                    deckPreviews = deckPreviews,
                    actions = actions,
                )
            }
            if (state.nextCursor != null) {
                item(key = "more") {
                    if (state.loadMoreFailed) {
                        TextButton(onClick = onLoadMore, modifier = Modifier.fillMaxWidth()) {
                            Text(stringResource(R.string.community_load_more_retry))
                        }
                    } else {
                        LoadMoreFooter(isLoading = state.isLoadingMore, onLoadMore = onLoadMore)
                    }
                }
            }
        }
    }
}

@Composable
private fun FilterRow(selected: CommunityFilter, onSelected: (CommunityFilter) -> Unit) {
    val colors = LoopkyTheme.colors
    SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
        CommunityFilter.entries.forEachIndexed { index, filter ->
            SegmentedButton(
                selected = filter == selected,
                onClick = { onSelected(filter) },
                shape = SegmentedButtonDefaults.itemShape(index, CommunityFilter.entries.size),
                colors = SegmentedButtonDefaults.colors(
                    activeContainerColor = colors.accentPrimary,
                    activeContentColor = colors.foregroundOnAccent,
                    inactiveContainerColor = colors.surfaceCard,
                    inactiveContentColor = colors.foregroundSecondary,
                    activeBorderColor = colors.accentPrimary,
                    inactiveBorderColor = colors.borderSubtle,
                ),
                modifier = Modifier.testTag("community_filter_${filter.name.lowercase()}"),
            ) {
                Text(stringResource(filter.labelRes()))
            }
        }
    }
}

private fun CommunityFilter.labelRes(): Int = when (this) {
    CommunityFilter.All -> R.string.community_filter_all
    CommunityFilter.Friends -> R.string.community_filter_friends
    CommunityFilter.Me -> R.string.community_filter_me
}

@Composable
private fun EmptyFeed(filter: CommunityFilter, topic: Tag?) {
    val text = when {
        topic != null -> stringResource(R.string.community_empty_topic, topic.value)
        filter == CommunityFilter.Friends -> stringResource(R.string.community_empty_friends)
        filter == CommunityFilter.Me -> stringResource(R.string.community_empty_me)
        else -> stringResource(R.string.community_empty_all)
    }
    Text(
        text = text,
        color = LoopkyTheme.colors.foregroundMuted,
        fontSize = 15.sp,
        textAlign = TextAlign.Center,
        modifier = Modifier.fillMaxWidth().padding(top = 48.dp, start = 24.dp, end = 24.dp).testTag("community_empty"),
    )
}

@Preview
@Composable
private fun CommunityScreenPreview() {
    LoopkyTheme {
        CommunityScreen(
            state = CommunityFeedUiState(
                trendingTopics = listOf(Tag("japanese"), Tag("math")),
                posts = listOf(
                    CommunityPost(
                        uri = PubkyUri("pubky://ada/pub/pubky.app/posts/0034A"),
                        id = "0034A",
                        author = PubkyIdentity("ada", "Ada", null, null),
                        content = "What helps you remember kanji?",
                        indexedAt = System.currentTimeMillis() - 60_000,
                        kind = CommunityPostKind.Discussion,
                        parentUri = null,
                        tags = emptyList(),
                        replyCount = 0,
                        isDeleted = false,
                        inCommunity = true,
                    ),
                ),
                hasLoaded = true,
            ),
            me = null,
            deckPreviews = emptyMap(),
            actions = PostActions(onReply = {}),
            onFilterSelected = {},
            onTopicSelected = {},
            onRefresh = {},
            onRetry = {},
            onLoadMore = {},
            onNewPost = {},
        )
    }
}
