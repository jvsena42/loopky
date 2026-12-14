package com.github.jvsena42.loopky.ui.community

import android.text.format.DateUtils
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Reply
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Sell
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTagsAsResourceId
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withLink
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import com.github.jvsena42.loopky.R
import com.github.jvsena42.loopky.domain.model.CommunityPost
import com.github.jvsena42.loopky.domain.model.CommunityPostKind
import com.github.jvsena42.loopky.domain.model.PostTag
import com.github.jvsena42.loopky.domain.model.PubkyIdentity
import com.github.jvsena42.loopky.domain.model.PubkyUri
import com.github.jvsena42.loopky.domain.model.Tag
import com.github.jvsena42.loopky.presentation.community.CommunityText
import com.github.jvsena42.loopky.presentation.community.DeckLinkPreview
import com.github.jvsena42.loopky.presentation.community.PostSegment
import com.github.jvsena42.loopky.presentation.community.RecapLinkPreview
import com.github.jvsena42.loopky.presentation.community.deckLinkKey
import com.github.jvsena42.loopky.ui.components.PubkyAvatar
import com.github.jvsena42.loopky.ui.components.YouBadge
import com.github.jvsena42.loopky.ui.theme.LoopkyTheme
import com.github.jvsena42.loopky.ui.util.label
import com.github.jvsena42.loopky.ui.util.openUrl

/**
 * One post: its author and time, a badge for a request or an announcement, the text with deck
 * links drawn as cards, the labels on it, and what the reader can do. [isOwn] swaps Report for
 * Edit and Delete.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun PostCard(
    post: CommunityPost,
    isOwn: Boolean,
    deckPreviews: Map<String, DeckLinkPreview>,
    actions: PostActions,
    modifier: Modifier = Modifier,
    /** In a thread the root is not a link to itself, and replies sit flatter than feed cards. */
    framed: Boolean = true,
) {
    val colors = LoopkyTheme.colors
    val shape = RoundedCornerShape(20.dp)
    val open = actions.onOpen
    Column(
        modifier = modifier
            .fillMaxWidth()
            .testTag("community_post_${post.id}")
            .then(
                if (framed) {
                    Modifier
                        .clip(shape)
                        .background(colors.surfaceCard)
                        .border(1.dp, colors.borderSubtle, shape)
                } else {
                    Modifier
                },
            )
            .then(if (open != null) Modifier.clickable(role = Role.Button) { open(post) } else Modifier)
            .padding(if (framed) 16.dp else 4.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        PostHeader(post = post, isOwn = isOwn, onAuthor = actions.onAuthor)
        KindBadge(post.kind)
        if (post.isDeleted) {
            Text(
                text = stringResource(R.string.community_deleted_placeholder),
                color = colors.foregroundMuted,
                fontSize = 14.sp,
            )
            return@Column
        }
        PostText(post.content, onAuthor = actions.onAuthor, onDeck = actions.onDeck)
        val deckLinks = remember(post.content) { CommunityText.deckLinks(post.content) }
        deckLinks.forEach { link ->
            val key = deckLinkKey(link.authorPubky, link.deckId)
            LaunchedEffect(key) { actions.onDeckShown(link.authorPubky, link.deckId) }
            DeckLinkCard(
                preview = deckPreviews[key] ?: DeckLinkPreview.Loading,
                onClick = { actions.onDeck(link.authorPubky, link.deckId) },
            )
        }
        val context = LocalContext.current
        val recapLinks = remember(post.content) { CommunityText.recapLinks(post.content) }
        recapLinks.forEach { link ->
            RecapLinkCard(link, onClick = { context.openUrl(link.url) })
        }
        if (post.tags.isNotEmpty()) {
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                post.tags.forEach { tag -> PostTagChip(tag, onClick = { actions.onToggleTag(post, tag.tag) }) }
            }
        }
        // Answering is for someone else's request: a reply to your own would be talking to yourself.
        if (post.isAnswerableRequest && !isOwn) {
            TextButton(
                onClick = { actions.onMakeDeck(post) },
                modifier = Modifier.testTag("community_make_deck_${post.id}"),
            ) {
                Text(
                    text = stringResource(R.string.community_make_deck),
                    color = colors.accentPrimary,
                    fontWeight = FontWeight.Bold,
                )
            }
        }
        PostActionRow(post = post, isOwn = isOwn, actions = actions)
    }
}

