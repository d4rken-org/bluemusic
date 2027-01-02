package eu.darken.bluemusic.common.permissions

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.emptyPreferences
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import java.io.IOException

internal class FakePreferencesDataStore : DataStore<Preferences> {
    val stored = MutableStateFlow(emptyPreferences())
    var failReads = false
    var failWrites = false
    var writeAttempts = 0
        private set

    override val data: Flow<Preferences> = flow {
        if (failReads) throw IOException("Read failed")
        emitAll(stored)
    }

    override suspend fun updateData(transform: suspend (t: Preferences) -> Preferences): Preferences {
        writeAttempts++
        if (failWrites) throw IOException("Write failed")
        return transform(stored.value).also { stored.value = it }
    }
}
