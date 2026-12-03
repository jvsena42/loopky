package com.github.jvsena42.loopky.data.storage

/**
 * Where Kids mode's PIN lock lives on this device, as the opaque record
 * [com.github.jvsena42.loopky.data.repository.KidsModeRepository] writes. A record present means
 * Kids mode is on.
 *
 * In the platform keystore rather than [AppPreferences]: a four-digit PIN's hash falls to a
 * brute force in milliseconds, so the only thing keeping it from a child with a file browser is
 * that it cannot be read at all. It is in the secrets vault, not the session's, and
 * `IdentityRepository.signOut` clears it explicitly: it is local only and never synced.
 */
interface KidsModeStore {
    /** The stored record, or null when Kids mode is off. */
    fun read(): String?

    suspend fun write(record: String)

    suspend fun clear()
}

internal const val KIDS_MODE_STORAGE_KEY = "kids_mode.lock.v1"