@Composable
private fun PostHeader(post: CommunityPost, isOwn: Boolean, onAuthor: (String) -> Unit) {
    val colors = LoopkyTheme.colors
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .clip(RoundedCornerShape(12.dp))
            .clickable(role = Role.Button) { onAuthor(post.authorPubky) }
            .testTag("community_author_${post.id}"),
    ) {
        PubkyAvatar(identity = post.author, size = 32.dp)
        Spacer(Modifier.width(10.dp))
        Text(
            text = post.author.label(),
            color = colors.foregroundPrimary,
            fontSize = 14.sp,
            fontWeight = FontWeight.Bold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f, fill = false),
        )
        if (isOwn) {
            Spacer(Modifier.width(6.dp))
            YouBadge()
        }
        Spacer(Modifier.width(8.dp))
        val now = System.currentTimeMillis()
        Text(
            // Under a minute, DateUtils says "0 min. ago".
            text = if (now - post.indexedAt < DateUtils.MINUTE_IN_MILLIS) {
                stringResource(R.string.community_time_now)
            } else {
                DateUtils.getRelativeTimeSpanString(
                    post.indexedAt,
                    now,
                    DateUtils.MINUTE_IN_MILLIS,
                    DateUtils.FORMAT_ABBREV_RELATIVE,
                ).toString()
            },
            color = colors.foregroundMuted,
            fontSize = 12.sp,
            maxLines = 1,
        )
    }
}

@Composable
private fun KindBadge(kind: CommunityPostKind) {
    val label = when (kind) {
        CommunityPostKind.DeckRequest -> R.string.community_badge_request
        CommunityPostKind.DeckAnnouncement -> R.string.community_badge_announcement
        CommunityPostKind.Discussion -> return
    }
    val colors = LoopkyTheme.colors
    Text(
        text = stringResource(label),
        color = colors.accentSecondary,
        fontSize = 11.sp,
        fontWeight = FontWeight.Bold,
        modifier = Modifier
            .clip(RoundedCornerShape(50))
            .background(colors.accentSecondarySoft)
            .padding(horizontal = 10.dp, vertical = 4.dp),
    )
}

/** The text with mentions and deck links opening in the app and web links in the browser. */
@Composable
private fun PostText(content: String, onAuthor: (String) -> Unit, onDeck: (String, String) -> Unit) {
    val colors = LoopkyTheme.colors
    val context = LocalContext.current
    val linkStyle = TextLinkStyles(SpanStyle(color = colors.accentPrimary, fontWeight = FontWeight.SemiBold))
    val text: AnnotatedString = remember(content, colors) {
        buildAnnotatedString {
            CommunityText.segments(content).forEach { segment ->
                when (segment) {
                    is PostSegment.Plain -> append(segment.text)
                    is PostSegment.WebLink -> withLink(
                        LinkAnnotation.Clickable("web", linkStyle) { context.openUrl(segment.url) },
                    ) { append(segment.url) }
                    is PostSegment.DeckLink -> withLink(
                        LinkAnnotation.Clickable("deck", linkStyle) { onDeck(segment.authorPubky, segment.deckId) },
                    ) { append(segment.text) }
                    is PostSegment.Mention -> withLink(
                        LinkAnnotation.Clickable("mention", linkStyle) { onAuthor(segment.pubky) },
                    ) { append(segment.text) }
                }
            }
        }
    }
    Text(
        text = text,
        color = colors.foregroundPrimary,
        fontSize = 15.sp,
        lineHeight = 22.sp,
    )
}

@Composable
private fun DeckLinkCard(preview: DeckLinkPreview, onClick: () -> Unit) {
    val colors = LoopkyTheme.colors
    val shape = RoundedCornerShape(16.dp)
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(colors.surfacePrimary)
            .clickable(enabled = preview != DeckLinkPreview.Deleted, role = Role.Button, onClick = onClick)
            .testTag("community_deck_card")
            .padding(12.dp),
    ) {
        val ready = preview as? DeckLinkPreview.Ready
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .size(44.dp)
                .clip(RoundedCornerShape(12.dp))
                .background(colors.accentPrimarySoft),
        ) {
            Text(text = ready?.coverEmoji?.takeIf { it.isNotBlank() } ?: "📚", fontSize = 22.sp)
        }
        Spacer(Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = when (preview) {
                    is DeckLinkPreview.Ready -> preview.title
                    DeckLinkPreview.Deleted -> stringResource(R.string.community_deck_card_deleted)
                    else -> stringResource(R.string.community_deck_card_untitled)
                },
                color = if (preview == DeckLinkPreview.Deleted) colors.foregroundMuted else colors.foregroundPrimary,
                fontWeight = FontWeight.Bold,
                fontSize = 14.sp,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            if (preview != DeckLinkPreview.Deleted) {
                Text(
                    text = ready?.let { pluralStringResource(R.plurals.card_count, it.cardCount, it.cardCount) }
                        ?: stringResource(R.string.community_deck_card_open),
                    color = colors.foregroundMuted,
                    fontSize = 12.sp,
                )
            }
        }
    }
}

