import SwiftUI
import Shared

/// A post and its replies, three levels deep; deeper replies open a thread of their own.
struct CommunityThreadScreen: View {
    let uri: String
    var navigation = CommunityNavigation()
    var onBack: () -> Void = {}

    @State private var viewModel: CommunityThreadViewModel?
    @State private var uiState: CommunityThreadUiState?
    @State private var previews: [String: DeckLinkPreview] = [:]
    @State private var stateSink: FlowEffectSink?
    @State private var previewSink: FlowEffectSink?
    @State private var effectSink: FlowEffectSink?
    @State private var sheets = CommunitySheets()
    @State private var me = IosDependencies.shared.currentPubky()

    private var content: CommunityThreadUiStateContent? { uiState as? CommunityThreadUiStateContent }

    var body: some View {
        VStack(alignment: .leading, spacing: 0) {
            header
            switch uiState {
            case is CommunityThreadUiStateHidden:
                Spacer()
                BlockedAccountNotice().frame(maxWidth: .infinity)
                Spacer()
            case let failed as CommunityThreadUiStateError:
                Spacer()
                VStack(spacing: 8) {
                    Text(verbatim: ErrorCopy.message(for: failed.reason))
                        .font(.system(size: 14))
                        .foregroundStyle(LoopkyColor.foregroundMuted)
                        .multilineTextAlignment(.center)
                    Button("home_retry") { viewModel?.onRetry() }
                        .font(.system(size: 14, weight: .bold))
                        .foregroundStyle(LoopkyColor.accentPrimary)
                }
                .frame(maxWidth: .infinity)
                .accessibilityIdentifier("community_thread_error")
                Spacer()
            case let loaded as CommunityThreadUiStateContent:
                list(loaded)
            default:
                Spacer()
                ProgressView().tint(LoopkyColor.accentPrimary).frame(maxWidth: .infinity)
                Spacer()
            }
        }
        .loopkyScreenBackground()
        .navigationBarHidden(true)
        .communitySheets(
            sheets,
            topic: nil,
            actions: CommunitySheetActions(
                findPost: { uri in content?.rows.first { $0.post.uriString == uri }?.post },
                onAddTag: { post, raw in viewModel?.onAddTag(post: post, raw: raw) },
                onRemoveTag: { post, label in viewModel?.onToggleTagLabel(post: post, label: label) },
                onDelete: { viewModel?.onDelete(post: $0) },
                onBlocked: { viewModel?.onAuthorBlocked(pubky: $0) }
            )
        )
        // One sheet whose content moves from the picker to the reply preview: a second sheet
        // presented in the update that dismisses the first is dropped.
        .sheet(isPresented: Binding(
            get: { content?.deckPicker != nil || content?.deckAnswer != nil },
            set: { isShown in
                guard !isShown else { return }
                if content?.deckAnswer != nil {
                    viewModel?.onDeckAnswerDismiss()
                } else {
                    viewModel?.onDeckPickerDismiss()
                }
            }
        )) {
            if let prompt = content?.deckAnswer {
                RequestReplySheet(
                    prompt: prompt,
                    onConfirm: { viewModel?.onDeckAnswerConfirm(lead: $0) },
                    onDismiss: { viewModel?.onDeckAnswerDismiss() }
                )
            } else if let picker = content?.deckPicker {
                deckPicker(picker)
            }
        }
        .onAppear { attach() }
        .onDisappear { detach() }
    }

    private var header: some View {
        HStack(spacing: 12) {
            Button(action: onBack) {
                Image(systemName: "chevron.left")
                    .font(.system(size: 17, weight: .semibold))
                    .foregroundStyle(LoopkyColor.foregroundPrimary)
            }
            .accessibilityLabel(Text("community_back"))
            .accessibilityIdentifier("community_thread_back")
            Text("community_thread_title")
                .font(.system(size: 22, weight: .heavy))
                .foregroundStyle(LoopkyColor.foregroundPrimary)
            Spacer()
        }
        .padding(.horizontal, 20)
        .padding(.vertical, 12)
    }

    private func list(_ loaded: CommunityThreadUiStateContent) -> some View {
        let rows = loaded.rows
        return ScrollView {
            LazyVStack(alignment: .leading, spacing: 8) {
                ForEach(Array(rows.enumerated()), id: \.element.post.uriString) { index, row in
                    if index == 0 {
                        CommunityPostCard(
                            post: row.post,
                            isOwn: row.post.authorPubky == me,
                            deckPreviews: previews,
                            actions: actions(for: row.post)
                        )
                        if row.post.isAnswerableRequest && row.post.authorPubky != me {
                            Button { viewModel?.onAnswerWithDeck() } label: {
                                Label("community_answer_with_deck", systemImage: "rectangle.stack")
                                    .font(.system(size: 15, weight: .bold))
                                    .frame(maxWidth: .infinity)
                                    .padding(.vertical, 12)
                                    .overlay(Capsule().stroke(LoopkyColor.accentPrimary, lineWidth: 1.5))
                            }
                            .foregroundStyle(LoopkyColor.accentPrimary)
                            .accessibilityIdentifier("community_answer_with_deck")
                        }
                        if rows.count == 1 {
                            Text("community_no_replies")
                                .font(.system(size: 14))
                                .foregroundStyle(LoopkyColor.foregroundMuted)
                                .frame(maxWidth: .infinity)
                                .padding(.top, 24)
                        }
                    } else {
                        reply(row)
                    }
                }
            }
            .padding(.horizontal, 20)
            .padding(.bottom, 32)
            .contentPane(PaneWidth.reading)
        }
        .refreshable { viewModel?.onRefresh() }
    }

