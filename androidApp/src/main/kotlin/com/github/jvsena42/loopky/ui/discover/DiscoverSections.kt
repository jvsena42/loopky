package com.github.jvsena42.loopky.ui.discover

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.ScrollableState
import androidx.compose.foundation.gestures.snapping.SnapPosition
import androidx.compose.foundation.gestures.snapping.rememberSnapFlingBehavior
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.github.jvsena42.loopky.R
import com.github.jvsena42.loopky.domain.model.Tag
import com.github.jvsena42.loopky.presentation.discover.DiscoverDeck
import com.github.jvsena42.loopky.presentation.discover.DiscoverPerson
import com.github.jvsena42.loopky.presentation.discover.SectionState
import com.github.jvsena42.loopky.ui.components.DeckTile
import com.github.jvsena42.loopky.ui.components.PubkyAvatar
import com.github.jvsena42.loopky.ui.components.TagFilterChip
import com.github.jvsena42.loopky.ui.request.DeckRequestCallout
import com.github.jvsena42.loopky.ui.theme.LoopkyTheme
import com.github.jvsena42.loopky.ui.util.label
import com.github.jvsena42.loopky.ui.util.truncatedPubky

/**
 * The shared furniture of Discover's strips. Kept beside [DiscoverScreen] rather than in
 * `ui/components` because the section header, the strip spinner and the two-column grid row are
 * Discover's own layout language, not app-wide components.
 */

/** Small caps label above a strip. Matches the convention the rest of the app already uses. */
@Composable
fun SectionHeader(
    text: String,
    modifier: Modifier = Modifier,
    trailing: @Composable (() -> Unit)? = null,
) {
    Row(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // Weighted, or a long multi-tag title takes the whole row and squeezes Clear out of it.
        Text(
            text = text,
            color = LoopkyTheme.colors.foregroundSecondary,
            fontSize = 13.sp,
            fontWeight = FontWeight.W700,
            modifier = Modifier.weight(1f, fill = false),
        )
        trailing?.invoke()
    }
}

/**
 * A strip's own spinner. Deliberately not `LoopkyLoadingScreen`, which fills the viewport and must
 * not sit inside a scrolling list — each strip spins in its own row while the others render.
 */
@Composable
fun SectionSpinner(modifier: Modifier = Modifier) {
    Row(
        modifier = modifier.fillMaxWidth().padding(vertical = 20.dp),
        horizontalArrangement = Arrangement.Center,
    ) {
        CircularProgressIndicator(
            modifier = Modifier.size(24.dp),
            color = LoopkyTheme.colors.accentPrimary,
            strokeWidth = 2.dp,
        )
    }
}

/** A one-line explanation where a strip settled with nothing in it. */
@Composable
fun SectionHint(text: String, modifier: Modifier = Modifier) {
    Text(
        text = text,
        modifier = modifier.fillMaxWidth().padding(vertical = 8.dp),
        color = LoopkyTheme.colors.foregroundMuted,
        fontSize = 13.sp,
    )
}

/**
 * Horizontally scrolling topic chips, faded at whichever edge has more behind it.
 *
 * Without the fade the row simply cut its trailing chip mid-word at the screen inset, which reads
 * as a clipping bug rather than as an invitation to scroll.
 *
 * Lazy so each chip can animate: a selection narrows the row to the tags that still match, and
 * chips popping in and out with nothing moving reads as the row flickering rather than filtering.
 * The chosen chips lead the row, so a change of selection scrolls back to the start to show them.
 */
@Composable
fun TopicRow(
    tags: List<Tag>,
    selectedTags: List<Tag>,
    onTagSelected: (Tag?) -> Unit,
    modifier: Modifier = Modifier,
) {
    val listState = rememberLazyListState()
    val surface = LoopkyTheme.colors.surfacePrimary
    LaunchedEffect(selectedTags) { listState.animateScrollToItem(0) }
    LazyRow(
        state = listState,
        modifier = modifier
            .fillMaxWidth()
            .testTag("discover_topic_row")
            .scrollEdgeFade(listState, surface),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        items(tags, key = { it.value }) { tag ->
            TagFilterChip(
                tag = tag.value,
                selected = tag in selectedTags,
                onClick = { onTagSelected(tag) },
                modifier = Modifier
                    .animateItem()
                    .testTag("discover_topic_chip"),
            )
        }
    }
}

