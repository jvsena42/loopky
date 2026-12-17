package com.github.jvsena42.loopky.data.pubky

import com.github.jvsena42.loopky.domain.model.ErrorReason

/**
 * Classifiers for FFI failures. Like [isSessionExpired] these match defensively on message
 * substrings, because the FFI error text is not a stable API contract — a miss degrades to
 * "unknown error", never to silently wrong behaviour.
 */

/**
 * The path does not exist on the homeserver. For a list that means "nothing here yet"; for a
 * profile, "this account has published none" — an answer, not a failure to get one.
 *
 * Prefers [PubkyError.status] when the message named one, so a 500 whose body happens to say "not
 * found" is not read as an absent record. Falls back to substrings otherwise, where the FFI's own
 * wording (`"not found: pubky://…"`) and every non-HTTP miss land.
 */
internal fun Throwable.isNotFound(): Boolean {
    (this as? PubkyError)?.status?.let { return it == HTTP_NOT_FOUND }
    val msg = message?.lowercase() ?: return false
    return "not found" in msg || "notfound" in msg || STATUS_404.containsMatchIn(msg)
}

private const val HTTP_NOT_FOUND = 404

/**
 * `404` as a status code rather than as three digits inside something else — same reasoning as
 * [STATUS_507], and the same hazard: every failure message carries a `pubky://` URL, and deck
 * and card ids are random alphanumerics.
 */
private val STATUS_404 = Regex("(?<![0-9a-z])404(?![0-9a-z])")

/**
 * `get_homeserver` answered `Ok(None)`: this pubky has published no homeserver record, so it has
 * never had an account anywhere. The fork turns that into an *error* carrying this exact wording,
 * which is why it needs classifying at all.
 *
 * Deliberately ordered **ahead of** [isNetworkFailure] in [toErrorReason]. The `Err(...)` arm of the
 * same FFI call reports a DHT failure as `"Failed to get homeserver: … failed to resolve …"`, and
 * `"failed to resolve"` is in [isNetworkFailure]'s list — letting the transport classifier win would
 * answer "you're offline" for a phrase that simply belongs to no account (#147).
 *
 * Safe this early because the string comes from one call site in the fork, so it cannot swallow an
 * ordinary not-found.
 */
internal fun Throwable.isNoHomeserverRecord(): Boolean =
    message?.lowercase()?.contains("no homeserver found") == true

/**
 * A sign-up failed, but the account is there: either the FFI's own sign-in step failed after
 * creating it, or an earlier attempt created it and this one was answered 409.
 */
internal fun Throwable.isAccountAlreadyCreated(): Boolean {
    val msg = message?.lowercase() ?: return false
    return "signup succeeded but sign in failed" in msg || "user already exists" in msg
}

/**
 * pkarr could not turn the homeserver's key into an address: both relays timed out, or the DHT
 * did not answer (#389). Two wordings reach here. The fork's own, from a sign-in that resolves
 * before it spends Ring's approval. And a proxy refusing to tunnel to a `_pubky.<key>` or bare-key
 * host, which is what an unresolved name looks like from an older binary: that name means nothing
 * outside pkarr, so the proxy cannot have allowed it — reading it as an allowlist problem sends
 * the user to change a network policy `loopky doctor` finds nothing wrong with.
 *
 * Ahead of [isNetworkFailure] and of the CLI's proxy-refusal check, both of which also match it.
 */
internal fun Throwable.isHomeserverUnresolved(): Boolean {
    val msg = message?.lowercase() ?: return false
    return "homeserver could not be resolved" in msg ||
        ("tunnel error" in msg && PKARR_HOST_URL.containsMatchIn(msg))
}

/** A request URL whose host is a pkarr name — `_pubky.<z32>` or a bare 52-character z32 key. */
private val PKARR_HOST_URL = Regex("https://(_pubky\\.)?[ybndrfg8ejkmcpqxot1uwisza345h769]{52}(?=[/:)?\\s]|$)")

/**
 * The request never reached the homeserver: no connectivity, DNS failure, TLS problem or
 * timeout. Distinct from a homeserver that answered with an error, and the difference matters
 * — Pubky is the only source of truth, so "we couldn't reach it" must never be rendered as
 * "you have nothing".
 */
internal fun Throwable.isNetworkFailure(): Boolean {
    val msg = message?.lowercase() ?: return false
    return NETWORK_FAILURE_PHRASES.any { it in msg }
}

/**
 * Wordings that mean the request never left the device, from all three stacks Loopky talks through.
 *
 * The first group is the Rust FFI's. The rest are the **platform HTTP clients**, which reach the UI
 * now that indexer failures are reported rather than swallowed (#321): Android's
 * `UnknownHostException` reads `Unable to resolve host "…": No address associated with hostname`,
 * and iOS hands over `NSError.localizedDescription`, which is "A server with the specified hostname
 * could not be found." or "The Internet connection appears to be offline.". None of them matched
 * `failed to resolve`, so an offline Discover said "Something went wrong" while the strip above it —
 * reading the same dead connection through the FFI — correctly said "You're offline".
 */
private val NETWORK_FAILURE_PHRASES = listOf(
    "transport",
    "error sending request",
    "timed out",
    "timeout",
    "dns",
    "connection refused",
    "failed to resolve",
    "network",
    // Platform HTTP clients.
    "unable to resolve",
    "no address associated",
    "hostname could not be found",
    "connection appears to be offline",
    "unable to connect",
)

