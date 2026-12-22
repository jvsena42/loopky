import Shared
import StoreKit
import SwiftUI

/// VM-driven wrapper around the presentational `HomeView`.
///
/// Tab-root screens are created/disposed on every appear/disappear (mirrors the Android
/// pager, which recreates the VM when a page leaves composition), so the VM lives in
/// `@State` and is rebuilt in `onAppear` rather than `init`.
struct HomeScreen: View {
    var onOpenDeck: (String, String?) -> Void = { _, _ in }
    var createDeck = CreateDeckNavigation()
    var onDiscover: () -> Void = {}
    var onStartStudy: () -> Void = {}
    var onSignedOut: () -> Void = {}
    var onSeeAllDecks: () -> Void = {}
    var onOpenRecap: (Int) -> Void = { _ in }

    @Environment(\.requestReview) private var requestReview
    @State private var viewModel: HomeViewModel?
    @State private var uiState: HomeUiState?
    @State private var stateSink: FlowEffectSink?
    @State private var effectSink: FlowEffectSink?
    @State private var isCreatingDeck = false

    var body: some View {
        HomeView(
            greetingName: greetingName,
            state: viewState,
            onCreate: { isCreatingDeck = true },
            onDiscover: { viewModel?.onDiscoverClick() },
            onStartStudy: { viewModel?.onStartStudyClick() },
            onOpenDeck: { viewModel?.onDeckClick(deckId: $0) },
            onSeeAllDecks: { viewModel?.onSeeAllDecksClick() },
            onOpenRecommendedDeck: { viewModel?.onRecommendedDeckClick(deckId: $0, authorPubky: $1) },
            recapYear: uiState?.recapYear?.intValue,
            onOpenRecap: { viewModel?.onRecapClick() },
            onDismissRecap: { viewModel?.onRecapDismiss() }
        )
        .createDeckSheet(isPresented: $isCreatingDeck, navigation: createDeck)
        // A sheet does not make Home disappear, so the pending rating ask is told about it here. The
        // next visit asks instead: closing this sheet may open another sheet or screen.
        .onChange(of: isCreatingDeck) { _, isOpen in
            if isOpen { viewModel?.onHidden() }
        }
        .onAppear { attach() }
        .onDisappear { detach() }
    }

    /// The state carries who the user is; naming them is this layer's job.
    private var greetingName: String {
        let identity: PubkyIdentity?
        switch uiState {
        case let empty as HomeUiStateEmpty: identity = empty.identity
        case let content as HomeUiStateContent: identity = content.identity
        case let error as HomeUiStateError: identity = error.identity
        default: identity = nil
        }
        guard let identity else { return NSLocalizedString("identity_unknown_person", comment: "") }
        return IdentityData(identity).label
    }

    private var viewState: HomeViewState {
        switch uiState {
        case let empty as HomeUiStateEmpty:
            return .empty(HomeEmptyData(
                recommendations: empty.recommendations.map { deck in
                    RecommendedDeckData(
                        deckId: deck.id,
                        title: deck.title,
                        cardCount: Int(deck.cardCount),
                        followerCount: Int(deck.followerCount),
                        coverEmoji: deck.coverEmoji,
                        coverImage: deck.coverImage,
                        authorPubky: deck.authorPubky
                    )
                }
            ))
        case let content as HomeUiStateContent:
            return .content(HomeContentData(
                // `studyTarget`, not `dueToday`: today's intent is everything overdue plus
                // whatever room the new-cards goal has left. Showing the bare due count put
                // "0 cards to review" above Start studying while an unseen card was waiting.
                dueToday: Int(content.studyTarget),
                newToday: Int(content.newToday),
                newCardsToday: Int(content.newCardsToday),
                newCardsGoal: Int(content.newCardsGoal),
                goalReached: content.goalReached,
                nextDueAtMillis: content.nextDueAtMillis?.int64Value,
                decks: content.decks.map { deck in
                    HomeDeckSummary(
                        id: deck.id,
                        title: deck.title,
                        cardCount: Int(deck.cardCount),
                        dueCount: Int(deck.dueCount),
                        newCount: Int(deck.newCount),
                        countsKnown: content.countsKnown && deck.countsKnown,
                        coverEmoji: deck.coverEmoji,
                        coverImage: deck.coverImage,
                        authorPubky: deck.authorPubky
                    )
                },
                countsKnown: content.countsKnown
            ))
        case let error as HomeUiStateError:
            return .error(ErrorCopy.message(for: error.reason))
        default:
            return .loading
        }
    }

    private func attach() {
        guard viewModel == nil else { return }
        let vm = IosDependencies.shared.homeViewModel()
        viewModel = vm
        stateSink = FlowEffectSink(vm.state) { uiState = $0 as? HomeUiState }
        guard effectSink == nil else { return }
        effectSink = FlowEffectSink(vm.effects) { effect in
            switch effect {
            case is HomeEffectNavigateDiscover:
                onDiscover()
            case is HomeEffectNavigateStartStudy:
                onStartStudy()
            case let navigate as HomeEffectNavigateDeck:
                onOpenDeck(navigate.deckId, navigate.authorPubky)
            case is HomeEffectNavigateToOnboarding:
                onSignedOut()
            case is HomeEffectNavigateAllDecks:
                onSeeAllDecks()
            case let recap as HomeEffectNavigateRecap:
                onOpenRecap(Int(recap.year))
            case is HomeEffectRequestStoreRating:
                requestReview.callIfActive { vm.onStoreRatingAsked() }
            default:
                break
            }
        }
        // `detach` releases the ViewModel, which calls the pending ask off.
        vm.onShown()
    }

    private func detach() {
        viewModel?.release()
        viewModel = nil
        stateSink = nil
        effectSink = nil
    }
}
