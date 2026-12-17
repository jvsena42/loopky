import Foundation
import Shared

/// Which application the homeserver is being told it is talking to, required by pubky 0.10's
/// `ClientId` on every sign-in, sign-up and secret-key write.
///
/// The type wants a domain string (its own example is `franky.pubky.app`), non-empty and at most
/// 253 characters — not the iOS bundle identifier. Kept byte-for-byte identical to
/// `LOOPKY_CLIENT_ID` in `UniffiPubkyClient.kt`: it travels to the homeserver, so the two
/// platforms must identify as the same client.
private let loopkyClientId = "loopky.app"

/// Swift implementation of the shared `RawPubkyClient` interface — a dumb pass-through to
/// the UniFFI-generated free functions in `pubkycore.swift` (backed by
/// `PubkyCore.xcframework`). Every method returns the FFI's native `[status, payload]`
/// array; all `Result` conversion and threading happens on the Kotlin side in
/// `IosPubkyClientAdapter` (see `shared/src/iosMain/.../data/pubky/`).
///
/// Binary payloads cross this boundary Base64-encoded and are decoded to raw `Data` here so
/// blobs land raw on the homeserver. `Loopky.` prefixes disambiguate the module-level UniFFI
/// functions from the protocol methods of the same name.
final class IosPubkyClient: NSObject, RawPubkyClient {

    // MARK: - Keys & mnemonics

    func generateSecretKey() -> [String] { Loopky.generateSecretKey() }

    func getPublicKeyFromSecretKey(secretKey: String) -> [String] {
        Loopky.getPublicKeyFromSecretKey(secretKey: secretKey)
    }

    func generateMnemonicPhrase() -> [String] { Loopky.generateMnemonicPhrase() }

    func generateMnemonicPhraseAndKeypair() -> [String] { Loopky.generateMnemonicPhraseAndKeypair() }

    func mnemonicPhraseToKeypair(mnemonicPhrase: String) -> [String] {
        Loopky.mnemonicPhraseToKeypair(mnemonicPhrase: mnemonicPhrase)
    }

    func validateMnemonicPhrase(mnemonicPhrase: String) -> [String] {
        Loopky.validateMnemonicPhrase(mnemonicPhrase: mnemonicPhrase)
    }

    // MARK: - Recovery files

    func createRecoveryFile(secretKey: String, passphrase: String) -> [String] {
        Loopky.createRecoveryFile(secretKey: secretKey, passphrase: passphrase)
    }

    func decryptRecoveryFile(recoveryFile: String, passphrase: String) -> [String] {
        Loopky.decryptRecoveryFile(recoveryFile: recoveryFile, passphrase: passphrase)
    }

    // MARK: - Auth / sessions

    func signUp(secretKey: String, homeserver: String, signupToken: String?) -> [String] {
        Loopky.signUp(
            secretKey: secretKey,
            homeserver: homeserver,
            signupToken: signupToken,
            clientId: loopkyClientId
        )
    }

    func getSignupToken(homeserverPubky: String, adminPassword: String) -> [String] {
        Loopky.getSignupToken(homeserverPubky: homeserverPubky, adminPassword: adminPassword)
    }

    func signIn(secretKey: String) -> [String] { Loopky.signIn(secretKey: secretKey, clientId: loopkyClientId) }

    func signOut(sessionSecret: String) -> [String] { Loopky.signOut(sessionSecret: sessionSecret) }

    func revalidateSession(sessionSecret: String) -> [String] {
        Loopky.revalidateSession(sessionSecret: sessionSecret)
    }

    func startAuthFlow(capabilities: String) -> [String] {
        Loopky.startAuthFlow(capabilitiesStr: capabilities, clientId: loopkyClientId)
    }

    func awaitAuthApproval() -> [String] { Loopky.awaitAuthApproval() }

    func parseAuthUrl(url: String) -> [String] { Loopky.parseAuthUrl(url: url) }

    func auth(url: String, secretKey: String) -> [String] {
        Loopky.auth(url: url, secretKey: secretKey)
    }

    func listGrants(sessionSecret: String) -> [String] { Loopky.listGrants(sessionSecret: sessionSecret) }

    func revokeGrant(sessionSecret: String, grantId: String) -> [String] {
        Loopky.revokeGrant(sessionSecret: sessionSecret, grantId: grantId)
    }

    // MARK: - Records (secret-key auth)

    func publish(recordName: String, recordContent: String, secretKey: String) -> [String] {
        Loopky.publish(recordName: recordName, recordContent: recordContent, secretKey: secretKey)
    }

    func publishHttps(recordName: String, target: String, secretKey: String) -> [String] {
        Loopky.publishHttps(recordName: recordName, target: target, secretKey: secretKey)
    }

    func put(url: String, content: String, secretKey: String) -> [String] {
        Loopky.put(url: url, content: content, secretKey: secretKey, clientId: loopkyClientId)
    }

    func putBytesBase64(url: String, contentBase64: String, secretKey: String) -> [String] {
        guard let data = Data(base64Encoded: contentBase64) else {
            return ["true", "Invalid Base64 payload"]
        }
        return Loopky.putBytes(url: url, content: data, secretKey: secretKey, clientId: loopkyClientId)
    }

    func get(url: String) -> [String] { Loopky.get(url: url) }

