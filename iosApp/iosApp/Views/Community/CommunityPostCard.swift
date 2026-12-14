import SwiftUI
import Shared

/// What a post's controls do. Optional entries hide their control.
struct CommunityPostActions {
    var onOpen: (() -> Void)?
    var onAuthor: (String) -> Void
    var onDeck: (_ authorPubky: String, _ deckId: String) -> Void
    var onDeckShown: (_ authorPubky: String, _ deckId: String) -> Void
    var onToggleTag: (String) -> Void
    var onTag: () -> Void
    var onReply: (() -> Void)?
    var onMakeDeck: () -> Void
    var onEdit: () -> Void
    var onDelete: () -> Void
    var onReport: () -> Void
}

/// One post or reply: author, kind, text with its links, the decks it links to, its labels and
/// its actions. `framed` draws the card around it; replies in a thread go without.
struct CommunityPostCard: View {
    let post: CommunityPost
    let isOwn: Bool
    let deckPreviews: [String: DeckLinkPreview]
    let actions: CommunityPostActions
    var framed = true

    @Environment(\.openURL) private var openURL

    var body: some View {
        let content = VStack(alignment: .leading, spacing: 10) {
            header
            if let badge = kindBadge { badge }
            if post.isDeleted {
                Text("community_deleted_placeholder")
                    .font(.system(size: 15))
                    .foregroundStyle(LoopkyColor.foregroundMuted)
            } else {
                CommunityPostText(content: post.content, onAuthor: actions.onAuthor, onDeck: actions.onDeck)
                ForEach(deckLinks, id: \.self) { link in
                    deckCard(link)
                }
                ForEach(recapLinks, id: \.url) { link in
                    recapCard(link)
                }
                tags
                // Answering is for someone else's request.
                if post.isAnswerableRequest && !isOwn {
                    Button(action: actions.onMakeDeck) {
                        Label("community_make_deck", systemImage: "rectangle.stack.badge.plus")
                            .font(.system(size: 14, weight: .bold))
                    }
                    .foregroundStyle(LoopkyColor.accentPrimary)
                    .accessibilityIdentifier("community_make_deck_\(post.id)")
                }
                actionRow
            }
        }
        .frame(maxWidth: .infinity, alignment: .leading)

        Group {
            if framed {
                content
                    .padding(16)
                    .background(RoundedRectangle(cornerRadius: 20).fill(LoopkyColor.surfaceCard))
                    .overlay(RoundedRectangle(cornerRadius: 20).stroke(LoopkyColor.borderSubtle, lineWidth: 1))
            } else {
                content.padding(.vertical, 8)
            }
        }
        .contentShape(Rectangle())
        .onTapGesture { actions.onOpen?() }
        .accessibilityElement(children: .contain)
        .accessibilityAction(named: Text("community_thread_title")) { actions.onOpen?() }
        .accessibilityIdentifier("community_post_\(post.id)")
    }

    private var header: some View {
        let identity = IdentityData(post.author)
        return Button { actions.onAuthor(post.authorPubky) } label: {
            HStack(spacing: 10) {
                PubkyAvatarView(initial: identity.initial, avatarUrl: identity.avatarUrl, size: 32)
                Text(verbatim: identity.label)
                    .font(.system(size: 15, weight: .bold))
                    .foregroundStyle(LoopkyColor.foregroundPrimary)
                    .lineLimit(1)
                if isOwn { YouBadge() }
                Text(verbatim: Self.relativeTime(post.indexedAt))
                    .font(.system(size: 13))
                    .foregroundStyle(LoopkyColor.foregroundMuted)
                    .lineLimit(1)
                Spacer(minLength: 0)
            }
        }
        .buttonStyle(.plain)
        .accessibilityIdentifier("community_author_\(post.id)")
    }

    private var kindBadge: AnyView? {
        let key: LocalizedStringKey
        switch post.kind {
        case .deckrequest: key = "community_badge_request"
        case .deckannouncement: key = "community_badge_announcement"
        default: return nil
        }
        return AnyView(
            Text(key)
                .font(.system(size: 12, weight: .bold))
                .foregroundStyle(LoopkyColor.accentSecondary)
                .padding(.horizontal, 10)
                .padding(.vertical, 5)
                .background(Capsule().fill(LoopkyColor.accentSecondarySoft))
        )
    }

    private var deckLinks: [DeckLinkRef] {
        var seen = Set<String>()
        return IosDependencies.shared.communitySegments(content: post.content)
            .compactMap { $0 as? PostSegmentDeckLink }
            .map { DeckLinkRef(authorPubky: $0.authorPubky, deckId: $0.deckId) }
            .filter { seen.insert($0.key).inserted }
    }

