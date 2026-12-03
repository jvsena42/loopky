package com.github.jvsena42.loopky.data.repository.impl

import com.github.jvsena42.loopky.data.pubky.sha256Hex
import com.github.jvsena42.loopky.data.repository.KidsModeRepository
import com.github.jvsena42.loopky.data.repository.KidsPin
import com.github.jvsena42.loopky.data.repository.KidsPinLockedException
import com.github.jvsena42.loopky.data.repository.WrongKidsPinException
import com.github.jvsena42.loopky.data.storage.KidsModeStore
import com.github.jvsena42.loopky.util.epochMillis
import com.github.jvsena42.loopky.util.runSuspendCatching
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlin.random.Random

internal class KidsModeRepositoryImpl(
    private val store: KidsModeStore,
    private val now: () -> Long = ::epochMillis,
) : KidsModeRepository {
    private val lock = Mutex()
    private val _isOn = MutableStateFlow(store.read() != null)
    override val isOn: StateFlow<Boolean> = _isOn.asStateFlow()

    override suspend fun turnOn(pin: String): Result<Unit> = runSuspendCatching {
        require(KidsPin.isValid(pin)) { "A Kids mode PIN is ${KidsPin.LENGTH} digits" }
        lock.withLock {
            val salt = Random.nextBytes(SALT_BYTES).toHex()
            val record = KidsModeRecord(salt = salt, pinHash = hash(salt, pin))
            store.write(loopkyJson.encodeToString(KidsModeRecord.serializer(), record))
            _isOn.update { true }
        }
    }

    override suspend fun turnOff(pin: String): Result<Unit> = runSuspendCatching {
        lock.withLock {
            // An unreadable record must not lock a parent out with no PIN that can ever match it.
            val record = readRecord() ?: return@withLock clearLocked()
            val wait = record.lockedUntil - now()
            if (wait > 0) throw KidsPinLockedException(retryInSeconds = (wait + MILLIS - 1) / MILLIS)
            if (hash(record.salt, pin) == record.pinHash) return@withLock clearLocked()

            val failures = record.failures + 1
            val lockedUntil = if (failures >= FREE_ATTEMPTS) now() + lockoutFor(failures) else 0L
            store.write(
                loopkyJson.encodeToString(
                    KidsModeRecord.serializer(),
                    record.copy(failures = failures, lockedUntil = lockedUntil),
                ),
            )
            throw WrongKidsPinException(attemptsLeft = (FREE_ATTEMPTS - failures).coerceAtLeast(0))
        }
    }

    override suspend fun clear() {
        lock.withLock { clearLocked() }
    }

    private suspend fun clearLocked() {
        store.clear()
        _isOn.update { false }
    }

    private fun readRecord(): KidsModeRecord? = store.read()?.let { json ->
        runCatching { loopkyJson.decodeFromString(KidsModeRecord.serializer(), json) }.getOrNull()
    }

    private fun hash(salt: String, pin: String): String = sha256Hex("$salt:$pin".encodeToByteArray())

    private companion object {
        const val SALT_BYTES = 16
        const val FREE_ATTEMPTS = 5
        const val MILLIS = 1_000L
        const val FIRST_LOCKOUT_MS = 30_000L
        const val MAX_LOCKOUT_MS = 3_600_000L
        const val MAX_DOUBLINGS = 7

        /** 30s after the fifth miss, doubling with each one after it, capped at an hour. */
        fun lockoutFor(failures: Int): Long {
            val doublings = (failures - FREE_ATTEMPTS).coerceIn(0, MAX_DOUBLINGS)
            return (FIRST_LOCKOUT_MS shl doublings).coerceAtMost(MAX_LOCKOUT_MS)
        }

        const val BYTE_MASK = 0xFF
        const val HEX_RADIX = 16

        fun ByteArray.toHex(): String =
            joinToString("") { (it.toInt() and BYTE_MASK).toString(HEX_RADIX).padStart(2, '0') }
    }
}

@Serializable
internal data class KidsModeRecord(
    val salt: String,
    @SerialName("pin_hash") val pinHash: String,
    val failures: Int = 0,
    @SerialName("locked_until") val lockedUntil: Long = 0L,
)