    func getBytes(url: String) -> [String] { Loopky.getBytes(url: url) }

    func list(
        url: String,
        cursor: String?,
        reverse: KotlinBoolean?,
        limit: KotlinInt?,
        shallow: KotlinBoolean?
    ) -> [String] {
        Loopky.list(
            url: url,
            cursor: cursor,
            reverse: reverse?.boolValue,
            limit: limit.map { UInt16(truncating: $0) },
            shallow: shallow?.boolValue
        )
    }

    func deleteFile(url: String, secretKey: String) -> [String] {
        Loopky.deleteFile(url: url, secretKey: secretKey, clientId: loopkyClientId)
    }

    func republishHomeserver(secretKey: String, homeserver: String) -> [String] {
        Loopky.republishHomeserver(secretKey: secretKey, homeserver: homeserver)
    }

    // MARK: - Records (session auth)

    /// `putWithSession` and `deleteWithSession` refuse any URL without `/pub/`, so a `/priv/` record
    /// (a v1 mute, #616) goes through the typed storage calls, which take any path the session can write.
    func putWithSession(url: String, content: String, sessionSecret: String) -> [String] {
        guard isPrivate(url) else {
            return Loopky.putWithSession(url: url, content: content, sessionSecret: sessionSecret)
        }
        return typed {
            try Loopky.sessionPutBytes(pathOrAddress: url, content: Data(content.utf8), sessionSecret: sessionSecret)
            return ""
        }
    }

    func putBytesBase64WithSession(
        url: String,
        contentBase64: String,
        sessionSecret: String
    ) -> [String] {
        guard let data = Data(base64Encoded: contentBase64) else {
            return ["true", "Invalid Base64 payload"]
        }
        return Loopky.putBytesWithSession(url: url, content: data, sessionSecret: sessionSecret)
    }

    func deleteWithSession(url: String, sessionSecret: String) -> [String] {
        guard isPrivate(url) else {
            return Loopky.deleteWithSession(url: url, sessionSecret: sessionSecret)
        }
        return typed {
            try Loopky.sessionDelete(pathOrAddress: url, sessionSecret: sessionSecret)
            return ""
        }
    }

    func getWithSession(url: String, sessionSecret: String) -> [String] {
        typed { try utf8(Loopky.sessionGetBytes(pathOrAddress: url, sessionSecret: sessionSecret)) }
    }

    func listWithSession(url: String, sessionSecret: String, cursor: String?, limit: KotlinInt?) -> [String] {
        typed {
            let options = StorageListOptions(
                reverse: false,
                shallow: false,
                limit: limit.map { UInt16(truncating: $0) },
                cursor: cursor
            )
            let page = try Loopky.sessionList(pathOrAddress: url, sessionSecret: sessionSecret, options: options)
            return try utf8(JSONSerialization.data(withJSONObject: page.entries))
        }
    }

    /// `pubky://{key}/priv/…`: a `/priv/` deeper in a public path is a public record.
    private func isPrivate(_ url: String) -> Bool {
        let rest = url.hasPrefix("pubky://") ? url.dropFirst("pubky://".count) : Substring(url)
        guard let slash = rest.firstIndex(of: "/") else { return false }
        return rest[rest.index(after: slash)...].hasPrefix("priv/")
    }

    private func utf8(_ data: Data) throws -> String {
        guard let text = String(bytes: data, encoding: .utf8) else {
            throw NSError(domain: "Loopky", code: 0, userInfo: [NSLocalizedDescriptionKey: "Response is not UTF-8"])
        }
        return text
    }

    /// The typed UniFFI functions throw instead of returning `[error, payload]`. A server answer is
    /// restated in the prose `PubkyError.status` parses, so a 404 reads as one on the Kotlin side.
    private func typed(_ call: () throws -> String) -> [String] {
        do {
            return ["false", try call()]
        } catch PubkyCoreError.Server(let status, let details, _) {
            return ["true", "Server responded with an error: \(status) - \(details)"]
        } catch PubkyCoreError.CredentialRefresh(let status) {
            return ["true", refreshFailure(status)]
        } catch {
            return ["true", "\(error)"]
        }
    }

    /// Same wording as `CredentialRefresh.toPubkyError` on the JVM. A refusal leaves the status out,
    /// because a 404 in the message would read as an absent record.
    private func refreshFailure(_ status: UInt16?) -> String {
        switch status {
        case nil:
            return "HTTP transport error: the session could not be refreshed"
        case 401, 403, 404:
            return "Session rejected: the homeserver refused to refresh this session"
        case let code?:
            return "Server responded with an error: \(code) - the session could not be refreshed"
        }
    }

    // MARK: - pubky-app-specs helpers

    func createTagId(uri: String, label: String) -> [String] {
        Loopky.createTagId(uri: uri, label: label)
    }

    // MARK: - DHT resolution

    func resolve(publicKey: String) -> [String] { Loopky.resolve(publicKey: publicKey) }

    func resolveHttps(publicKey: String) -> [String] { Loopky.resolveHttps(publicKey: publicKey) }

    func getHomeserver(pubky: String) -> [String] { Loopky.getHomeserver(pubky: pubky) }

    // MARK: - Network

    func switchNetwork(useTestnet: Bool) -> [String] { Loopky.switchNetwork(useTestnet: useTestnet) }
}
