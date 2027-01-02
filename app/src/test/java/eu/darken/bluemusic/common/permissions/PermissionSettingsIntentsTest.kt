package eu.darken.bluemusic.common.permissions

import android.app.Application
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.test.core.app.ApplicationProvider
import io.kotest.matchers.shouldBe
import io.mockk.mockk
import kotlinx.coroutines.test.TestScope
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import testhelpers.BaseTest
import testhelpers.TestApplication

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], application = TestApplication::class)
class PermissionSettingsIntentsTest : BaseTest() {

    private val application: Application
        get() = ApplicationProvider.getApplicationContext()

    private fun tracker() = PermissionStateTracker(
        context = application,
        permissionHelper = mockk(),
        requestHistory = PermissionRequestHistory(FakePreferencesDataStore()),
        appScope = TestScope(),
    )

    private val packageUri: Uri
        get() = Uri.fromParts("package", application.packageName, null)

    private fun Intent.isNewTask() = flags and Intent.FLAG_ACTIVITY_NEW_TASK != 0

    @Test
    fun `bluetooth opens app details, then general settings`() {
        val intents = tracker().settingsIntents(RuntimePermission.BLUETOOTH)

        intents.map { it.action } shouldBe listOf(
            Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
            Settings.ACTION_SETTINGS,
        )
        intents[0].data shouldBe packageUri
        intents[1].data shouldBe null
        intents.all { it.isNewTask() } shouldBe true
    }

    @Test
    fun `notifications open app notification settings, then app details, then general settings`() {
        val intents = tracker().settingsIntents(RuntimePermission.NOTIFICATIONS)

        intents.map { it.action } shouldBe listOf(
            Settings.ACTION_APP_NOTIFICATION_SETTINGS,
            Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
            Settings.ACTION_SETTINGS,
        )
        intents[0].getStringExtra(Settings.EXTRA_APP_PACKAGE) shouldBe application.packageName
        intents[1].data shouldBe packageUri
        intents[2].data shouldBe null
        intents.all { it.isNewTask() } shouldBe true
    }
}
