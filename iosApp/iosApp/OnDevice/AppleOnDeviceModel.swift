import Foundation
import FoundationModels
import Shared

/// Apple's on-device language model, handed to Kotlin the way `IosPubkyClient` hands over the FFI.
///
/// Every request gets a session of its own: a session remembers its conversation, so a shared one
/// would make each answer depend on the ones before it.
final class AppleOnDeviceModel: RawOnDeviceModel {

    func status() -> OnDeviceModelStatus {
        guard #available(iOS 26, *) else { return .unavailable }
        switch SystemLanguageModel.default.availability {
        case .available: return .ready
        case .unavailable(.modelNotReady): return .downloading
        case .unavailable: return .unavailable
        }
    }

    func contextTokens() -> Int32 {
        guard #available(iOS 26, *) else { return 0 }
        return Int32(SystemLanguageModel.default.contextSize)
    }

    func write(
        request: ModelRequest,
        onText: @escaping (String) -> Void,
        onError: @escaping (OnDeviceModelError) -> Void
    ) -> any RawModelCall {
        guard #available(iOS 26, *) else {
            onError(.unavailable)
            return ModelCall(task: nil)
        }
        let options = Self.options(for: request)
        return ModelCall(task: Task {
            do {
                let session = LanguageModelSession(instructions: request.instructions)
                let answer = try await session.respond(to: request.prompt, options: options)
                onText(answer.content)
            } catch {
                print("[Loopky] on-device model: \(error)")
                onError(Self.reason(error))
            }
        })
    }

    @available(iOS 26, *)
    private static func options(for request: ModelRequest) -> GenerationOptions {
        let limit = Int(request.maxOutputTokens)
        guard let seeded = request.sampling as? SamplingSeeded else {
            return GenerationOptions(samplingMode: .greedy, maximumResponseTokens: limit)
        }
        return GenerationOptions(
            samplingMode: .random(top: seededTopK, seed: UInt64(seeded.seed)),
            temperature: seeded.temperature,
            maximumResponseTokens: limit
        )
    }

    @available(iOS 26, *)
    private static func reason(_ error: Error) -> OnDeviceModelError {
        if #available(iOS 27, *), let error = error as? LanguageModelError {
            switch error {
            case .contextSizeExceeded: return .toolong
            case .unsupportedLanguageOrLocale: return .languageunsupported
            case .guardrailViolation, .refusal: return .refused
            case .rateLimited: return .busy
            default: return .unknown
            }
        }
        return legacyReason(error)
    }

    /// iOS 26's errors, which 27 renamed and no longer throws.
    @available(iOS, introduced: 26, deprecated: 27)
    private static func legacyReason(_ error: Error) -> OnDeviceModelError {
        switch error as? LanguageModelSession.GenerationError {
        case .exceededContextWindowSize: return .toolong
        case .unsupportedLanguageOrLocale: return .languageunsupported
        case .guardrailViolation, .refusal: return .refused
        case .rateLimited, .concurrentRequests: return .busy
        case .assetsUnavailable: return .unavailable
        default: return .unknown
        }
    }

    private static let seededTopK = 40
}

private final class ModelCall: RawModelCall {
    private let task: Task<Void, Never>?

    init(task: Task<Void, Never>?) { self.task = task }

    func cancel() { task?.cancel() }
}
