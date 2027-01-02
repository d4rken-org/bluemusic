package eu.darken.bluemusic.devices.ui.dashboard

import android.content.Context
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasProgressBarRangeInfo
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import eu.darken.bluemusic.R
import eu.darken.bluemusic.bluetooth.core.MockDevice
import eu.darken.bluemusic.common.compose.PreviewWrapper
import eu.darken.bluemusic.common.permissions.PermissionState
import eu.darken.bluemusic.common.permissions.RuntimePermission
import io.kotest.matchers.shouldBe
import org.junit.Test
import testhelpers.compose.BaseComposeRobolectricTest

class DashboardScreenTopCardTest : BaseComposeRobolectricTest() {

    private val context: Context
        get() = ApplicationProvider.getApplicationContext()

    private fun text(id: Int): String = context.getString(id)

    private fun noPermission(permission: PermissionState, hasStoredConfigs: Boolean = false) = DashboardViewModel.State(
        isBluetoothEnabled = true,
        hasBluetoothPermission = false,
        bluetoothPermission = permission,
        hasStoredConfigs = hasStoredConfigs,
    )

    private fun setScreen(
        state: DashboardViewModel.State,
        onAddDevice: () -> Unit = {},
        onDeviceAction: (DashboardAction) -> Unit = {},
    ) {
        composeRule.setContent {
            PreviewWrapper {
                DevicesScreen(
                    state = state,
                    onAddDevice = onAddDevice,
                    onDeviceConfig = {},
                    onDeviceAction = onDeviceAction,
                    onNavigateToSettings = {},
                    onNavigateToUpgrade = {},
                )
            }
        }
    }

    @Test
    fun `add-first-device card - can ask requests the permission`() {
        val actions = mutableListOf<DashboardAction>()
        setScreen(noPermission(PermissionState.CAN_ASK), onDeviceAction = { actions.add(it) })

        composeRule.onNodeWithText(text(R.string.dashboard_add_device_title)).assertIsDisplayed()
        composeRule.onNodeWithText(text(R.string.dashboard_add_device_permission_message)).assertIsDisplayed()
        composeRule.onNodeWithText(text(R.string.action_grant_bluetooth_access)).performClick()

        actions shouldBe listOf(DashboardAction.RequestPermission(RuntimePermission.BLUETOOTH))
    }

    @Test
    fun `add-first-device card - rationale explains and requests again`() {
        setScreen(noPermission(PermissionState.CAN_ASK_RATIONALE))

        composeRule.onNodeWithText(text(R.string.dashboard_add_device_title)).assertIsDisplayed()
        composeRule.onNodeWithText(text(R.string.bluetooth_permission_rationale_message)).assertIsDisplayed()
        composeRule.onNodeWithText(text(R.string.action_grant_bluetooth_access)).assertIsDisplayed()
    }

    @Test
    fun `add-first-device card - blocked opens the app settings`() {
        val actions = mutableListOf<DashboardAction>()
        setScreen(noPermission(PermissionState.BLOCKED), onDeviceAction = { actions.add(it) })

        composeRule.onNodeWithText(text(R.string.dashboard_add_device_title)).assertIsDisplayed()
        composeRule.onNodeWithText(text(R.string.permission_blocked_settings_message)).assertIsDisplayed()
        composeRule.onNodeWithText(text(R.string.bluetooth_permission_settings_path)).assertIsDisplayed()
        composeRule.onNodeWithText(text(R.string.action_grant_bluetooth_access)).assertDoesNotExist()
        composeRule.onNodeWithText(text(R.string.action_open_app_settings)).performClick()

        actions shouldBe listOf(DashboardAction.OpenPermissionSettings(RuntimePermission.BLUETOOTH))
    }

    @Test
    fun `add-first-device card - bluetooth off asks to turn it on`() {
        setScreen(DashboardViewModel.State(isBluetoothEnabled = false, hasBluetoothPermission = true))

        composeRule.onNodeWithText(text(R.string.dashboard_add_device_title)).assertIsDisplayed()
        composeRule.onNodeWithText(text(R.string.dashboard_add_device_bluetooth_off_message)).assertIsDisplayed()
        composeRule.onNodeWithText(text(R.string.action_enable_bluetooth)).assertIsDisplayed()
        composeRule.onNodeWithText(text(R.string.title_bluetooth_is_off)).assertDoesNotExist()
    }

    @Test
    fun `add-first-device card - ready opens device discovery`() {
        var added = 0
        setScreen(
            DashboardViewModel.State(isBluetoothEnabled = true, hasBluetoothPermission = true),
            onAddDevice = { added++ },
        )

        composeRule.onNodeWithText(text(R.string.dashboard_add_device_title)).assertIsDisplayed()
        composeRule.onNodeWithText(text(R.string.dashboard_add_device_ready_message)).assertIsDisplayed()
        composeRule.onNodeWithText(text(R.string.label_add_device)).performClick()

        added shouldBe 1
    }

    @Test
    fun `stored configs without permission - the red card in blocked mode`() {
        val actions = mutableListOf<DashboardAction>()
        setScreen(
            noPermission(PermissionState.BLOCKED, hasStoredConfigs = true),
            onDeviceAction = { actions.add(it) },
        )

        composeRule.onNodeWithText(text(R.string.title_bluetooth_permission_required)).assertIsDisplayed()
        composeRule.onNodeWithText(text(R.string.permission_blocked_settings_message)).assertIsDisplayed()
        composeRule.onNodeWithText(text(R.string.bluetooth_permission_settings_path)).assertIsDisplayed()
        composeRule.onNodeWithText(text(R.string.dashboard_add_device_title)).assertDoesNotExist()
        composeRule.onNodeWithText(text(R.string.action_open_app_settings)).performClick()

        actions shouldBe listOf(DashboardAction.OpenPermissionSettings(RuntimePermission.BLUETOOTH))
    }

    @Test
    fun `stored configs with both lists empty - a progress indicator instead of the add card`() {
        setScreen(
            DashboardViewModel.State(
                isBluetoothEnabled = true,
                hasBluetoothPermission = true,
                hasStoredConfigs = true,
            )
        )

        composeRule.onNode(hasProgressBarRangeInfo(ProgressBarRangeInfo.Indeterminate)).assertExists()
        composeRule.onNodeWithText(text(R.string.dashboard_add_device_title)).assertDoesNotExist()
    }

    @Test
    fun `notification card - blocked explains and opens notification settings`() {
        val actions = mutableListOf<DashboardAction>()
        setScreen(
            DashboardViewModel.State(
                devicesWithApps = listOf(
                    DashboardViewModel.DeviceWithApps(MockDevice().toManagedDevice(isConnected = true))
                ),
                isBluetoothEnabled = true,
                hasBluetoothPermission = true,
                hasStoredConfigs = true,
                notificationPermission = PermissionState.BLOCKED,
                showNotificationPermissionHint = true,
            ),
            onDeviceAction = { actions.add(it) },
        )

        composeRule.onNodeWithText(text(R.string.notification_permission_hint_reason)).assertIsDisplayed()
        composeRule.onNodeWithText(text(R.string.notification_permission_blocked_message)).assertIsDisplayed()
        composeRule.onNodeWithText(text(R.string.action_grant_permission)).assertDoesNotExist()
        composeRule.onNodeWithText(text(R.string.action_open_notification_settings)).performClick()

        actions shouldBe listOf(DashboardAction.OpenPermissionSettings(RuntimePermission.NOTIFICATIONS))
    }
}
