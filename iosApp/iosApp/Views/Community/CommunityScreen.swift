import SwiftUI
import Shared

/// Where the Community tab and a thread send the reader.
struct CommunityNavigation {
    var openThread: (String) -> Void = { _ in }
    var openProfile: (String) -> Void = { _ in }
    var openDeck: (_ deckId: String, _ authorPubky: String) -> Void = { _, _ in }
    var makeDeck: (_ request: String) -> Void = { _ in }
    var leave: () -> Void = {}
}

/// The Community tab: pubky.app posts their authors labelled for Loopky, filtered by All, Friends
/// or Me and narrowed by topic.
struct CommunityScreen: View {
    var navigation = CommunityNavigation()

    @State private var viewModel: CommunityFeedViewModel?
    @State private var uiState: CommunityFeedUiState?
    @State private var previews: [String: DeckLinkPreview] = [:]
    @State private var stateSink: FlowEffectSink?
    @State private var previewSink: FlowEffectSink?
    @State private var effectSink: FlowEffectSink?
    @State private var sheets = CommunitySheets()
    @State private var me = IosDependencies.shared.currentPubky()

    var body: some View {
        ZStack(alignment: .bottomTrailing) {
            ScrollView {
                LazyVStack(alignment: .leading, spacing: 12) {
                    Text("community_title")
                        .font(.system(size: 30, weight: .heavy))
                        .foregroundStyle(LoopkyColor.foregroundPrimary)
                        .padding(.top, 8)
                    filterPicker
                    topicRow
                    feedBody
                }
                .padding(.horizontal, 20)
                .padding(.bottom, 96)
                .contentPane(PaneWidth.reading)
            }
            .refreshable { viewModel?.onRefresh() }

            Button { sheets.composer = ComposerRequest(mode: ComposerModeNewPost.shared) } label: {
                Label("community_new_post", systemImage: "square.and.pencil")
                    .font(.system(size: 16, weight: .bold))
                    .foregroundStyle(LoopkyColor.foregroundOnAccent)
                    .padding(.horizontal, 20)
                    .padding(.vertical, 14)
                    .background(Capsule().fill(LoopkyColor.accentPrimary))
                    .shadow(color: .black.opacity(0.15), radius: 8, y: 4)
            }
            .padding(20)
            .accessibilityIdentifier("community_new_post")
        }
        .loopkyScreenBackground()
        .communitySheets(
            sheets,
            topic: uiState?.topic.map { KotlinInterop.tagLabel($0) },
            actions: CommunitySheetActions(
                findPost: { uri in uiState?.posts.first { $0.uriString == uri } },
                onAddTag: { post, raw in viewModel?.onAddTag(post: post, raw: raw) },
                onRemoveTag: { post, label in viewModel?.onToggleTagLabel(post: post, label: label) },
                onDelete: { viewModel?.onDelete(post: $0) },
                onBlocked: { viewModel?.onAuthorBlocked(pubky: $0) }
            )
        )
        .onAppear { attach() }
        .onDisappear { detach() }
    }

    private var filterPicker: some View {
        Picker(selection: Binding(
            get: { uiState?.filter ?? .all },
            set: { viewModel?.onFilterSelected(filter: $0) }
        )) {
            Text("community_filter_all").tag(CommunityFilter.all)
            Text("community_filter_friends").tag(CommunityFilter.friends)
            Text("community_filter_me").tag(CommunityFilter.me)
        } label: {
            EmptyView()
        }
        .pickerStyle(.segmented)
        .accessibilityIdentifier("community_filter")
    }

    private var topicRow: some View {
        let selected = uiState?.topic.map { KotlinInterop.tagLabel($0) }
        let topics = (uiState?.topics ?? []).map { KotlinInterop.tagLabel($0) }
        return ScrollView(.horizontal, showsIndicators: false) {
            HStack(spacing: 8) {
                ForEach(topics, id: \.self) { label in
                    TagChipView(
                        tag: label,
                        onTap: { viewModel?.onTopicLabelSelected(label: label) },
                        isSelected: label == selected
                    )
                }
            }
        }
    }

