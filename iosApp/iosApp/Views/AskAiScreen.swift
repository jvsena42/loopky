import SwiftUI

/// "Ask your AI": the prompt an agent needs to build and publish a deck through the CLI.
struct AskAiScreen: View {
    var onBack: () -> Void = {}

    @Environment(\.loopkyWidthClass) private var widthClass
    @State private var promptIdea: PromptIdea = .anime
    @State private var promptRequest = PromptIdea.anime.request

    var body: some View {
        VStack(alignment: .leading, spacing: 18) {
            header
                .padding(.horizontal, 20)
                .padding(.top, 8)
                .contentPane()
            ScrollView {
                AgentPromptCard(idea: $promptIdea, request: $promptRequest, detailed: widthClass.isAtLeastMedium)
                    .padding(.horizontal, 20)
                    .padding(.bottom, 40)
                    // After the background, so the cream still reaches both edges of an iPad and
                    // only the content inside is bounded.
                    .contentPane()
            }
        }
        .loopkyScreenBackground()
        .navigationBarHidden(true)
    }

    private var header: some View {
        HStack {
            Button(action: onBack) {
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
}

#Preview {
    AskAiScreen()
}
