package eu.darken.bluemusic.common.permissions

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.booleanPreferencesKey
import eu.darken.bluemusic.common.datastore.value
import io.kotest.matchers.shouldBe
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import testhelpers.BaseTest
import java.io.File

class PermissionRequestHistoryTest : BaseTest() {

    @Test
    fun `asked-once flags default to false and persist per permission`(@TempDir tempDir: File) = runTest {
        val dataStore = PreferenceDataStoreFactory.create(
            scope = backgroundScope,
            produceFile = { File(tempDir, "permission_requests.preferences_pb") },
        )
        val history = PermissionRequestHistory(dataStore)

        history.askedOnce(RuntimePermission.BLUETOOTH).value() shouldBe false
        history.askedOnce(RuntimePermission.NOTIFICATIONS).value() shouldBe false

        history.askedOnce(RuntimePermission.BLUETOOTH).value(true)

        history.askedOnce(RuntimePermission.BLUETOOTH).value() shouldBe true
        history.askedOnce(RuntimePermission.NOTIFICATIONS).value() shouldBe false
        dataStore.data.first()[booleanPreferencesKey("permissions.bluetooth.asked")] shouldBe true
        dataStore.data.first()[booleanPreferencesKey("permissions.notifications.asked")] shouldBe null
    }
}