    @ViewBuilder
    private var feedBody: some View {
        if let state = uiState {
            if state.isLoading && state.posts.isEmpty {
                ProgressView().tint(LoopkyColor.accentPrimary).frame(maxWidth: .infinity).padding(.top, 48)
            } else if let reason = state.error, state.posts.isEmpty {
                retry(message: ErrorCopy.message(for: reason)) { viewModel?.onRetry() }
            } else if state.isEmpty {
                Text(verbatim: emptyText(state))
                    .font(.system(size: 15))
                    .foregroundStyle(LoopkyColor.foregroundMuted)
                    .multilineTextAlignment(.center)
                    .frame(maxWidth: .infinity)
                    .padding(.top, 48)
                    .accessibilityIdentifier("community_empty")
            } else {
                ForEach(state.posts, id: \.uriString) { post in
                    CommunityPostCard(
                        post: post,
                        isOwn: post.authorPubky == me,
                        deckPreviews: previews,
                        actions: actions(for: post)
                    )
                }
                if state.loadMoreFailed {
                    Button("community_load_more_retry") { viewModel?.onLoadMore() }
                        .font(.system(size: 14, weight: .bold))
                        .foregroundStyle(LoopkyColor.accentPrimary)
                        .frame(maxWidth: .infinity)
                } else if state.nextCursor != nil {
                    LoadMoreFooter(isLoading: state.isLoadingMore, onLoadMore: { viewModel?.onLoadMore() })
                }
            }
        }
    }

    private func actions(for post: CommunityPost) -> CommunityPostActions {
        CommunityPostActions(
            onOpen: { viewModel?.onPostClick(post: post) },
            onAuthor: { viewModel?.onAuthorClick(pubky: $0) },
            onDeck: { author, id in viewModel?.onDeckClick(authorPubky: author, deckId: id) },
            onDeckShown: { author, id in viewModel?.onDeckLinkShown(authorPubky: author, deckId: id) },
            onToggleTag: { viewModel?.onToggleTagLabel(post: post, label: $0) },
            onTag: { sheets.tag(post) },
            onReply: { sheets.reply(post) },
            onMakeDeck: { viewModel?.onMakeDeck(post: post) },
            onEdit: { sheets.edit(post) },
            onDelete: { sheets.delete(post) },
            onReport: { sheets.report(post) }
        )
    }

    private func emptyText(_ state: CommunityFeedUiState) -> String {
        if let topic = state.topic {
            return String(format: NSLocalizedString("community_empty_topic", comment: ""), KotlinInterop.tagLabel(topic))
        }
        switch state.filter {
        case .friends: return NSLocalizedString("community_empty_friends", comment: "")
        case .me: return NSLocalizedString("community_empty_me", comment: "")
        default: return NSLocalizedString("community_empty_all", comment: "")
        }
    }

    private func retry(message: String, action: @escaping () -> Void) -> some View {
        VStack(spacing: 8) {
            Text(verbatim: message)
                .font(.system(size: 14))
                .foregroundStyle(LoopkyColor.foregroundMuted)
                .multilineTextAlignment(.center)
            Button("home_retry", action: action)
                .font(.system(size: 14, weight: .bold))
                .foregroundStyle(LoopkyColor.accentPrimary)
        }
        .frame(maxWidth: .infinity)
        .padding(.top, 48)
        .accessibilityIdentifier("community_error")
    }

    private func attach() {
        guard viewModel == nil else { return }
        let vm = IosDependencies.shared.communityFeedViewModel()
        viewModel = vm
        me = IosDependencies.shared.currentPubky()
        stateSink = FlowEffectSink(vm.state) { uiState = $0 as? CommunityFeedUiState }
        previewSink = FlowEffectSink(vm.deckPreviews) { previews = ($0 as? [String: DeckLinkPreview]) ?? [:] }
        effectSink = FlowEffectSink(vm.effects) { handleCommunityEffect($0, sheets: sheets, navigation: navigation) }
        vm.onStart()
    }

    private func detach() {
        viewModel?.release()
        viewModel = nil
        stateSink = nil
        previewSink = nil
        effectSink = nil
    }
}

/// The effects the feed and a thread share.
@MainActor
func handleCommunityEffect(_ effect: Any?, sheets: CommunitySheets, navigation: CommunityNavigation) {
    switch effect {
    case let open as CommunityEffectOpenThread:
        IosDependencies.shared.communityEffectUri(effect: open).map(navigation.openThread)
    case let open as CommunityEffectOpenProfile: navigation.openProfile(open.pubky)
    case let offer as CommunityEffectOfferPubkyAppProfile:
        sheets.pubkyAppOffer = PubkyAppOffer(pubky: offer.pubky, url: offer.url)
    case let open as CommunityEffectOpenDeck: navigation.openDeck(open.deckId, open.authorPubky)
    case let make as CommunityEffectMakeDeck:
        IosDependencies.shared.communityEffectUri(effect: make).map(navigation.makeDeck)
    case let failed as CommunityEffectActionFailed: sheets.flash(ErrorCopy.message(for: failed.reason))
    case is CommunityEffectLoadFailed: sheets.flash(NSLocalizedString("community_load_failed", comment: ""))
    case is CommunityEffectPostDeleted: sheets.flash(NSLocalizedString("community_deleted", comment: ""))
    case is CommunityEffectThreadGone: navigation.leave()
    default: break
    }
}
