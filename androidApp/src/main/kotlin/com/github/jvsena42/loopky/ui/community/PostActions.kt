package com.github.jvsena42.loopky.ui.community

import com.github.jvsena42.loopky.domain.model.CommunityPost
import com.github.jvsena42.loopky.domain.model.Tag

/** Everything a post can do, so the feed and a thread hand the card one object. */
data class PostActions(
    val onOpen: ((CommunityPost) -> Unit)? = null,
    val onAuthor: (String) -> Unit = {},
    val onDeck: (author: String, deckId: String) -> Unit = { _, _ -> },
    val onDeckShown: (author: String, deckId: String) -> Unit = { _, _ -> },
    val onToggleTag: (CommunityPost, Tag) -> Unit = { _, _ -> },
    val onAddTag: (CommunityPost) -> Unit = {},
    val onReply: ((CommunityPost) -> Unit)? = null,
    val onMakeDeck: (CommunityPost) -> Unit = {},
    val onEdit: (CommunityPost) -> Unit = {},
    val onDelete: (CommunityPost) -> Unit = {},
    val onReport: (CommunityPost) -> Unit = {},
)
