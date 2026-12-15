import Shared
import SwiftUI

struct MaterialNotices: View {
    let state: MaterialImportUiState
    let onDownloadModel: () -> Void

    var body: some View {
        if state.needsDownload {
            notice(Text("material_download_body")) {
                Button("material_download", action: onDownloadModel)
                    .buttonStyle(.loopkyOutline)
                    .disabled(state.isBusy)
                    .accessibilityIdentifier("material_download")
            }
        } else if state.isSystemDownloading {
            notice(Text("material_system_downloading")) { EmptyView() }
        } else if state.isModelUnavailable {
            notice(Text("material_error_unavailable")) { EmptyView() }
        }
        if state.isOverLimit {
            MaterialCaption(Text(localized("material_over_limit", Int(state.maxChars).formatted())))
        }
        if state.isAgentPrompt {
            let message = state.agentRequest != nil ? "material_agent_prompt" : "material_agent_prompt_empty"
            notice(Text(LocalizedStringKey(message))) { EmptyView() }
        }
        if let skipped = state.skipped {
            notice(Text(localized("material_skipped", Int(skipped.skippedSections), Int(skipped.sections)))) {
                EmptyView()
            }
        }
        if let error = state.error {
            Text(LocalizedStringKey(Self.messageKey(error)))
                .font(.system(size: 14))
                .foregroundStyle(LoopkyColor.danger)
                .frame(maxWidth: .infinity, alignment: .leading)
                .accessibilityIdentifier("material_error")
        }
    }

    private func notice(_ message: Text, @ViewBuilder action: () -> some View) -> some View {
        VStack(alignment: .leading, spacing: 10) {
            message
                .font(.system(size: 14))
                .foregroundStyle(LoopkyColor.foregroundSecondary)
            action()
        }
        .frame(maxWidth: .infinity, alignment: .leading)
        .padding(14)
        .background(RoundedRectangle(cornerRadius: 14).fill(LoopkyColor.surfaceCard))
    }

    /// A Kotlin enum crosses as a class, so a `switch` over it is never exhaustive.
    private static let messageKeys: [MaterialImportError: String] = [
        .unreadable: "material_error_unreadable",
        .toolarge: "material_error_too_large",
        .notext: "material_error_no_text",
        .modelunavailable: "material_error_unavailable",
        .downloadfailed: "material_error_download",
        .languageunsupported: "material_error_language",
        .refused: "material_error_refused",
        .busy: "material_error_busy",
        .quotareached: "material_error_quota",
        .nocards: "material_error_no_cards",
        .failed: "material_error_failed",
    ]

    private static func messageKey(_ error: MaterialImportError) -> String {
        messageKeys[error] ?? "material_error_failed"
    }
}

struct MaterialProgress: View {
    let state: MaterialImportUiState

    var body: some View {
        VStack(spacing: 8) {
            HStack {
                Text(label)
                    .font(.system(size: 14, weight: .semibold))
                    .foregroundStyle(LoopkyColor.foregroundPrimary)
                Spacer()
                if let cards = state.progress?.cards, cards > 0 {
                    Text(localized("card_count", Int(cards)))
                        .font(.system(size: 14))
                        .foregroundStyle(LoopkyColor.foregroundMuted)
                }
            }
            if let fraction {
                ProgressView(value: fraction).tint(LoopkyColor.accentPrimary)
            } else {
                ProgressView().tint(LoopkyColor.accentPrimary)
            }
            if state.progress != nil { MaterialCaption(Text("material_keep_open")) }
        }
        .accessibilityElement(children: .contain)
        .accessibilityIdentifier("material_progress")
    }

    private var label: String {
        if let percent = state.downloadPercent { return localized("material_downloading", percent.intValue) }
        guard let drafting = state.progress else { return NSLocalizedString("material_reading", comment: "") }
        if drafting.sections == 0 { return NSLocalizedString("material_starting", comment: "") }
        return localized("material_progress", Int(drafting.section), Int(drafting.sections))
    }

    private var fraction: Double? {
        if let percent = state.downloadPercent { return percent.doubleValue / 100 }
        guard let drafting = state.progress, drafting.section > 1 else { return nil }
        return Double(drafting.section - 1) / Double(drafting.sections)
    }
}

struct MaterialCaption: View {
    private let text: Text

    init(_ text: Text) { self.text = text }

    var body: some View {
        text
            .font(.system(size: 12))
            .foregroundStyle(LoopkyColor.foregroundMuted)
            .multilineTextAlignment(.center)
            .frame(maxWidth: .infinity)
    }
}

private func localized(_ key: String, _ arguments: CVarArg...) -> String {
    String(format: NSLocalizedString(key, comment: ""), locale: .current, arguments: arguments)
}
