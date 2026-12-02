import SwiftUI
import Shared

/// Writes a new post, a reply or an edit. `topic` preselects the feed's topic on a new post, so a
/// post written while browsing a topic lands in it.
struct CommunityComposerSheet: View {
    let mode: ComposerMode
    var topic: String?
    var onDismiss: () -> Void

    @State private var viewModel: CommunityComposerViewModel?
    @State private var uiState: CommunityComposerUiState?
    @State private var stateSink: FlowEffectSink?
    /// The field owns its text while typing: a binding that round-trips through Kotlin drops
    /// characters.
    @State private var text = ""
    @State private var topicInput = ""
    @FocusState private var isEditorFocused: Bool

    var body: some View {
        NavigationStack {
            ScrollView {
                VStack(alignment: .leading, spacing: 16) {
                    editor
                    if uiState?.hasSignInLink == true {
                        Text("community_composer_sign_in_link")
                            .font(.system(size: 13))
                            .foregroundStyle(LoopkyColor.danger)
                    }
                    if uiState?.showsTopics == true { topics }
                    if let reason = uiState?.error {
                        Text(verbatim: ErrorCopy.message(for: reason))
                            .font(.system(size: 13))
                            .foregroundStyle(LoopkyColor.danger)
                            .accessibilityIdentifier("community_composer_error")
                    }
                }
                .padding(20)
            }
            .background(LoopkyColor.surfaceCard)
            .navigationTitle(Text(titleKey))
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) {
                    Button("community_cancel", action: onDismiss)
                        .disabled(uiState?.isPosting == true)
                        .accessibilityIdentifier("community_composer_cancel")
                }
                ToolbarItem(placement: .confirmationAction) {
                    if uiState?.isPosting == true {
                        ProgressView()
                    } else {
                        Button { viewModel?.onSubmit() } label: { Text(submitKey).bold() }
                            .disabled(uiState?.canSubmit != true)
                            .accessibilityIdentifier("community_composer_submit")
                    }
                }
            }
        }
        .interactiveDismissDisabled(uiState?.isPosting == true)
        .onAppear { attach() }
        .onDisappear { detach() }
    }

    private var editor: some View {
        VStack(alignment: .trailing, spacing: 4) {
            TextField(placeholderKey, text: $text, axis: .vertical)
                .lineLimit(4...10)
                .focused($isEditorFocused)
                .padding(14)
                .background(RoundedRectangle(cornerRadius: 14).fill(LoopkyColor.surfacePrimary))
                .overlay(RoundedRectangle(cornerRadius: 14).stroke(LoopkyColor.borderSubtle, lineWidth: 1))
                .disabled(uiState?.isPosting == true)
                .accessibilityIdentifier("community_composer_input")
                .onChange(of: text) { _, new in viewModel?.onTextChange(text: new) }
            let length = text.trimmingCharacters(in: .whitespacesAndNewlines).count
            let max = Int(CommunityLimits.shared.MAX_POST_LENGTH)
            Text(verbatim: "\(length)/\(max)")
                .font(.system(size: 12))
                .foregroundStyle(length > max ? LoopkyColor.danger : LoopkyColor.foregroundMuted)
        }
    }

    private var topics: some View {
        VStack(alignment: .leading, spacing: 8) {
            Text("community_composer_topics")
                .font(.system(size: 11, weight: .bold))
                .foregroundStyle(LoopkyColor.foregroundMuted)
            ChipFlow(spacing: 6) {
                ForEach(chosenTopics, id: \.self) { label in
                    TagChipView(tag: label, onRemove: { viewModel?.onToggleTopicLabel(label: label) }, isSelected: true)
                }
                if uiState?.canAddTopic == true {
                    ForEach(suggestedTopics, id: \.self) { label in
                        TagChipView(tag: label, onTap: { viewModel?.onToggleTopicLabel(label: label) })
                    }
                }
            }
            if let key = tagErrorKey {
                Text(key)
                    .font(.system(size: 12))
                    .foregroundStyle(LoopkyColor.danger)
                    .accessibilityIdentifier("community_composer_tag_error")
            }
            if uiState?.canAddTopic == true {
                HStack {
                    TextField("community_composer_topic_input", text: $topicInput)
                        .autocorrectionDisabled()
                        .textInputAutocapitalization(.never)
                        .submitLabel(.done)
                        .onSubmit(addTopic)
                        .padding(12)
                        .background(RoundedRectangle(cornerRadius: 14).fill(LoopkyColor.surfacePrimary))
                        .overlay(
                            RoundedRectangle(cornerRadius: 14)
                                .stroke(tagErrorKey == nil ? Color.clear : LoopkyColor.danger, lineWidth: 1.5)
                        )
                        .accessibilityIdentifier("community_composer_topic_input")
                        // Only the tag being typed goes to the ViewModel, for its length check. The field
                        // is never rewritten while typing: written back mid-edit, it parts from its binding
                        // and keystrokes are lost. Add or Return turns the commas into chips.
                        .onChange(of: topicInput) { _, new in
                            let typing = new.split(omittingEmptySubsequences: false) { ",，、".contains($0) }
                                .last.map(String.init) ?? ""
                            // Equal after Add puts a refused tag back; asking again would clear its reason.
                            guard typing != keptTopicInput else { return }
                            viewModel?.onTopicInputChange(text: typing)
                        }
                    Button("community_composer_topic_add", action: addTopic)
                        .font(.system(size: 15, weight: .bold))
                        .foregroundStyle(LoopkyColor.accentPrimary)
                        .accessibilityIdentifier("community_composer_topic_add")
                }
            } else {
                Text("community_composer_topics_full")
                    .font(.system(size: 12))
                    .foregroundStyle(LoopkyColor.foregroundMuted)
            }
        }
    }

    private var tagErrorKey: LocalizedStringKey? {
        switch uiState?.topicError {
        case .toolong: return "community_composer_tag_too_long"
        case .reserved: return "community_composer_tag_reserved"
        case .toomany: return "community_composer_topics_full"
        default: return nil
        }
    }

    private var chosenTopics: [String] { (uiState?.topics ?? []).map { KotlinInterop.tagLabel($0) } }

    private var suggestedTopics: [String] { (uiState?.suggestedTopics ?? []).map { KotlinInterop.tagLabel($0) } }

    /// The ViewModel clears its input only when it took the label, so a refused one stays to fix.
    private func addTopic() {
        viewModel?.onTopicInputChange(text: topicInput)
        viewModel?.onAddTopicInput()
        topicInput = keptTopicInput ?? ""
    }

    private var keptTopicInput: String? { (viewModel?.state.value as? CommunityComposerUiState)?.topicInput }

    private var titleKey: LocalizedStringKey {
        switch mode {
        case is ComposerModeReply: return "community_composer_reply_title"
        case is ComposerModeEdit: return "community_composer_edit_title"
        default: return "community_composer_new_title"
        }
    }

    private var placeholderKey: LocalizedStringKey {
        mode is ComposerModeReply ? "community_composer_reply_placeholder" : "community_composer_placeholder"
    }

    private var submitKey: LocalizedStringKey {
        switch mode {
        case is ComposerModeReply: return "community_composer_reply_submit"
        case is ComposerModeEdit: return "community_composer_save"
        default: return "community_composer_post"
        }
    }

    private func attach() {
        guard viewModel == nil else { return }
        let vm = IosDependencies.shared.communityComposerViewModel()
        vm.startWithTopicLabel(mode: mode, label: topic)
        viewModel = vm
        text = (vm.state.value as? CommunityComposerUiState)?.text ?? ""
        stateSink = FlowEffectSink(vm.state) { value in
            guard let state = value as? CommunityComposerUiState else { return }
            uiState = state
            if state.isSent { onDismiss() }
        }
        isEditorFocused = true
    }

    private func detach() {
        viewModel?.release()
        viewModel = nil
        stateSink = nil
    }
}

