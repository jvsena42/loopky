import SwiftUI
import Shared

/// VM-driven wrapper around the presentational `DecksView`.
struct DecksScreen: View {
    var onDeckTap: (String) -> Void = { _ in }
    var createDeck = CreateDeckNavigation()
    var onCreateDeckTap: () -> Void = {}

    @State private var viewModel: DecksLibraryViewModel?
    @State private var uiState: DecksLibraryUiState?
    @State private var stateSink: FlowEffectSink?
    @State private var effectSink: FlowEffectSink?
    @State private var isCreatingDeck = false

    var body: some View {
        DecksView(
            state: viewState,
            onDeckTap: { viewModel?.onDeckClick(deckId: $0) },
            onCreateTap: { isCreatingDeck = true },
            onCreateDeckTap: { viewModel?.onCreateDeckClick() },
            query: content?.query ?? "",
            onQueryChanged: { viewModel?.onQueryChanged(query: $0) },
            sort: content?.sort ?? .recent,
            onSortChanged: { viewModel?.onSortChanged(sort: $0) }
        )
        // Paste goes through `onImportClick` so the draft is reset first; the rest navigate directly.
        .createDeckSheet(
            isPresented: $isCreatingDeck,
            navigation: CreateDeckNavigation(
                onAskAi: createDeck.onAskAi,
                onImportFile: createDeck.onImportFile,
                onPaste: { viewModel?.onImportClick() }
            )
        )
        .onAppear { attach() }
        .onDisappear { detach() }
    }

    private var content: DecksLibraryUiStateContent? {
        uiState as? DecksLibraryUiStateContent
    }

    private var viewState: DecksViewState {
        switch uiState {
        case is DecksLibraryUiStateEmpty:
            return .empty
        case let content as DecksLibraryUiStateContent:
            return .content(
                count: Int(content.deckCount),
                // `visibleDecks`, not `decks`: the shared state does the filtering and sorting,
                // and mapping the raw list ignored both.
                decks: content.visibleDecks.map { deck in
                    DeckTileData(
                        id: deck.id,
                        title: deck.title,
                        cardCount: Int(deck.cardCount),
                        coverEmoji: deck.coverEmoji,
                        authorLabel: IdentityData(deck.author).label,
                        isOwned: deck.isOwned,
                        coverImage: deck.coverImage,
                        authorPubky: deck.author.pubky
                    )
                }
            )
        case let error as DecksLibraryUiStateError:
            return .error(ErrorCopy.message(for: error.reason))
        default:
            return .loading
        }
    }

    private func attach() {
        guard viewModel == nil else { return }
        let vm = IosDependencies.shared.decksLibraryViewModel()
        viewModel = vm
        stateSink = FlowEffectSink(vm.state) { uiState = $0 as? DecksLibraryUiState }
        guard effectSink == nil else { return }
        effectSink = FlowEffectSink(vm.effects) { effect in
            switch effect {
            case let detail as DecksLibraryEffectNavigateDeckDetail:
                onDeckTap(detail.deckId)
            case is DecksLibraryEffectNavigateImport:
                createDeck.onPaste()
            case is DecksLibraryEffectNavigateCreateDeck:
                onCreateDeckTap()
            default:
                break
            }
        }
    }

    private func detach() {
        viewModel?.release()
        viewModel = nil
        stateSink = nil
        effectSink = nil
    }
}
