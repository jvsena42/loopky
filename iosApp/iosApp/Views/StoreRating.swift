import StoreKit
import SwiftUI

extension RequestReviewAction {
    /// The system decides whether its prompt appears, and never says. `onAsk` runs right before it
    /// is requested, and not at all while the app is in the background, where it would be lost.
    @MainActor
    func callIfActive(onAsk: () -> Void) {
        guard UIApplication.shared.applicationState == .active else { return }
        onAsk()
        callAsFunction()
    }
}