/// Asks before answering a Community request, showing the exact reply. The lead is localized
/// here and handed to `onConfirm`, so the preview and the post are one string.
struct RequestReplySheet: View {
    let prompt: RequestReplyPrompt
    var onConfirm: (String) -> Void
    var onDismiss: () -> Void

    private var lead: String { NSLocalizedString("community_reply_lead", comment: "") }

    var body: some View {
        VStack(alignment: .leading, spacing: 16) {
            Text("community_reply_prompt_title")
                .font(.system(size: 20, weight: .heavy))
                .foregroundStyle(LoopkyColor.foregroundPrimary)
            Text(verbatim: String(
                format: NSLocalizedString("community_reply_prompt_body", comment: ""), prompt.deckTitle
            ))
            .font(.system(size: 15))
            .foregroundStyle(LoopkyColor.foregroundSecondary)
            Text(verbatim: RequestReplyPrompt.companion.compose(lead: lead, deckUrl: prompt.deckUrl))
                .font(.system(size: 14))
                .foregroundStyle(LoopkyColor.foregroundPrimary)
                .frame(maxWidth: .infinity, alignment: .leading)
                .padding(12)
                .background(RoundedRectangle(cornerRadius: 12).fill(LoopkyColor.surfacePrimary))
                .accessibilityIdentifier("request_reply_preview")
            HStack {
                Spacer()
                Button("community_reply_prompt_dismiss", action: onDismiss)
                    .foregroundStyle(LoopkyColor.foregroundMuted)
                    .accessibilityIdentifier("request_reply_dismiss")
                Button {
                    onConfirm(lead)
                } label: {
                    if prompt.isPosting { ProgressView() } else { Text("community_reply_prompt_confirm").bold() }
                }
                .foregroundStyle(LoopkyColor.accentPrimary)
                .padding(.leading, 16)
                .accessibilityIdentifier("request_reply_confirm")
            }
            .disabled(prompt.isPosting)
        }
        .padding(24)
        .presentationDetents([.medium])
        .interactiveDismissDisabled(prompt.isPosting)
    }
}
