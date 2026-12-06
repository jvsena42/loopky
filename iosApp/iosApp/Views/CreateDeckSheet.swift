import SwiftUI

/// Where three of the "Create your deck" rows go; the fourth, a request, opens a sheet in place.
struct CreateDeckNavigation {
    var onAskAi: () -> Void = {}
    var onImportFile: () -> Void = {}
    var onPaste: () -> Void = {}
}

enum CreateDeckOption {
    case askAi, importFile, paste, askCommunity
}

/// The four ways to make a deck, offered by the one "Create your deck" entry on Home and Library.
struct CreateDeckSheet: View {
    var onPick: (CreateDeckOption) -> Void

    @Environment(\.kidsMode) private var kidsMode
    /// Measured, so the sheet is as tall as its rows: `.medium` left half of it empty.
    @State private var contentHeight: CGFloat = 360

    var body: some View {
        VStack(alignment: .leading, spacing: 8) {
            Text("create_deck_cta")
                .font(.system(size: 20, weight: .heavy))
                .foregroundStyle(LoopkyColor.foregroundPrimary)
                .padding(.bottom, 8)
            row("🤖", "create_deck_ask_ai", id: "create_deck_ask_ai", .askAi)
            row("📄", "decks_import_file_cta", id: "create_deck_import_file", .importFile)
            row("📋", "create_deck_paste", id: "create_deck_paste", .paste)
            // A request is a Community post, and Kids mode hides Community.
            if !kidsMode {
                row("💬", "create_deck_ask_community", id: "create_deck_ask_community", .askCommunity)
            }
        }
        .padding(.horizontal, 20)
        .padding(.top, 28)
        .padding(.bottom, 20)
        .frame(maxWidth: .infinity, alignment: .top)
        .onGeometryChange(for: CGFloat.self) { $0.size.height } action: { contentHeight = $0 }
        .frame(maxHeight: .infinity, alignment: .top)
        .background(LoopkyColor.surfaceCard)
        .accessibilityElement(children: .contain)
        .accessibilityIdentifier("create_deck_sheet")
        .presentationDetents([.height(contentHeight)])
        .presentationDragIndicator(.visible)
    }

    private func row(
        _ emoji: String,
        _ label: LocalizedStringKey,
        id: String,
        _ option: CreateDeckOption
    ) -> some View {
        Button { onPick(option) } label: {
            HStack(spacing: 14) {
                Text(verbatim: emoji)
                    .font(.system(size: 20))
                    .frame(width: 40, height: 40)
                    .background(RoundedRectangle(cornerRadius: 12).fill(LoopkyColor.accentPrimarySoft))
                Text(label)
                    .font(.system(size: 16, weight: .semibold))
                    .foregroundStyle(LoopkyColor.foregroundPrimary)
                Spacer()
                Image(systemName: "chevron.right")
                    .font(.system(size: 13, weight: .semibold))
                    .foregroundStyle(LoopkyColor.foregroundMuted)
            }
            .padding(.horizontal, 14)
            .padding(.vertical, 12)
            .background(RoundedRectangle(cornerRadius: 18).fill(LoopkyColor.surfacePrimary))
            .contentShape(Rectangle())
        }
        .buttonStyle(.plain)
        .accessibilityIdentifier(id)
    }
}

private struct CreateDeckPresenter: ViewModifier {
    @Binding var isPresented: Bool
    let navigation: CreateDeckNavigation

    @State private var picked: CreateDeckOption?
    @State private var isRequesting = false

    func body(content: Content) -> some View {
        content
            // The pick runs once the sheet is gone: a second sheet presented in the same update that
            // dismisses the first is dropped, and a push under a closing sheet can be lost with it.
            .sheet(isPresented: $isPresented, onDismiss: runPicked) {
                CreateDeckSheet { option in
                    picked = option
                    isPresented = false
                }
            }
            .sheet(isPresented: $isRequesting) {
                DeckRequestSheet(onDismiss: { isRequesting = false })
            }
    }

    private func runPicked() {
        guard let option = picked else { return }
        picked = nil
        switch option {
        case .askAi: navigation.onAskAi()
        case .importFile: navigation.onImportFile()
        case .paste: navigation.onPaste()
        case .askCommunity: isRequesting = true
        }
    }
}

extension View {
    /// Presents the "Create your deck" sheet and the request sheet its last row opens.
    func createDeckSheet(isPresented: Binding<Bool>, navigation: CreateDeckNavigation) -> some View {
        modifier(CreateDeckPresenter(isPresented: isPresented, navigation: navigation))
    }
}

#Preview {
    CreateDeckSheet(onPick: { _ in })
}
