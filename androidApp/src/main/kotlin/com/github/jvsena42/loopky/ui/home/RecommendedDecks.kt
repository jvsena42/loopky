package com.github.jvsena42.loopky.ui.home

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.github.jvsena42.loopky.R
import com.github.jvsena42.loopky.presentation.home.RecommendedDeckSummary
import com.github.jvsena42.loopky.ui.components.DeckTile
import com.github.jvsena42.loopky.ui.theme.LoopkyTheme

/**
 * Decks offered to someone with nothing to study, most-followed first. The tile's caption slot
 * carries the follower count rather than the author: to a reader who follows nobody, a stranger's
 * name says less than how many people chose the deck.
 */
@Composable
fun RecommendedDecksSection(
    decks: List<RecommendedDeckSummary>,
    isLoading: Boolean,
    columns: Int,
    onDeckClick: (deckId: String, authorPubky: String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = LoopkyTheme.colors
    Column(
        modifier = modifier.testTag("home_recommended"),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(
            text = stringResource(R.string.home_recommended_title),
            color = colors.foregroundPrimary,
            fontSize = 18.sp,
            fontWeight = FontWeight.ExtraBold,
        )
        if (isLoading && decks.isEmpty()) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 24.dp),
                contentAlignment = Alignment.Center,
            ) {
                CircularProgressIndicator(
                    color = colors.accentPrimary,
                    strokeWidth = 3.dp,
                    modifier = Modifier.size(28.dp),
                )
            }
        }
        decks.chunked(columns).forEach { row ->
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                row.forEach { deck ->
                    DeckTile(
                        deckId = deck.id,
                        authorPubky = deck.authorPubky,
                        title = deck.title,
                        cardCount = deck.cardCount,
                        coverEmoji = deck.coverEmoji,
                        coverImage = deck.coverImage,
                        authorLabel = if (deck.followerCount > 0) {
                            pluralStringResource(
                                R.plurals.home_recommended_followers,
                                deck.followerCount,
                                deck.followerCount,
                            )
                        } else {
                            ""
                        },
                        onClick = { onDeckClick(deck.id, deck.authorPubky) },
                        modifier = Modifier
                            .weight(1f)
                            .testTag("home_recommended_deck_${deck.id}"),
                    )
                }
                repeat(columns - row.size) { Spacer(modifier = Modifier.weight(1f)) }
            }
        }
    }
}

@Preview
@Composable
private fun RecommendedDecksSectionPreview() {
    LoopkyTheme {
        RecommendedDecksSection(
            decks = listOf(
                RecommendedDeckSummary("1", "Inglês básico", "a1", 120, 14, "🇬🇧"),
                RecommendedDeckSummary("2", "Verbos irregulares", "b2", 80, 3, "V"),
                RecommendedDeckSummary("3", "Capitais do mundo", "c3", 195, 0, "🌍"),
            ),
            isLoading = false,
            columns = 2,
            onDeckClick = { _, _ -> },
            modifier = Modifier
                .background(LoopkyTheme.colors.surfacePrimary)
                .padding(20.dp),
        )
    }
}
