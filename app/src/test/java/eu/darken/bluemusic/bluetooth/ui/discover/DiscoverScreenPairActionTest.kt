package eu.darken.bluemusic.bluetooth.ui.discover

import android.app.Application
import android.provider.Settings
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import eu.darken.bluemusic.R
import eu.darken.bluemusic.bluetooth.core.MockDevice
import eu.darken.bluemusic.bluetooth.core.SourceDevice
import eu.darken.bluemusic.bluetooth.core.speaker.FakeSpeakerDevice
import eu.darken.bluemusic.common.compose.PreviewWrapper
import io.kotest.matchers.shouldBe
import org.junit.Test
import org.robolectric.Shadows.shadowOf
import testhelpers.compose.BaseComposeRobolectricTest

class DiscoverScreenPairActionTest : BaseComposeRobolectricTest() {

    private val application: Application
        get() = ApplicationProvider.getApplicationContext()

    private val pairAction: String
        get() = application.getString(R.string.discover_pair_new_device_action)

    private val speaker = FakeSpeakerDevice(label = "Device speaker", isConnected = true)

    private fun setScreen(devices: List<SourceDevice>) {
        composeRule.setContent {
            PreviewWrapper {
                DiscoverScreen(
                    state = DiscoverViewModel.State(devices = devices),
                    onDeviceSelected = {},
                    onNavigateBack = {},
                )
            }
        }
    }

    @Test
    fun `only the phone speaker listed shows the pair action`() {
        setScreen(listOf(speaker))

        composeRule.onNodeWithText("Device speaker").assertIsDisplayed()
        composeRule.onNodeWithText(pairAction).assertIsDisplayed()
    }

    @Test
    fun `a bluetooth device next to the speaker hides the pair action`() {
        setScreen(listOf(speaker, MockDevice(label = "Headset")))

        composeRule.onNodeWithText("Headset").assertIsDisplayed()
        composeRule.onNodeWithText(pairAction).assertDoesNotExist()
    }

    @Test
    fun `tapping the pair action opens bluetooth settings`() {
        setScreen(listOf(speaker))

        composeRule.onNodeWithText(pairAction).performClick()

        shadowOf(application).nextStartedActivity!!.action shouldBe Settings.ACTION_BLUETOOTH_SETTINGS
    }
}