    private func reply(_ row: ThreadRow) -> some View {
        HStack(alignment: .top, spacing: 12) {
            Rectangle()
                .fill(LoopkyColor.borderSubtle)
                .frame(width: 2)
                .padding(.vertical, 4)
            VStack(alignment: .leading, spacing: 4) {
                CommunityPostCard(
                    post: row.post,
                    isOwn: row.post.authorPubky == me,
                    deckPreviews: previews,
                    actions: actions(for: row.post),
                    framed: false
                )
                if row.hasMoreBelow {
                    Button { viewModel?.onOpenSubthread(post: row.post) } label: {
                        Text(verbatim: String.localizedStringWithFormat(
                            NSLocalizedString("community_continue_thread", comment: ""), Int(row.post.replyCount)
                        ))
                        .font(.system(size: 14, weight: .bold))
                    }
                    .foregroundStyle(LoopkyColor.accentPrimary)
                    .accessibilityIdentifier("community_continue_\(row.post.id)")
                }
            }
        }
        .fixedSize(horizontal: false, vertical: true)
        .padding(.leading, CGFloat(row.depth) * 16)
    }

    private func actions(for post: CommunityPost) -> CommunityPostActions {
        CommunityPostActions(
            onOpen: nil,
            onAuthor: { viewModel?.onAuthorClick(pubky: $0) },
            onDeck: { author, id in viewModel?.onDeckClick(authorPubky: author, deckId: id) },
            onDeckShown: { author, id in viewModel?.onDeckLinkShown(authorPubky: author, deckId: id) },
            onToggleTag: { viewModel?.onToggleTagLabel(post: post, label: $0) },
            onTag: { sheets.tag(post) },
            onReply: { sheets.reply(post) },
            onMakeDeck: { viewModel?.onMakeDeck() },
            onEdit: { sheets.edit(post) },
            onDelete: { sheets.delete(post) },
            onReport: { sheets.report(post) }
        )
    }

    private func deckPicker(_ picker: DeckPicker) -> some View {
        NavigationStack {
            Group {
                if picker.isLoading {
                    ProgressView().tint(LoopkyColor.accentPrimary)
                } else if let reason = picker.error {
                    Text(verbatim: ErrorCopy.message(for: reason))
                        .foregroundStyle(LoopkyColor.foregroundMuted)
                } else if picker.decks.isEmpty {
                    Text("community_pick_deck_empty")
                        .foregroundStyle(LoopkyColor.foregroundMuted)
                } else {
                    List(picker.decks, id: \.id) { deck in
                        Button { viewModel?.onDeckPicked(deck: deck) } label: {
                            HStack(spacing: 12) {
                                Text(verbatim: deck.coverEmoji ?? "📚").font(.system(size: 22))
                                VStack(alignment: .leading) {
                                    Text(verbatim: deck.title)
                                        .font(.system(size: 15, weight: .bold))
                                        .foregroundStyle(LoopkyColor.foregroundPrimary)
                                    Text(verbatim: String.localizedStringWithFormat(
                                        NSLocalizedString("card_count", comment: ""), Int(deck.cardCount)
                                    ))
                                    .font(.system(size: 13))
                                    .foregroundStyle(LoopkyColor.foregroundMuted)
                                }
                            }
                        }
                        .accessibilityIdentifier("community_pick_deck_\(deck.id)")
                    }
                }
            }
            .navigationTitle(Text("community_pick_deck_title"))
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) {
                    Button("community_cancel") { viewModel?.onDeckPickerDismiss() }
                }
            }
        }
        .presentationDetents([.medium, .large])
    }

    private func attach() {
        guard viewModel == nil else { return }
        let vm = IosDependencies.shared.communityThreadViewModel(uri: uri)
        viewModel = vm
        me = IosDependencies.shared.currentPubky()
        stateSink = FlowEffectSink(vm.state) { uiState = $0 as? CommunityThreadUiState }
        previewSink = FlowEffectSink(vm.deckPreviews) { previews = ($0 as? [String: DeckLinkPreview]) ?? [:] }
        var nav = navigation
        nav.leave = onBack
        effectSink = FlowEffectSink(vm.effects) { [sheets] in handleCommunityEffect($0, sheets: sheets, navigation: nav) }
    }

    private func detach() {
        viewModel?.release()
        viewModel = nil
        stateSink = nil
        previewSink = nil
        effectSink = nil
    }
}
