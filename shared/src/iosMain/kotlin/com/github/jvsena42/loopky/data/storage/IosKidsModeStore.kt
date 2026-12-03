package com.github.jvsena42.loopky.data.storage

import com.liftric.kvault.KVault
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

class IosKidsModeStore : KidsModeStore {
    private val vault: KVault = KVault(serviceName = SECRETS_SERVICE_NAME, accessGroup = null)

    override fun read(): String? = vault.string(KIDS_MODE_STORAGE_KEY)

    override suspend fun write(record: String) {
        withContext(Dispatchers.Default) { vault.set(KIDS_MODE_STORAGE_KEY, record) }
    }

    override suspend fun clear() {
        withContext(Dispatchers.Default) { vault.deleteObject(KIDS_MODE_STORAGE_KEY) }
    }
}
