import SwiftUI
import Shared

/// A composer to raise: a new post, a reply or an edit.
struct ComposerRequest: Identifiable {
    let id = UUID()
    let mode: ComposerMode
}

/// A post a sheet or dialog is about. Identified by its URI, so the tag sheet reads the post
/// back from the screen's current state.
struct PostRef: Identifiable {
    let id: String
    let post: CommunityPost
}

/// The sheets and dialogs a post raises, held by the screen that shows the posts.
@Observable
final class CommunitySheets {
    var composer: ComposerRequest?
    var tagging: PostRef?
    var deleting: PostRef?
    var reporting: PostRef?
    var pubkyAppOffer: PubkyAppOffer?
    var message: String?

    func reply(_ post: CommunityPost) { composer = ComposerRequest(mode: IosDependencies.shared.replyMode(post: post)) }
    func edit(_ post: CommunityPost) { composer = ComposerRequest(mode: ComposerModeEdit(post: post)) }
    func tag(_ post: CommunityPost) { tagging = PostRef(id: post.uriString, post: post) }
    func delete(_ post: CommunityPost) { deleting = PostRef(id: post.uriString, post: post) }
    func report(_ post: CommunityPost) { reporting = PostRef(id: post.uriString, post: post) }

    func flash(_ text: String) {
        withAnimation { message = text }
        Task { @MainActor in
            try? await Task.sleep(for: .seconds(2))
            withAnimation { if message == text { message = nil } }
        }
    }
}

struct PubkyAppOffer: Identifiable {
    var id: String { pubky }
    let pubky: String
    let url: String
}

/// What the sheets do to a post, supplied by the screen that shows it. `findPost` reads a post
/// back from the screen's current state, so the tag sheet shows a label the moment it is added.
struct CommunitySheetActions {
    var findPost: (String) -> CommunityPost?
    var onAddTag: (CommunityPost, String) -> Void
    var onRemoveTag: (CommunityPost, String) -> Void
    var onDelete: (CommunityPost) -> Void
    var onBlocked: (String) -> Void
}

extension View {
    /// Draws whatever `sheets` has raised.
    func communitySheets(_ sheets: CommunitySheets, topic: String?, actions: CommunitySheetActions) -> some View {
        modifier(CommunitySheetsModifier(sheets: sheets, topic: topic, actions: actions))
    }
}

private struct CommunitySheetsModifier: ViewModifier {
    @Bindable var sheets: CommunitySheets
    let topic: String?
    let actions: CommunitySheetActions

    @Environment(\.openURL) private var openURL
    @State private var reportBlockFailed = false
    /// Raised once the report sheet has gone: an alert presented while a sheet dismisses is dropped.
    @State private var blockFailedPending = false

    func body(content: Content) -> some View {
        content
            .sheet(item: $sheets.composer) { request in
                CommunityComposerSheet(mode: request.mode, topic: topic, onDismiss: { sheets.composer = nil })
            }
            .sheet(item: $sheets.tagging) { ref in
                let post = actions.findPost(ref.id) ?? ref.post
                AddTagSheet(
                    tags: post.tags.filter(\.mine).map { KotlinInterop.tagLabel($0.tag) },
                    onAdd: { actions.onAddTag(actions.findPost(ref.id) ?? ref.post, $0) },
                    onRemove: { actions.onRemoveTag(actions.findPost(ref.id) ?? ref.post, $0) }
                )
            }
            .sheet(item: $sheets.reporting, onDismiss: {
                if blockFailedPending {
                    blockFailedPending = false
                    reportBlockFailed = true
                }
            }) { ref in
                ReportSheet(
                    accountPubky: ref.post.authorPubky,
                    deck: nil,
                    postUri: ref.id,
                    onSent: { blocked in
                        if blocked {
                            sheets.flash(NSLocalizedString("report_done", comment: ""))
                            actions.onBlocked(ref.post.authorPubky)
                        } else {
                            blockFailedPending = true
                        }
                        sheets.reporting = nil
                    },
                    onDismiss: { sheets.reporting = nil }
                )
            }
            .alert(
                Text("community_delete_title"),
                isPresented: Binding(get: { sheets.deleting != nil }, set: { if !$0 { sheets.deleting = nil } }),
                presenting: sheets.deleting
            ) { ref in
                Button("community_delete", role: .destructive) { actions.onDelete(ref.post) }
                    .accessibilityIdentifier("community_delete_confirm")
                Button("community_cancel", role: .cancel) {}
            } message: { _ in
                Text("community_delete_body")
            }
            .alert(
                Text("community_pubky_app_title"),
                isPresented: Binding(
                    get: { sheets.pubkyAppOffer != nil },
                    set: { if !$0 { sheets.pubkyAppOffer = nil } }
                ),
                presenting: sheets.pubkyAppOffer
            ) { offer in
                Button("community_pubky_app_open") {
                    if let url = URL(string: offer.url) { openURL(url) }
                }
                .accessibilityIdentifier("community_pubky_app_open")
                Button("community_cancel", role: .cancel) {}
            } message: { offer in
                Text(verbatim: String(
                    format: NSLocalizedString("community_pubky_app_body", comment: ""),
                    IdentityData(pubky: offer.pubky).shortPubky
                ))
            }
            .alert(Text("report_done_block_failed"), isPresented: $reportBlockFailed) {
                Button("share_sheet_close", role: .cancel) {}
            }
            .overlay(alignment: .bottom) {
                if let message = sheets.message {
                    Text(verbatim: message)
                        .font(.system(size: 13, weight: .semibold))
                        .foregroundStyle(LoopkyColor.surfaceCard)
                        .padding(.horizontal, 16)
                        .padding(.vertical, 10)
                        .background(Capsule().fill(LoopkyColor.foregroundPrimary.opacity(0.9)))
                        .padding(.bottom, 90)
                        .accessibilityIdentifier("community_message")
                }
            }
    }
}
