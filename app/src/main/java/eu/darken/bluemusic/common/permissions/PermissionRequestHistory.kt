package eu.darken.bluemusic.common.permissions

import android.content.Context
import androidx.annotation.VisibleForTesting
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import dagger.hilt.android.qualifiers.ApplicationContext
import eu.darken.bluemusic.common.datastore.DataStoreValue
import eu.darken.bluemusic.common.datastore.createValue
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Installation-local record of which permissions were requested before.
 * Lives under `noBackupFilesDir` so Auto Backup never restores it onto another install.
 */
@Singleton
class PermissionRequestHistory @VisibleForTesting internal constructor(
    dataStore: DataStore<Preferences>,
) {

    @Inject
    constructor(@ApplicationContext context: Context) : this(
        PreferenceDataStoreFactory.create(produceFile = { File(context.noBackupFilesDir, FILE_NAME) })
    )

    private val bluetoothAsked = dataStore.createValue("permissions.bluetooth.asked", false)
    private val notificationsAsked = dataStore.createValue("permissions.notifications.asked", false)

    fun askedOnce(permission: RuntimePermission): DataStoreValue<Boolean> = when (permission) {
        RuntimePermission.BLUETOOTH -> bluetoothAsked
        RuntimePermission.NOTIFICATIONS -> notificationsAsked
    }

    companion object {
        private const val FILE_NAME = "permission_requests.preferences_pb"
    }
}
