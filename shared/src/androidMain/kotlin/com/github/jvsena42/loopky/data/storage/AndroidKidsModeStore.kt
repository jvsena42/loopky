package com.github.jvsena42.loopky.data.storage

import android.content.Context
import com.liftric.kvault.KVault
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

class AndroidKidsModeStore(context: Context) : KidsModeStore {
    private val vault: KVault? = openVaultOrNull(context, SECRETS_SERVICE_NAME)

    override fun read(): String? = vault.stringOrNull(KIDS_MODE_STORAGE_KEY)

    override suspend fun write(record: String) {
        withContext(Dispatchers.IO) { vault?.set(KIDS_MODE_STORAGE_KEY, record) }
    }

    override suspend fun clear() {
        withContext(Dispatchers.IO) { vault?.deleteObject(KIDS_MODE_STORAGE_KEY) }
    }
}
