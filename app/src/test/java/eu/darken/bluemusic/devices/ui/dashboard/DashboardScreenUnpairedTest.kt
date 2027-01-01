package eu.darken.bluemusic.devices.ui.dashboard

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import eu.darken.bluemusic.R
import eu.darken.bluemusic.bluetooth.core.MockDevice
import eu.darken.bluemusic.common.compose.PreviewWrapper
import io.kotest.matchers.shouldBe
import org.junit.Test
import testhelpers.compose.BaseComposeRobolectricTest
import java.time.Instant

class DashboardScreenUnpairedTest : BaseComposeRobolectricTest() {

    private val context: Context
        get() = ApplicationProvider.getApplicationContext()

    private val unpaired = DashboardViewModel.UnpairedConfig(
        address = "11:22:33:44:55:66",
        label = "Car stereo",
        lastConnected = Instant.EPOCH,
    )

    private fun state(
        unpairedConfigs: List<DashboardViewModel.UnpairedConfig> = listOf(unpaired),
        withPaired: Boolean = false,
    ) = DashboardViewModel.State(
        devicesWithApps = if (withPaired) {
            listOf(DashboardViewModel.DeviceWithApps(MockDevice().toManagedDevice(isConnected = true)))
        } else {
            emptyList()
        },
        unpairedConfigs = unpairedConfigs,
        isBluetoothEnabled = true,
        hasBluetoothPermission = true,
    )

    private fun setScreen(
        state: () -> DashboardViewModel.State,
        onDeviceAction: (DashboardAction) -> Unit = {},
    ) {
        composeRule.setContent {
            PreviewWrapper {
                DevicesScreen(
                    state = state(),
                    onAddDevice = {},
                    onDeviceConfig = {},
                    onDeviceAction = onDeviceAction,
                    onNavigateToSettings = {},
                    onNavigateToUpgrade = {},
                    onRequestBluetoothPermission = {},
                )
            }
        }
    }

    private val forget: String get() = context.getString(R.string.devices_device_config_remove_device_action)
    private val dialogConfirm get() = hasText(forget) and hasAnyAncestor(isDialog())

    @Test
    fun `only unpaired configs show the section and the add button, not the empty card`() {
        setScreen({ state() })

        composeRule.onNodeWithText(context.getString(R.string.devices_unpaired_section_title)).assertIsDisplayed()
        composeRule.onNodeWithText("Car stereo").assertIsDisplayed()
        composeRule.onNodeWithText(context.getString(R.string.label_no_devices_title)).assertDoesNotExist()
        composeRule.onNodeWithContentDescription(context.getString(R.string.label_add_device)).assertIsDisplayed()
    }

    @Test
    fun `the section stays hidden without unpaired configs`() {
        setScreen({ state(unpairedConfigs = emptyList(), withPaired = true) })

        composeRule.onNodeWithText(context.getString(R.string.devices_unpaired_section_title)).assertDoesNotExist()
    }

    @Test
    fun `cancelling the dialog forgets nothing`() {
        val actions = mutableListOf<DashboardAction>()
        setScreen({ state() }, onDeviceAction = { actions.add(it) })

        composeRule.onNodeWithText(forget).performClick()
        composeRule.onNodeWithText(context.getString(R.string.action_cancel)).performClick()

        composeRule.onNode(dialogConfirm).assertDoesNotExist()
        actions shouldBe emptyList()
    }

    @Test
    fun `confirming the dialog forgets that address`() {
        val actions = mutableListOf<DashboardAction>()
        setScreen({ state() }, onDeviceAction = { actions.add(it) })

        composeRule.onNodeWithText(forget).performClick()
        composeRule.onNode(dialogConfirm).performClick()

        actions shouldBe listOf(DashboardAction.ForgetUnpaired(unpaired.address))
    }

    @Test
    fun `the dialog closes when the entry leaves the list`() {
        var current by mutableStateOf(state())
        setScreen({ current })

        composeRule.onNodeWithText(forget).performClick()
        composeRule.onNode(dialogConfirm).assertIsDisplayed()

        current = state(unpairedConfigs = emptyList())
        composeRule.waitForIdle()

        composeRule.onNode(dialogConfirm).assertDoesNotExist()

        current = state()
        composeRule.waitForIdle()

        composeRule.onNode(dialogConfirm).assertDoesNotExist()
    }
}
