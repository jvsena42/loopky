import SwiftUI
import Shared

/// Decks offered to someone with nothing to study, most-followed first. The tile's caption carries
/// the follower count rather than the author: to a reader who follows nobody, a stranger's name
/// says less than how many people chose the deck.
struct RecommendedDecksSection: View {
    let decks: [RecommendedDeckData]
    let isLoading: Bool
    let columns: Int
    let onOpenDeck: (String, String) -> Void

    var body: some View {
        VStack(alignment: .leading, spacing: 12) {
            Text("home_recommended_title")
                .font(.system(size: 18, weight: .heavy))
                .foregroundColor(LoopkyColor.foregroundPrimary)
            if isLoading && decks.isEmpty {
                ProgressView()
                    .tint(LoopkyColor.accentPrimary)
                    .frame(maxWidth: .infinity)
                    .padding(.vertical, 24)
            }
            LazyVGrid(
                columns: Array(repeating: GridItem(.flexible(), spacing: 14), count: columns),
                alignment: .leading,
                spacing: 14
            ) {
                ForEach(decks) { deck in
                    DeckTileView(
                        title: deck.title,
                        cardCount: deck.cardCount,
                        coverEmoji: deck.coverEmoji,
                        authorLabel: followersLabel(deck.followerCount),
                        coverImage: deck.coverImage,
                        authorPubky: deck.authorPubky,
                        deckId: deck.deckId,
                        onTap: { onOpenDeck(deck.deckId, deck.authorPubky) }
                    )
                    .accessibilityIdentifier("home_recommended_deck_\(deck.deckId)")
                }
            }
        }
        .accessibilityIdentifier("home_recommended")
    }

    private func followersLabel(_ count: Int) -> String {
        guard count > 0 else { return "" }
        return String.localizedStringWithFormat(
            NSLocalizedString("home_recommended_followers", comment: ""),
            count
        )
    }
}
