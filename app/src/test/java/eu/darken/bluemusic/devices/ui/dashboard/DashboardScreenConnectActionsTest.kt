package eu.darken.bluemusic.devices.ui.dashboard

import android.content.Context
import android.provider.Settings
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import eu.darken.bluemusic.R
import eu.darken.bluemusic.bluetooth.core.MockDevice
import eu.darken.bluemusic.common.compose.PreviewWrapper
import io.kotest.matchers.shouldBe
import org.junit.Test
import testhelpers.compose.BaseComposeRobolectricTest

class DashboardScreenConnectActionsTest : BaseComposeRobolectricTest() {

    private val context: Context
        get() = ApplicationProvider.getApplicationContext()

    private fun text(id: Int): String = context.getString(id)

    private fun setScreen(isBlocked: Boolean, onDeviceAction: (DashboardAction) -> Unit = {}) {
        val state = DashboardViewModel.State(
            isBluetoothEnabled = true,
            hasBluetoothPermission = true,
            hasStoredConfigs = true,
            devicesWithApps = listOf(
                DashboardViewModel.DeviceWithApps(
                    device = MockDevice().toManagedDevice(),
                    isConnectActionBlocked = isBlocked,
                )
            ),
        )
        composeRule.setContent {
            PreviewWrapper {
                DevicesScreen(
                    state = state,
                    onAddDevice = {},
                    onDeviceConfig = {},
                    onDeviceAction = onDeviceAction,
                    onNavigateToSettings = {},
                    onNavigateToUpgrade = {},
                )
            }
        }
    }

    @Test
    fun `a blocked device's banner asks to fix its connect actions`() {
        val actions = mutableListOf<DashboardAction>()
        setScreen(isBlocked = true, onDeviceAction = { actions.add(it) })

        composeRule.onNodeWithText(text(R.string.devices_connect_actions_blocked_title)).performClick()

        actions shouldBe listOf(DashboardAction.FixConnectActions)
    }

    @Test
    fun `a device that isn't blocked shows no banner`() {
        setScreen(isBlocked = false)

        composeRule.onNodeWithText(text(R.string.devices_connect_actions_blocked_title)).assertDoesNotExist()
    }

    @Test
    fun `the fix opens the overlay permission screen, else the settings root`() {
        val intents = overlaySettingsIntents()

        intents.map { it.action } shouldBe listOf(
            Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
            Settings.ACTION_SETTINGS,
        )
        intents.map { it.data } shouldBe listOf(null, null)
    }
}