/**
 * The FFI could not import the session secret at all — the wording every `*_with_session` entry point
 * returns when `restore_session` fails.
 *
 * On its own it says nothing about *why*: the fork wraps whatever went wrong behind that one prefix,
 * so an expiry, a 429 and a dead connection arrive worded identically. Only ever useful combined
 * with a second classifier, which is why it maps to no reason by itself.
 */
internal fun Throwable.isSessionImportFailure(): Boolean =
    message?.lowercase()?.contains("failed to import session") == true

/**
 * The session round trip that opens every authenticated write could not be made, for a reason that
 * is not the homeserver *refusing* the session.
 *
 * A *narrower* statement than [isNetworkFailure], and the narrowing is the point. Measured on device
 * over three separate hours-long sessions (#165): pkarr resolved, `homeserver.pubky.app` answered
 * 200, TCP to its advertised port connected, and only the session preamble failed. Reporting that as
 * [ErrorReason.Offline] sent the user to check a connection that was fine.
 *
 * Everything the preamble can fail with that is *not* a refusal lands here, not only a dead
 * connection: a `500` from the homeserver and a `502` from whatever sits in front of it fail the
 * write without saying anything about the session. This is the residual by construction — an import
 * failure is either an expiry, one of the two failures with a remedy of their own (a 429 to back off
 * from, a 507 to stop at), or this — so a wording the fork changes tomorrow degrades to "try again"
 * rather than to [ErrorReason.Unknown], and never to signing the user out.
 */
internal fun Throwable.isSessionUnreachable(): Boolean =
    isSessionImportFailure() &&
        !isSessionExpired() &&
        !isRateLimited() &&
        !isQuotaExceeded()

/**
 * The homeserver answered 429. Measured, not assumed — publishing a 1,200-card deck with 8
 * concurrent writes reliably trips it. Transient: the request was well-formed and will succeed after
 * a pause, so callers back off rather than surfacing it.
 */
internal fun Throwable.isRateLimited(): Boolean {
    val msg = message?.lowercase() ?: return false
    return "429" in msg || "too many requests" in msg || "rate limit" in msg
}

/**
 * The homeserver refused the write because the account is out of its storage quota: **507
 * Insufficient Storage**, body `"Disk space quota exceeded"`.
 *
 * Matched on three independent substrings because the homeserver builds this answer in two places —
 * a pre-flight check against `used_bytes`, and the storage layer's own `DiskSpaceQuotaExceeded` — and
 * the wording reaching the FFI need not be identical.
 *
 * Terminal, unlike every other classifier here: this one succeeds only after the user frees space, so
 * callers must treat it as a stop, not a backoff.
 */
internal fun Throwable.isQuotaExceeded(): Boolean {
    val msg = message?.lowercase() ?: return false
    return "insufficient storage" in msg ||
        "quota exceeded" in msg ||
        "disk space" in msg ||
        STATUS_507.containsMatchIn(msg)
}

/**
 * `507` as a status code rather than as three digits inside something else. Deliberately not a
 * bare `"507" in msg`: every failure message carries a `pubky://` URL, and deck and card ids are
 * random alphanumerics — one containing "507" would classify an unrelated error as a full disk.
 */
private val STATUS_507 = Regex("(?<![0-9a-z])507(?![0-9a-z])")

/**
 * Classify a repository failure for the UI. ViewModels put the returned [ErrorReason] into
 * their state and log the original throwable, so the FFI's diagnostic text never reaches a
 * user-facing surface.
 */
fun Throwable.toErrorReason(): ErrorReason = when {
    isSessionExpired() -> ErrorReason.SessionExpired
    // Second, and ahead of every transport classifier: the FFI reports "this pubky has no
    // homeserver record" and "the DHT did not answer" through the same call, and only the first
    // is a fact about the user's key. See the note on isNoHomeserverRecord.
    isNoHomeserverRecord() -> ErrorReason.NoHomeserverAccount
    // Ahead of the transport classifier, which its wording also matches: a pkarr lookup that did not
    // answer is not the device being offline (#389).
    isHomeserverUnresolved() -> ErrorReason.HomeserverLookupFailed
    // Checked ahead of the transient classifiers on purpose. Nothing they match collides with the
    // 507 body *today*, but "quota" is the word a future bandwidth limit will also reach for, and
    // reading a full disk as "the server is busy" would retry against it forever.
    isQuotaExceeded() -> ErrorReason.StorageFull
    // Retries are exhausted by the time this reaches the UI; the homeserver is simply busy. Not
    // Offline — it answered, so the device's connection is fine and saying otherwise sends the
    // user to check something that is not broken.
    isRateLimited() -> ErrorReason.ServerBusy
    // Ahead of the transport classifier it is a special case of, because the two lead to opposite
    // advice: this one means the session round trip could not be made while the device's
    // connection is fine, and Offline's copy tells the user to go check that connection (#165).
    isSessionUnreachable() -> ErrorReason.SessionUnreachable
    isNetworkFailure() -> ErrorReason.Offline
    isNotFound() -> ErrorReason.NotFound
    else -> ErrorReason.Unknown
}
