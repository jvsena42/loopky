import Shared
import SwiftUI

/// "Ask your AI". On a device with a model the cards can be written here, from the reader's notes;
/// everywhere, the screen also gives the prompt for an AI app to build the deck through the CLI.
struct AskAiScreen: View {
    var onBack: () -> Void = {}
    var onReview: () -> Void = {}

    private enum Source: Hashable { case device, app }

    @Environment(\.loopkyWidthClass) private var widthClass
    @Environment(\.scenePhase) private var scenePhase
    @State private var promptIdea: PromptIdea = .anime
    @State private var promptRequest = PromptIdea.anime.request
    @State private var chosen: Source?

    @State private var viewModel: MaterialImportViewModel?
    @State private var uiState: MaterialImportUiState?
    @State private var stateSink: FlowEffectSink?
    @State private var effectSink: FlowEffectSink?
    /// Owned here while typing, as in `PasteScreen`: text read back from the ViewModel drops keystrokes.
    @State private var draft = ""

    /// Nil until the device has answered, so the screen does not open on the prompt and then jump.
    private var offersDevice: Bool? {
        guard let uiState, uiState.modelStatus != nil else { return nil }
        return !uiState.isModelUnavailable
    }

    private var source: Source { offersDevice == true ? chosen ?? .device : .app }

    var body: some View {
        VStack(alignment: .leading, spacing: 12) {
            header
                .padding(.horizontal, 20)
                .padding(.top, 8)
                .contentPane()
            if let offersDevice {
                if offersDevice {
                    sourcePicker
                        .padding(.horizontal, 20)
                        .contentPane()
                }
                switch source {
                case .device:
                    if let viewModel {
                        MaterialPane(viewModel: viewModel, state: uiState, draft: $draft)
                            .padding(.horizontal, 20)
                            .padding(.bottom, 12)
                            .contentPane()
                    }
                case .app:
                    promptPane
                }
            }
        }
        .frame(maxHeight: .infinity, alignment: .top)
        .loopkyScreenBackground()
        .navigationBarHidden(true)
        .onChange(of: scenePhase) { _, phase in
            // The system may have finished its own download while the reader was away.
            if phase == .active { viewModel?.refreshModelStatus() }
        }
        // The model only runs for the app on screen, so a display that times out would end the run.
        .onChange(of: uiState?.isBusy ?? false) { _, isBusy in
            UIApplication.shared.isIdleTimerDisabled = isBusy
        }
        .onAppear { attach() }
        .onDisappear { detach() }
    }

    private var header: some View {
        HStack {
            Button {
                if let viewModel { viewModel.onCancelClick() } else { onBack() }
            } label: {
                Image(systemName: "chevron.left")
                    .font(.system(size: 18, weight: .semibold))
                    .foregroundStyle(LoopkyColor.accentPrimary)
                    .frame(width: 44, height: 44, alignment: .leading)
            }
            .accessibilityLabel(Text("publish_back"))
            .accessibilityIdentifier("ask_ai_back")
            Spacer()
            Text("create_deck_ask_ai")
                .font(.system(size: 18, weight: .heavy))
                .foregroundStyle(LoopkyColor.foregroundPrimary)
            Spacer()
            Color.clear.frame(width: 44, height: 44)
        }
    }

    private var sourcePicker: some View {
        Picker("create_deck_ask_ai", selection: Binding(get: { source }, set: { chosen = $0 })) {
            Text("ask_ai_source_device").tag(Source.device)
            Text("ask_ai_source_app").tag(Source.app)
        }
        .pickerStyle(.segmented)
        // Switching away mid-run would drop the run's progress from the screen.
        .disabled(uiState?.isBusy ?? false)
        .accessibilityIdentifier("ask_ai_source")
    }

    private var promptPane: some View {
        ScrollView {
            AgentPromptCard(idea: $promptIdea, request: $promptRequest, detailed: widthClass.isAtLeastMedium)
                .padding(.horizontal, 20)
                .padding(.top, 4)
                .padding(.bottom, 40)
                // After the background, so the cream still reaches both edges of an iPad and
                // only the content inside is bounded.
                .contentPane()
        }
    }

    private func attach() {
        guard viewModel == nil else { return }
        let vm = IosDependencies.shared.materialImportViewModel()
        viewModel = vm
        // Back from the review: the ViewModel is new and the notes are still here.
        if !draft.isEmpty { vm.onTextChanged(text: draft) }
        stateSink = FlowEffectSink(vm.state) { uiState = $0 as? MaterialImportUiState }
        effectSink = FlowEffectSink(vm.effects) { effect in
            switch effect {
            case is MaterialImportEffectNavigateReview: onReview()
            case is MaterialImportEffectNavigateBack: onBack()
            default: break
            }
        }
    }

    private func detach() {
        UIApplication.shared.isIdleTimerDisabled = false
        viewModel?.release()
        viewModel = nil
        stateSink = nil
        effectSink = nil
    }
}

#Preview {
    AskAiScreen()
}