    private func deckCard(_ link: DeckLinkRef) -> some View {
        let preview = deckPreviews[link.key]
        return Group {
            // Not a disabled button, which would dim the line saying why it does nothing.
            if preview is DeckLinkPreviewDeleted {
                deckCardLabel(preview)
            } else {
                Button { actions.onDeck(link.authorPubky, link.deckId) } label: { deckCardLabel(preview) }
                    .buttonStyle(.plain)
            }
        }
        .accessibilityIdentifier("community_deck_card")
        .task(id: link.key) { actions.onDeckShown(link.authorPubky, link.deckId) }
    }

    private func deckCardLabel(_ preview: (any DeckLinkPreview)?) -> some View {
        let ready = preview as? DeckLinkPreviewReady
        return HStack(spacing: 12) {
            Text(verbatim: ready?.coverEmoji ?? "📚")
                .font(.system(size: 24))
                .frame(width: 44, height: 44)
                .background(RoundedRectangle(cornerRadius: 12).fill(LoopkyColor.accentPrimarySoft))
            VStack(alignment: .leading, spacing: 2) {
                if let ready {
                    Text(verbatim: ready.title)
                        .font(.system(size: 15, weight: .bold))
                        .foregroundStyle(LoopkyColor.foregroundPrimary)
                        .lineLimit(1)
                    Text(verbatim: String.localizedStringWithFormat(
                        NSLocalizedString("card_count", comment: ""), Int(ready.cardCount)
                    ))
                    .font(.system(size: 13))
                    .foregroundStyle(LoopkyColor.foregroundMuted)
                } else if preview is DeckLinkPreviewDeleted {
                    Text("community_deck_card_deleted")
                        .font(.system(size: 15, weight: .bold))
                        .foregroundStyle(LoopkyColor.foregroundMuted)
                } else {
                    Text("community_deck_card_untitled")
                        .font(.system(size: 15, weight: .bold))
                        .foregroundStyle(LoopkyColor.foregroundPrimary)
                    Text("community_deck_card_open")
                        .font(.system(size: 13))
                        .foregroundStyle(LoopkyColor.foregroundMuted)
                }
            }
            Spacer(minLength: 0)
        }
        .padding(10)
        .background(RoundedRectangle(cornerRadius: 16).fill(LoopkyColor.surfacePrimary))
    }

    private var recapLinks: [RecapLinkPreview] {
        IosDependencies.shared.communityRecapLinks(content: post.content)
    }

    /// A recap link as its page's preview: the picture, the year, and where it opens.
    private func recapCard(_ link: RecapLinkPreview) -> some View {
        Button {
            if let url = URL(string: link.url) { openURL(url) }
        } label: {
            VStack(alignment: .leading, spacing: 0) {
                AsyncImage(url: URL(string: link.imageUrl)) { image in
                    image.resizable().scaledToFill()
                } placeholder: {
                    LoopkyColor.accentPrimarySoft
                }
                .frame(maxWidth: .infinity)
                .aspectRatio(CGFloat(link.imageAspectRatio), contentMode: .fit)
                .clipped()
                VStack(alignment: .leading, spacing: 2) {
                    Text(verbatim: String(
                        format: NSLocalizedString("community_recap_card_title", comment: ""), String(link.year)
                    ))
                    .font(.system(size: 15, weight: .bold))
                    .foregroundStyle(LoopkyColor.foregroundPrimary)
                    .lineLimit(1)
                    Text("community_recap_card_open")
                        .font(.system(size: 13))
                        .foregroundStyle(LoopkyColor.foregroundMuted)
                }
                .padding(10)
            }
            .background(LoopkyColor.surfacePrimary)
            .clipShape(RoundedRectangle(cornerRadius: 16))
        }
        .buttonStyle(.plain)
        .accessibilityIdentifier("community_recap_card")
    }

    @ViewBuilder
    private var tags: some View {
        let shown = post.tags
        if !shown.isEmpty {
            ChipFlow(spacing: 6) {
                ForEach(shown, id: \.self) { tag in
                    let label = KotlinInterop.tagLabel(tag.tag)
                    Button { actions.onToggleTag(label) } label: {
                        Text(verbatim: String(
                            format: NSLocalizedString("community_tag_count", comment: ""), label, Int(tag.count)
                        ))
                        .font(.system(size: 13, weight: .semibold))
                        .foregroundStyle(tag.mine ? LoopkyColor.foregroundOnAccent : LoopkyColor.accentSecondary)
                        .padding(.horizontal, 12)
                        .padding(.vertical, 6)
                        .background(Capsule().fill(tag.mine ? LoopkyColor.accentSecondary : LoopkyColor.accentSecondarySoft))
                    }
                    .buttonStyle(.plain)
                    .accessibilityAddTraits(tag.mine ? [.isSelected] : [])
                    .accessibilityIdentifier("community_tag_\(label)")
                }
            }
        }
    }