/** A recap link as its page's preview: the picture, the year, and where it opens. */
@Composable
private fun RecapLinkCard(link: RecapLinkPreview, onClick: () -> Unit) {
    val colors = LoopkyTheme.colors
    val shape = RoundedCornerShape(16.dp)
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(colors.surfacePrimary)
            .clickable(role = Role.Button, onClick = onClick)
            .testTag("community_recap_card"),
    ) {
        AsyncImage(
            model = link.imageUrl,
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(link.imageAspectRatio)
                .background(colors.accentPrimarySoft),
        )
        Column(modifier = Modifier.padding(12.dp)) {
            Text(
                text = stringResource(R.string.community_recap_card_title, link.year.toString()),
                color = colors.foregroundPrimary,
                fontWeight = FontWeight.Bold,
                fontSize = 14.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = stringResource(R.string.community_recap_card_open),
                color = colors.foregroundMuted,
                fontSize = 12.sp,
            )
        }
    }
}

@Composable
private fun PostTagChip(tag: PostTag, onClick: () -> Unit) {
    val colors = LoopkyTheme.colors
    FilterChip(
        selected = tag.mine,
        onClick = onClick,
        label = { Text(stringResource(R.string.community_tag_count, tag.tag.value, tag.count)) },
        colors = FilterChipDefaults.filterChipColors(
            containerColor = colors.accentSecondarySoft,
            labelColor = colors.accentSecondary,
            selectedContainerColor = colors.accentSecondary,
            selectedLabelColor = colors.foregroundOnAccent,
        ),
        border = null,
        modifier = Modifier.testTag("community_tag_${tag.tag.value}"),
    )
}

@Composable
private fun PostActionRow(post: CommunityPost, isOwn: Boolean, actions: PostActions) {
    val colors = LoopkyTheme.colors
    var menu by remember { mutableStateOf(false) }
    Row(verticalAlignment = Alignment.CenterVertically) {
        val reply = actions.onReply
        if (reply != null) {
            TextButton(onClick = { reply(post) }, modifier = Modifier.testTag("community_reply_${post.id}")) {
                Icon(Icons.AutoMirrored.Rounded.Reply, contentDescription = null, tint = colors.foregroundMuted)
                Spacer(Modifier.width(6.dp))
                Text(
                    text = if (post.replyCount > 0) {
                        pluralStringResource(R.plurals.community_reply_count, post.replyCount, post.replyCount)
                    } else {
                        stringResource(R.string.community_reply)
                    },
                    color = colors.foregroundSecondary,
                )
            }
        } else if (post.replyCount > 0) {
            Text(
                text = pluralStringResource(R.plurals.community_reply_count, post.replyCount, post.replyCount),
                color = colors.foregroundSecondary,
                fontSize = 13.sp,
                modifier = Modifier.padding(horizontal = 12.dp),
            )
        }
        Spacer(Modifier.weight(1f))
        IconButton(onClick = { actions.onAddTag(post) }, modifier = Modifier.testTag("community_add_tag_${post.id}")) {
            Icon(
                Icons.Rounded.Sell,
                contentDescription = stringResource(R.string.community_add_tag),
                tint = colors.foregroundMuted,
            )
        }
        Box {
            IconButton(onClick = { menu = true }, modifier = Modifier.testTag("community_more_${post.id}")) {
                Icon(
                    Icons.Rounded.MoreVert,
                    contentDescription = stringResource(R.string.community_more),
                    tint = colors.foregroundMuted,
                )
            }
            DropdownMenu(
                expanded = menu,
                onDismissRequest = { menu = false },
                // A popup is its own window, so the root's testTagsAsResourceId does not reach it.
                modifier = Modifier.semantics { testTagsAsResourceId = true },
            ) {
                if (isOwn) {
                    if (post.kind != CommunityPostKind.DeckAnnouncement) {
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.community_edit)) },
                            onClick = {
                                menu = false
                                actions.onEdit(post)
                            },
                            modifier = Modifier.testTag("community_edit"),
                        )
                    }
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.community_delete), color = colors.danger) },
                        onClick = {
                            menu = false
                            actions.onDelete(post)
                        },
                        modifier = Modifier.testTag("community_delete"),
                    )
                } else {
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.community_report)) },
                        onClick = {
                            menu = false
                            actions.onReport(post)
                        },
                        modifier = Modifier.testTag("community_report"),
                    )
                }
            }
        }
    }
}

@Preview
@Composable
private fun PostCardPreview() {
    LoopkyTheme {
        Box(Modifier.background(LoopkyTheme.colors.surfacePrimary).padding(16.dp)) {
            PostCard(
                post = CommunityPost(
                    uri = PubkyUri("pubky://ada/pub/pubky.app/posts/0034A"),
                    id = "0034A",
                    author = PubkyIdentity("ada", "Ada", null, null),
                    content = "I'd love a Loopky deck about:\n\nJapanese hiragana",
                    indexedAt = System.currentTimeMillis() - 3_600_000,
                    kind = CommunityPostKind.DeckRequest,
                    parentUri = null,
                    tags = listOf(PostTag(Tag("japanese"), 3, true)),
                    replyCount = 2,
                    isDeleted = false,
                    inCommunity = true,
                ),
                isOwn = false,
                deckPreviews = emptyMap(),
                actions = PostActions(onReply = {}),
            )
        }
    }
}
