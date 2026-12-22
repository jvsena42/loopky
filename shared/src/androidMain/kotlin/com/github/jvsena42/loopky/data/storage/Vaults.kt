package com.github.jvsena42.loopky.data.storage

import android.content.Context
import com.github.jvsena42.loopky.util.Log
import com.liftric.kvault.KVault
import java.io.IOException
import java.security.GeneralSecurityException

/**
 * Open the keystore-backed vault named [service], recovering from an undecryptable one.
 *
 * `KVault` wraps `EncryptedSharedPreferences`, which throws from *construction* when the XML on
 * disk cannot be decrypted with the Android Keystore master key. Every caller here builds its vault
 * in a field initialiser, so that throw surfaces the moment Koin resolves the store — which is
 * during onboarding, on a device that has done nothing wrong.
 *
 * The way it happens is a restore. The vault file is ordinary shared prefs as far as backup is
 * concerned, but the key that decrypts it is hardware-bound and does not travel. Loopky now sets
 * `allowBackup="false"` so it should not arise again, but installs that predate that change carry
 * the restored file already, and a Keystore can also be invalidated on-device (a factory reset of
 * secure hardware, a device-admin wipe).
 *
 * **The reset is the last resort, not the first answer**, because it is irreversible and the
 * credential it destroys is the whole session: deleting the file on the first throw meant one
 * momentary Keystore failure signed the user out for good, where doing nothing would have cost a
 * single launch. The two failures are indistinguishable at the exception — both surface as a
 * `GeneralSecurityException` from the same constructor — and only their *persistence* separates
 * them, so the discriminator is to ask twice. An undecryptable file answers the same way every
 * time; a Keystore that was busy does not.
 *
 * **Only a failure to decrypt earns the reset** ([isUndecryptable]). A bug in our own packaging —
 * a class R8 removed or renamed — also answers the same way every time, and resetting for it would
 * sign out everyone who took the update. Those files are intact and a fixed build reads them.
 *
 * Returns null if the reset fails, or if the vault would not open for a reason that is not the
 * file's, a Keystore that never works included; every caller degrades to "no stored value".
 *
 * A [LinkageError] is thrown: a missing class or method is a broken build, and has to be seen in
 * testing rather than read as "signed out".
 */
internal fun openVaultOrNull(context: Context, service: String): KVault? = synchronized(vaultLock) {
    openOrReset(
        service = service,
        open = { KVault(context, service) },
        reset = { context.deleteSharedPreferences(service) },
    )
}

/** [openVaultOrNull] without the platform, so which failures reach [reset] can be tested. */
internal fun <T : Any> openOrReset(service: String, open: () -> T, reset: () -> Unit): T? {
    attempt(service, open).onSuccess { return it }
    // The one transient cause with a name: `androidx.security.crypto` generates the master key on
    // first use and is not safe to do so concurrently, and Loopky builds four vaults from Koin
    // field initialisers that a worker and the UI can resolve at the same moment. [vaultLock] keeps
    // ours apart; this second attempt is what an interrupted first one needs to succeed.
    val failure = attempt(service, open)
        .onSuccess {
            Log.w(TAG, "vault '$service' opened on the second attempt; the first failure was transient")
            return it
        }
        .exceptionOrNull()

    if (failure == null || !failure.isUndecryptable()) {
        Log.e(TAG, "vault '$service' unavailable, and not because of its contents; leaving it alone")
        return null
    }

    Log.e(TAG, "vault '$service' unreadable twice, resetting it")
    return attempt(service) {
        reset()
        open()
    }.getOrNull()
}

private fun <T> attempt(service: String, open: () -> T): Result<T> =
    runCatching(open).onFailure {
        if (it is LinkageError) throw it
        Log.e(TAG, "vault '$service' would not open", it)
    }

/**
 * Whether the file is what failed: the Keystore key does not match it ([GeneralSecurityException])
 * or its keyset does not parse ([IOException]). Looks through causes, because either can arrive
 * wrapped.
 */
private fun Throwable.isUndecryptable(): Boolean =
    generateSequence(this) { it.cause }
        .take(MAX_CAUSES)
        .any { it is GeneralSecurityException || it is IOException }

/**
 * Serializes vault construction across the four stores.
 *
 * Not thread-safety for its own sake: the master key is generated on first use, and two vaults
 * doing that at once is the transient failure the retry above exists to survive. Cheap — this runs
 * once per store for the life of the process.
 */
private val vaultLock = Any()

/**
 * Read [key] from a vault that may not exist, treating any failure as absence.
 *
 * A decrypt can fail per-entry as well as per-file, and a value that cannot be read is the same
 * thing as no value to every caller here.
 */
internal fun KVault?.stringOrNull(key: String): String? =
    this?.let { runCatching { it.string(key) }.getOrNull() }

private const val TAG = "Loopky/Vaults"

/** Bounds the walk, since a cause chain can be cyclic. */
private const val MAX_CAUSES = 10
