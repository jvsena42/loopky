import SwiftUI
import Shared

/// "Request a deck": a public post asking deck makers for a subject, over the shared
/// `DeckRequestViewModel`. Only a signed-in reader reaches it — the guest shell has no Home or
/// Library — so there is no sign-in prompt to raise first.
struct DeckRequestSheet: View {
    var prefill: String = ""
    var onDismiss: () -> Void

    @State private var viewModel: DeckRequestViewModel?
    @State private var uiState: DeckRequestUiState?
    @State private var stateSink: FlowEffectSink?
    /// The field owns its text while typing: a binding that round-trips through Kotlin drops
    /// characters.
    @State private var text = ""
    @FocusState private var isFocused: Bool
    /// Measured, so the sheet is as tall as what it shows: `.large` left most of it empty, and the
    /// confirmation is shorter still.
    @State private var contentHeight: CGFloat = 480

    private var lead: String { NSLocalizedString("deck_request_post_lead", comment: "") }

    var body: some View {
        // One container, not a `Group`: a Group hands these lifecycle hooks to each branch, so the
        // switch to the confirmation would detach the view model and start a fresh, empty one.
        ZStack {
            if uiState?.isSent == true { sent } else { form }
        }
        .background(LoopkyColor.surfaceCard)
        .presentationDetents([.height(contentHeight)])
        .presentationDragIndicator(.visible)
        .interactiveDismissDisabled(uiState?.isPosting == true)
        .onAppear { attach() }
        .onDisappear { detach() }
    }

    private var form: some View {
        ScrollView {
            VStack(alignment: .leading, spacing: 16) {
                VStack(alignment: .leading, spacing: 6) {
                    Text("deck_request_title")
                        .font(.system(size: 20, weight: .heavy))
                        .foregroundStyle(LoopkyColor.foregroundPrimary)
                    Text("deck_request_body")
                        .font(.system(size: 14))
                        .foregroundStyle(LoopkyColor.foregroundMuted)
                        .fixedSize(horizontal: false, vertical: true)
                }
                editor
                preview
                if let reason = uiState?.error {
                    Text(verbatim: ErrorCopy.message(for: reason))
                        .font(.system(size: 13))
                        .foregroundStyle(LoopkyColor.danger)
                        .accessibilityIdentifier("deck_request_error")
                }
                submit
            }
            .padding(.horizontal, 20)
            .padding(.top, 28)
            .padding(.bottom, 32)
            .onGeometryChange(for: CGFloat.self) { $0.size.height } action: { contentHeight = $0 }
        }
        // Scrolls only when the keyboard leaves it less room than its content.
        .scrollBounceBehavior(.basedOnSize)
        .accessibilityIdentifier("deck_request_sheet")
    }

    private var editor: some View {
        VStack(alignment: .trailing, spacing: 4) {
            TextField("deck_request_placeholder", text: $text, axis: .vertical)
                .lineLimit(2...5)
                .focused($isFocused)
                .padding(14)
                .background(RoundedRectangle(cornerRadius: 14).fill(LoopkyColor.surfacePrimary))
                .overlay(RoundedRectangle(cornerRadius: 14).stroke(LoopkyColor.borderSubtle, lineWidth: 1))
                .disabled(uiState?.isPosting == true)
                .accessibilityIdentifier("deck_request_input")
                .onChange(of: text) { _, new in viewModel?.onTextChange(text: new) }
            let length = text.trimmingCharacters(in: .whitespacesAndNewlines).count
            let max = Int(DeckRequests.shared.MAX_LENGTH)
            Text(verbatim: "\(length)/\(max)")
                .font(.system(size: 12))
                .foregroundStyle(length > max ? LoopkyColor.danger : LoopkyColor.foregroundMuted)
        }
    }

    /// The post exactly as it will be written, tags included: it is public, so nothing about it
    /// should be a surprise afterwards.
    private var preview: some View {
        VStack(alignment: .leading, spacing: 8) {
            Text("deck_request_preview_label")
                .font(.system(size: 11, weight: .bold))
                .foregroundStyle(LoopkyColor.foregroundMuted)
            Text(verbatim: DeckRequests.shared.compose(lead: lead, request: text.isBlank ? "…" : text))
                .font(.system(size: 14))
                .foregroundStyle(LoopkyColor.foregroundSecondary)
                .frame(maxWidth: .infinity, alignment: .leading)
                .padding(14)
                .background(RoundedRectangle(cornerRadius: 14).fill(LoopkyColor.surfacePrimary))
                .accessibilityIdentifier("deck_request_preview")
            ChipFlow(spacing: 6) {
                ForEach(DeckRequests.shared.previewLabels, id: \.self) { TagChipView(tag: $0) }
            }
        }
    }

    private var submit: some View {
        Button {
            viewModel?.onSubmit(lead: lead)
        } label: {
            if uiState?.isPosting == true {
                ProgressView().tint(.white)
            } else {
                Text("deck_request_submit")
            }
        }
        .buttonStyle(.loopkyFilled)
        .disabled(!DeckRequests.shared.isValid(request: text) || uiState?.isPosting == true)
        .accessibilityIdentifier("deck_request_submit")
    }

    private var sent: some View {
        VStack(spacing: 12) {
            Text(verbatim: "📬").font(.system(size: 48))
            Text("deck_request_sent_title")
                .font(.system(size: 20, weight: .heavy))
                .foregroundStyle(LoopkyColor.foregroundPrimary)
            Text("deck_request_sent_body")
                .font(.system(size: 14))
                .foregroundStyle(LoopkyColor.foregroundMuted)
                .multilineTextAlignment(.center)
            Button("deck_request_done", action: onDismiss)
                .buttonStyle(.loopkyFilled)
                .padding(.top, 8)
                .accessibilityIdentifier("deck_request_done")
        }
        .padding(.horizontal, 24)
        .padding(.top, 40)
        .padding(.bottom, 32)
        .frame(maxWidth: .infinity)
        .onGeometryChange(for: CGFloat.self) { $0.size.height } action: { contentHeight = $0 }
        .frame(maxHeight: .infinity, alignment: .top)
        .accessibilityElement(children: .contain)
        .accessibilityIdentifier("deck_request_sent")
    }

    private func attach() {
        guard viewModel == nil else { return }
        let vm = IosDependencies.shared.deckRequestViewModel()
        vm.start(prefill: prefill)
        viewModel = vm
        text = (vm.state.value as? DeckRequestUiState)?.text ?? ""
        stateSink = FlowEffectSink(vm.state) { uiState = $0 as? DeckRequestUiState }
        isFocused = true
    }

    private func detach() {
        viewModel?.release()
        viewModel = nil
        stateSink = nil
    }
}

private extension String {
    var isBlank: Bool { trimmingCharacters(in: .whitespacesAndNewlines).isEmpty }
}
