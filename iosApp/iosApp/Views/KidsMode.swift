import SwiftUI
import Shared

/// Whether Kids mode is on, set once at the root so any screen can hide a social surface without
/// its ViewModel knowing. The ViewModels that open pubky.app refuse on their own as well; this is
/// what keeps the control from being drawn.
private struct KidsModeKey: EnvironmentKey {
    static let defaultValue = false
}

extension EnvironmentValues {
    var kidsMode: Bool {
        get { self[KidsModeKey.self] }
        set { self[KidsModeKey.self] = newValue }
    }
}

/// The root's hold on `KidsModeViewModel`, for the one flag it publishes. It lives as long as the
/// app does, the way `ThemePreference` does, so it never releases the ViewModel.
@MainActor
final class KidsModeModel: ObservableObject {
    @Published private(set) var isOn = false

    private let viewModel = IosDependencies.shared.kidsModeViewModel()
    private var sink: FlowEffectSink?

    init() {
        isOn = (viewModel.state.value as? KidsModeUiState)?.isOn ?? false
        sink = FlowEffectSink(viewModel.state) { [weak self] value in
            MainActor.assumeIsolated {
                if let state = value as? KidsModeUiState { self?.isOn = state.isOn }
            }
        }
    }
}

/// The PIN pad for turning Kids mode on (choose, then confirm) or off (enter).
struct KidsPinSheet: View {
    let entry: KidsPinEntry
    var onPinEntered: (String) -> Void = { _ in }
    var onCancel: () -> Void = {}

    /// Owned here while typing, never bound through the ViewModel — a round trip drops characters.
    @State private var pin = ""
    @FocusState private var isFocused: Bool

    private var pinLength: Int { Int(entry.pinLength) }

    /// Changes on every step, verdict and submission, which is when the field starts empty again.
    private var entryKey: String {
        "\(entry.step.name)|\(entry.error.map { String(describing: $0) } ?? "")|\(entry.isWorking)"
    }

    var body: some View {
        VStack(spacing: 16) {
            Text(LocalizedStringKey(titleKey))
                .font(.system(size: 20, weight: .heavy))
                .foregroundStyle(LoopkyColor.foregroundPrimary)
                .multilineTextAlignment(.center)
            Text(LocalizedStringKey(bodyKey))
                .font(.system(size: 14))
                .foregroundStyle(LoopkyColor.foregroundMuted)
                .multilineTextAlignment(.center)
                .fixedSize(horizontal: false, vertical: true)
            SecureField("kids_pin_field_label", text: $pin)
                .keyboardType(.numberPad)
                .textContentType(.oneTimeCode)
                .font(.system(size: 24, weight: .semibold))
                .multilineTextAlignment(.center)
                .padding(.vertical, 14)
                .background(
                    RoundedRectangle(cornerRadius: 14)
                        .stroke(isFocused ? LoopkyColor.accentPrimary : LoopkyColor.borderSubtle, lineWidth: 1.5)
                )
                .focused($isFocused)
                .disabled(entry.isWorking)
                .accessibilityIdentifier("kids_pin_field")
                .onChange(of: pin) { _, typed in
                    let digits = String(typed.filter { $0.isASCII && $0.isNumber }.prefix(pinLength))
                    if digits != typed {
                        pin = digits
                        return
                    }
                    if digits.count == pinLength { onPinEntered(digits) }
                }
            if let message = errorMessage {
                Text(message)
                    .font(.system(size: 13))
                    .foregroundStyle(LoopkyColor.danger)
                    .multilineTextAlignment(.center)
                    .accessibilityIdentifier("kids_pin_error")
            }
            Button("kids_pin_cancel", action: onCancel)
                .font(.system(size: 15, weight: .semibold))
                .foregroundStyle(LoopkyColor.accentPrimary)
                .accessibilityIdentifier("kids_pin_cancel")
        }
        .padding(24)
        .presentationDetents([.medium, .large])
        .onAppear { isFocused = true }
        .onChange(of: entryKey) { _, _ in
            pin = ""
            if !entry.isWorking { isFocused = true }
        }
    }

    private var titleKey: String {
        switch entry.step {
        case KidsPinStep.choose: return "kids_pin_choose_title"
        case KidsPinStep.confirm: return "kids_pin_confirm_title"
        default: return "kids_pin_unlock_title"
        }
    }

    private var bodyKey: String {
        entry.step == KidsPinStep.unlock ? "kids_pin_unlock_body" : "kids_pin_choose_body"
    }

    private var errorMessage: String? {
        switch entry.error {
        case is KidsPinErrorMismatch:
            return NSLocalizedString("kids_pin_error_mismatch", comment: "")
        case let wrong as KidsPinErrorWrong:
            guard wrong.attemptsLeft > 0 else {
                return NSLocalizedString("kids_pin_error_wrong_paused", comment: "")
            }
            return String.localizedStringWithFormat(
                NSLocalizedString("kids_pin_error_wrong", comment: ""),
                Int(wrong.attemptsLeft)
            )
        case let locked as KidsPinErrorLocked:
            let minutes = Int((locked.retryInSeconds + 59) / 60)
            return String.localizedStringWithFormat(
                NSLocalizedString("kids_pin_error_locked", comment: ""),
                minutes
            )
        case is KidsPinErrorFailed:
            return NSLocalizedString("kids_pin_error_failed", comment: "")
        default:
            return nil
        }
    }
}
