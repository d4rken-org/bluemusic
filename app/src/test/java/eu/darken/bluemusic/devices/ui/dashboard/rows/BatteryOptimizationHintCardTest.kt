package eu.darken.bluemusic.devices.ui.dashboard.rows

import android.content.Context
import android.content.Intent
import androidx.compose.ui.test.onNodeWithText
import androidx.test.core.app.ApplicationProvider
import eu.darken.bluemusic.R
import eu.darken.bluemusic.common.compose.PreviewWrapper
import org.junit.Test
import testhelpers.compose.BaseComposeRobolectricTest

class BatteryOptimizationHintCardTest : BaseComposeRobolectricTest() {

    private val context: Context
        get() = ApplicationProvider.getApplicationContext()

    private val steps: String
        get() = context.getString(R.string.battery_optimization_hint_steps, context.getString(R.string.app_name))

    private fun setCard(isRequired: Boolean) {
        composeRule.setContent {
            PreviewWrapper {
                BatteryOptimizationHintCard(intent = Intent(), onDismiss = {}, isRequired = isRequired)
            }
        }
    }

    @Test
    fun `the optional card gives the reason and the steps with the app name`() {
        setCard(isRequired = false)

        composeRule.onNodeWithText(
            context.getString(R.string.battery_optimization_hint_reason) + "\n\n" + steps
        ).assertExists()
    }

    @Test
    fun `the required card keeps its message and adds the steps`() {
        setCard(isRequired = true)

        composeRule.onNodeWithText(
            context.getString(R.string.battery_optimization_required_message) + "\n\n" + steps
        ).assertExists()
    }
}