/**
 * One line rather than a `LoopkyErrorBlock`: topics are a
 * filter above the content, and a full error block there would outweigh the decks it filters.
 */
@Composable
fun TopicsErrorLine(
    onRetry: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = LoopkyTheme.colors
    Row(
        modifier = modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(
            text = stringResource(R.string.discover_topics_error),
            color = colors.foregroundMuted,
            fontSize = 13.sp,
            modifier = Modifier.weight(1f, fill = false),
        )
        TextButton(onClick = onRetry, modifier = Modifier.testTag("discover_topics_retry")) {
            Text(
                text = stringResource(R.string.home_retry),
                color = colors.accentPrimary,
                fontSize = 13.sp,
                fontWeight = FontWeight.Bold,
            )
        }
    }
}

/**
 * One row of the deck grid, [columns] tiles wide. The grid is built from chunked rows rather than
 * a `LazyVerticalGrid` because it lives inside the screen's own `LazyColumn`.
 *
 * [columns] is passed in rather than read here so it matches the count the caller chunked by — the
 * two going out of step would leave a row either overfull or short of its padding.
 */
@Composable
fun DeckRow(
    decks: List<DiscoverDeck>,
    columns: Int,
    onOpenDeck: (String, String) -> Unit,
    onOpenAuthor: (String) -> Unit,
    modifier: Modifier = Modifier,
    tileTestTag: String = "discover_deck_tile",
) {
    Row(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        decks.forEach { deck ->
            DeckTile(
                deckId = deck.id,
                authorPubky = deck.authorPubky,
                title = deck.title,
                cardCount = deck.cardCount,
                coverEmoji = deck.coverEmoji,
                coverImage = deck.coverImage,
                authorLabel = deck.author.label(),
                onClick = { onOpenDeck(deck.authorPubky, deck.id) },
                onAuthorClick = { onOpenAuthor(deck.authorPubky) },
                modifier = Modifier.weight(1f).testTag(tileTestTag),
            )
        }
        // Keeps a short last row's tiles at their column width instead of stretching them across
        // everything a full row would have held.
        repeat(columns - decks.size) {
            Spacer(modifier = Modifier.weight(1f))
        }
    }
}

/**
 * One suggested account: avatar, name, truncated pubky, and a follow pill. Tapping the tile opens
 * the profile; tapping the pill follows without leaving Discover, which is the whole point for
 * someone who has nobody to follow yet.
 */