    private var actionRow: some View {
        HStack(spacing: 4) {
            if let onReply = actions.onReply {
                Button(action: onReply) {
                    Label {
                        if post.replyCount > 0 {
                            Text(verbatim: String.localizedStringWithFormat(
                                NSLocalizedString("community_reply_count", comment: ""), Int(post.replyCount)
                            ))
                        } else {
                            Text("community_reply")
                        }
                    } icon: {
                        Image(systemName: "arrowshape.turn.up.left")
                    }
                    .font(.system(size: 14, weight: .semibold))
                }
                .foregroundStyle(LoopkyColor.foregroundSecondary)
                .accessibilityIdentifier("community_reply_\(post.id)")
            }
            Spacer()
            Button(action: actions.onTag) {
                Image(systemName: "tag")
                    .font(.system(size: 16, weight: .semibold))
                    .frame(width: 40, height: 40)
            }
            .foregroundStyle(LoopkyColor.foregroundMuted)
            .accessibilityLabel(Text("community_add_tag"))
            .accessibilityIdentifier("community_add_tag_\(post.id)")
            Menu {
                if isOwn {
                    if post.kind != .deckannouncement {
                        Button(action: actions.onEdit) { Label("community_edit", systemImage: "pencil") }
                    }
                    Button(role: .destructive, action: actions.onDelete) {
                        Label("community_delete", systemImage: "trash")
                    }
                } else {
                    Button(role: .destructive, action: actions.onReport) {
                        Label("community_report", systemImage: "flag")
                    }
                }
            } label: {
                Image(systemName: "ellipsis")
                    .font(.system(size: 16, weight: .semibold))
                    .frame(width: 40, height: 40)
            }
            .foregroundStyle(LoopkyColor.foregroundMuted)
            .accessibilityLabel(Text("community_more"))
            .accessibilityIdentifier("community_more_\(post.id)")
        }
    }

    static func relativeTime(_ millis: Int64) -> String {
        let formatter = RelativeDateTimeFormatter()
        formatter.unitsStyle = .short
        // Named, so a post from this instant reads "now" rather than "in 0 sec".
        formatter.dateTimeStyle = .named
        let now = Date()
        let date = Date(timeIntervalSince1970: TimeInterval(millis) / 1000)
        return formatter.localizedString(for: min(date, now), relativeTo: now)
    }
}

struct DeckLinkRef: Hashable {
    let authorPubky: String
    let deckId: String

    var key: String { IosDependencies.shared.deckLinkKey(authorPubky: authorPubky, deckId: deckId) }
}

/// A post's text with its links live: a deck link or a mention opens in Loopky, a web link in the
/// browser.
struct CommunityPostText: View {
    let content: String
    let onAuthor: (String) -> Void
    let onDeck: (_ authorPubky: String, _ deckId: String) -> Void

    var body: some View {
        Text(attributed)
            .font(.system(size: 15))
            .foregroundStyle(LoopkyColor.foregroundPrimary)
            .tint(LoopkyColor.accentPrimary)
            .fixedSize(horizontal: false, vertical: true)
            .environment(\.openURL, OpenURLAction { url in
                guard url.scheme == Self.scheme else { return .systemAction }
                let parts = url.pathComponents.filter { $0 != "/" }
                switch url.host {
                case "deck" where parts.count == 2: onDeck(parts[0], parts[1])
                case "profile" where parts.count == 1: onAuthor(parts[0])
                default: break
                }
                return .handled
            })
    }

    private static let scheme = "loopky-post"

    private var attributed: AttributedString {
        var out = AttributedString()
        for segment in IosDependencies.shared.communitySegments(content: content) {
            switch segment {
            case let plain as PostSegmentPlain:
                out += AttributedString(plain.text)
            case let web as PostSegmentWebLink:
                out += link(web.url, URL(string: web.url))
            case let deck as PostSegmentDeckLink:
                out += link(deck.text, URL(string: "\(Self.scheme)://deck/\(deck.authorPubky)/\(deck.deckId)"))
            case let mention as PostSegmentMention:
                out += link(mention.text, URL(string: "\(Self.scheme)://profile/\(mention.pubky)"))
            default:
                break
            }
        }
        return out
    }

    private func link(_ text: String, _ url: URL?) -> AttributedString {
        var part = AttributedString(text)
        if let url {
            part.link = url
            part.font = .system(size: 15, weight: .semibold)
        }
        return part
    }
}

extension CommunityPost {
    /// The post's URI. Read through Kotlin: a `PubkyUri` property arrives here as an opaque box.
    var uriString: String { IosDependencies.shared.postUri(post: self) }
}
