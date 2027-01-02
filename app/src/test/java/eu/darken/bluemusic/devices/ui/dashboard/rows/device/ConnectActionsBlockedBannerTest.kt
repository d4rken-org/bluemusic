package eu.darken.bluemusic.devices.ui.dashboard.rows.device

import android.content.Context
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import eu.darken.bluemusic.R
import eu.darken.bluemusic.bluetooth.core.MockDevice
import eu.darken.bluemusic.common.compose.PreviewWrapper
import io.kotest.matchers.shouldBe
import org.junit.Test
import testhelpers.compose.BaseComposeRobolectricTest

class ConnectActionsBlockedBannerTest : BaseComposeRobolectricTest() {

    private val context: Context
        get() = ApplicationProvider.getApplicationContext()

    private fun text(id: Int): String = context.getString(id)

    /** Not active and not the only device, so the card starts collapsed. */
    private fun setItem(
        onFixConnectActions: (() -> Unit)? = null,
        onLinkCompanion: (() -> Unit)? = null,
    ) {
        composeRule.setContent {
            PreviewWrapper {
                ManagedDeviceItem(
                    device = MockDevice().toManagedDevice(isConnected = false),
                    onDeviceAction = {},
                    onNavigateToConfig = {},
                    isOnlyDevice = false,
                    onLinkCompanion = onLinkCompanion,
                    onFixConnectActions = onFixConnectActions,
                )
            }
        }
    }

    @Test
    fun `a blocked device shows the banner with its footnote`() {
        setItem(onFixConnectActions = {})

        composeRule.onNodeWithText(text(R.string.devices_connect_actions_blocked_title)).assertIsDisplayed()
        composeRule.onNodeWithText(text(R.string.devices_connect_actions_blocked_message)).assertExists()
        composeRule.onNodeWithText(text(R.string.android10_applaunch_oem_hint)).assertExists()
    }

    @Test
    fun `without a fix there is no banner`() {
        setItem(onFixConnectActions = null)

        composeRule.onNodeWithText(text(R.string.devices_connect_actions_blocked_title)).assertDoesNotExist()
        composeRule.onNodeWithText(text(R.string.android10_applaunch_oem_hint)).assertDoesNotExist()
    }

    @Test
    fun `the banner shows next to the companion link banner`() {
        setItem(onFixConnectActions = {}, onLinkCompanion = {})

        composeRule.onNodeWithText(text(R.string.companion_link_banner_title)).assertExists()
        composeRule.onNodeWithText(text(R.string.devices_connect_actions_blocked_title)).assertExists()
    }

    @Test
    fun `tapping the banner fixes without expanding the card`() {
        var fixes = 0
        setItem(onFixConnectActions = { fixes++ })
        composeRule.onNodeWithText(text(R.string.general_configure_action)).assertDoesNotExist()

        composeRule.onNodeWithText(text(R.string.devices_connect_actions_blocked_title)).performClick()

        composeRule.runOnIdle { fixes shouldBe 1 }
        composeRule.onNodeWithText(text(R.string.general_configure_action)).assertDoesNotExist()
    }
}