@Composable
fun PersonTile(
    person: DiscoverPerson,
    onOpenProfile: () -> Unit,
    onFollowToggle: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = LoopkyTheme.colors
    val pillShape = RoundedCornerShape(50)
    Column(
        modifier = modifier
            .testTag("discover_person")
            .clip(RoundedCornerShape(20.dp))
            .background(colors.surfaceCard)
            .clickable(onClick = onOpenProfile)
            .padding(horizontal = 14.dp, vertical = 14.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        PubkyAvatar(identity = person.identity, size = 56.dp)
        Text(
            text = person.identity.label(),
            color = colors.foregroundPrimary,
            fontSize = 13.sp,
            fontWeight = FontWeight.W700,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Text(
            text = truncatedPubky(person.identity.pubky),
            color = colors.foregroundMuted,
            fontSize = 11.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Text(
            text = stringResource(
                if (person.isFollowing) {
                    R.string.component_author_row_following
                } else {
                    R.string.component_author_row_follow
                },
            ),
            color = if (person.isFollowing) colors.accentSecondary else colors.foregroundOnAccent,
            fontSize = 12.sp,
            fontWeight = FontWeight.W700,
            modifier = Modifier
                .testTag("discover_follow")
                .clip(pillShape)
                .background(
                    if (person.isFollowing) colors.accentSecondarySoft else colors.accentSecondary,
                )
                .clickable(enabled = !person.isFollowPending, onClick = onFollowToggle)
                .alpha(if (person.isFollowPending) PENDING_ALPHA else 1f)
                .padding(horizontal = 16.dp, vertical = 6.dp),
        )
    }
}

/**
 * Shown when global browse comes back with nothing. Never a plain dead end: the index being young
 * is stated plainly, and there is still something to do.
 */
@Composable
fun BrowseEmptyBlock(
    selectedTags: List<Tag>,
    onSearch: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = LoopkyTheme.colors
    Column(
        modifier = modifier
            .fillMaxWidth()
            .testTag("discover_browse_empty")
            .padding(top = 24.dp, bottom = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(
            text = stringResource(
                if (selectedTags.isEmpty()) {
                    R.string.discover_browse_empty_emoji
                } else {
                    R.string.discover_empty_tag_emoji
                },
            ),
            fontSize = 36.sp,
            lineHeight = 43.sp,
        )
        Text(
            text = when (selectedTags.size) {
                0 -> stringResource(R.string.discover_browse_empty_title)
                1 -> stringResource(R.string.discover_empty_tag_title, selectedTags.single().value)
                else -> stringResource(R.string.discover_empty_tags_title)
            },
            color = colors.foregroundPrimary,
            fontSize = 16.sp,
            fontWeight = FontWeight.Bold,
        )
        Text(
            text = when (selectedTags.size) {
                0 -> stringResource(R.string.discover_browse_empty_subtitle)
                1 -> stringResource(R.string.discover_empty_tag_subtitle)
                else -> stringResource(R.string.discover_empty_tags_subtitle)
            },
            color = colors.foregroundMuted,
            fontSize = 13.sp,
        )
        if (selectedTags.isEmpty()) {
            Spacer(modifier = Modifier.size(4.dp))
            Text(
                text = stringResource(R.string.discover_search_cta),
                color = colors.foregroundOnAccent,
                fontSize = 14.sp,
                fontWeight = FontWeight.Bold,
                modifier = Modifier
                    .testTag("discover_browse_empty_search")
                    .clip(RoundedCornerShape(50))
                    .background(colors.accentSecondary)
                    .clickable(onClick = onSearch)
                    .padding(horizontal = 20.dp, vertical = 12.dp),
            )
        }
    }
}

/** Dims the pill while a follow request is in flight, matching AuthorRow. */
private const val PENDING_ALPHA = 0.5f

/**
 * A snapping `LazyRow`, not Material 3's `HorizontalUncontainedCarousel` (#651): the carousel throws
 * `IndexOutOfBoundsException` from `Strategy.getKeylineListForScrollOffset` whenever its scroll
 * offset passes the maximum — the row scrolled to its end when the page spinner's slot leaves or a
 * blocked person is removed, or the window widening under it — and material3 1.5.0 still has it.
 */
@Composable
internal fun PeopleRow(
    people: SectionState<DiscoverPerson>,
    onOpenAuthor: (String) -> Unit,
    onFollowToggle: (String) -> Unit,
    onEndReached: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val listState = rememberLazyListState()
    val endReached by rememberUpdatedState(onEndReached)
    LazyRow(
        state = listState,
        flingBehavior = rememberSnapFlingBehavior(listState, StartUnlessLast),
        modifier = modifier
            .fillMaxWidth()
            .height(PERSON_TILE_HEIGHT)
            .testTag("discover_people_row")
            .scrollEdgeFade(listState, LoopkyTheme.colors.surfacePrimary),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        itemsIndexed(people.items, key = { _, person -> person.identity.pubky }) { index, person ->
            // The trigger rides the tiles: ask once the reader is within a tile of the end, which
            // is early enough that the next page lands before the row runs out under their finger.
            if (index >= people.items.lastIndex - PEOPLE_PREFETCH_DISTANCE) {
                LaunchedEffect(index, people.cursor) { endReached() }
            }
            PersonTile(
                person = person,
                onOpenProfile = { onOpenAuthor(person.identity.pubky) },
                onFollowToggle = { onFollowToggle(person.identity.pubky) },
                modifier = Modifier
                    .animateItem()
                    .width(PERSON_TILE_WIDTH),
            )
        }
        // The page in flight takes a slot at the end, so the spinner sits where the next tile
        // will land rather than below a row the reader is scrolling sideways.
        if (people.isLoadingMore) {
            item(key = "people_loading_more") {
                Box(
                    modifier = Modifier
                        .width(PERSON_TILE_WIDTH)
                        .fillMaxHeight()
                        .testTag("discover_people_loading_more"),
                    contentAlignment = Alignment.Center,
                ) {
                    SectionSpinner()
                }
            }
        }
    }
}

/**
 * Start-aligned, except the last item, which aligns to the trailing edge: its start is past the
 * row's maximum scroll, so a slow release at the end would otherwise snap back a tile and leave
 * the last one clipped under the fade.
 */
private object StartUnlessLast : SnapPosition {
    override fun position(
        layoutSize: Int,
        itemSize: Int,
        beforeContentPadding: Int,
        afterContentPadding: Int,
        itemIndex: Int,
        itemCount: Int,
    ): Int = if (itemIndex == itemCount - 1) {
        layoutSize - afterContentPadding - itemSize
    } else {
        SnapPosition.Start.position(
            layoutSize, itemSize, beforeContentPadding, afterContentPadding, itemIndex, itemCount,
        )
    }
}

/** How close to the end of the people row asking for the next page starts. */
private const val PEOPLE_PREFETCH_DISTANCE = 1

private val PERSON_TILE_WIDTH = 148.dp

/** Avatar, name, pubky and the follow pill, plus the tile's own padding. */
private val PERSON_TILE_HEIGHT = 186.dp

/**
 * Fades the row out over whichever edge still has content behind it.
 *
 * Drawn rather than laid out, so it costs no space and never shifts the chips; and driven by the
 * live scroll position, so the leading fade only appears once there is something to scroll back to.
 */
private fun Modifier.scrollEdgeFade(scrollState: ScrollableState, surface: Color): Modifier =
    this
        .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
        .drawWithContent {
            drawContent()
            val width = EDGE_FADE_WIDTH.toPx()
            if (scrollState.canScrollBackward) {
                drawRect(
                    brush = Brush.horizontalGradient(
                        listOf(surface, Color.Transparent),
                        endX = width,
                    ),
                    size = Size(width, size.height),
                )
            }
            if (scrollState.canScrollForward) {
                drawRect(
                    brush = Brush.horizontalGradient(
                        listOf(Color.Transparent, surface),
                        startX = size.width - width,
                        endX = size.width,
                    ),
                    topLeft = Offset(size.width - width, 0f),
                    size = Size(width, size.height),
                )
            }
        }

private val EDGE_FADE_WIDTH = 24.dp

/**
 * The request offer, where browse has nothing left to show: under a topic nobody has a deck for,
 * or at the foot of the list once there is truly nothing more — whoever scrolled that far has seen
 * everything Discover has. Prefilled with the topic, when there is one.
 */
internal fun LazyListScope.deckRequestItem(
    browse: SectionState<DiscoverDeck>,
    selectedTags: List<Tag>,
    onRequestDeck: (prefill: String) -> Unit,
) {
    val emptyTopic = browse.isEmpty && selectedTags.isNotEmpty()
    val exhausted = !browse.hasMore && browse.items.isNotEmpty() && browse.pageError == null
    if (!emptyTopic && !exhausted) return
    item(key = "browse_request") {
        DeckRequestCallout(
            onRequest = { onRequestDeck(selectedTags.joinToString(" ") { it.value }) },
            modifier = Modifier.testTag("discover_request_deck"),
        )
    }
}
