package eu.darken.bluemusic.common.settings

import android.content.Context
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.twotone.Notifications
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.click
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isToggleable
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.test.core.app.ApplicationProvider
import eu.darken.bluemusic.R
import eu.darken.bluemusic.common.compose.PreviewWrapper
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.shouldBe
import org.junit.Test
import testhelpers.compose.BaseComposeRobolectricTest

class SettingsSwitchItemTest : BaseComposeRobolectricTest() {

    private val changes = mutableListOf<Boolean>()

    private fun setContent(checked: Boolean, enabled: Boolean = true, requiresUpgrade: Boolean = false) {
        composeRule.setContent {
            PreviewWrapper {
                SettingsSwitchItem(
                    icon = Icons.TwoTone.Notifications,
                    title = "Extra notification",
                    subtitle = "Shows a second notification",
                    checked = checked,
                    onCheckedChange = { changes += it },
                    enabled = enabled,
                    requiresUpgrade = requiresUpgrade,
                )
            }
        }
    }

    @Test
    fun `tapping an off row turns it on once`() {
        setContent(checked = false)

        composeRule.onNode(isToggleable()).assertIsOff().performClick()

        composeRule.runOnIdle {
            changes shouldBe listOf(true)
        }
    }

    @Test
    fun `tapping an on row turns it off once`() {
        setContent(checked = true)

        composeRule.onNode(isToggleable()).assertIsOn().performClick()

        composeRule.runOnIdle {
            changes shouldBe listOf(false)
        }
    }

    @Test
    fun `the whole row is the single switch target`() {
        setContent(checked = true)

        composeRule.onAllNodes(isToggleable()).assertCountEquals(1)

        val switchRole = SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Switch)
        val row = isToggleable() and switchRole and
            hasText("Extra notification") and
            hasText("Shows a second notification")
        composeRule.onNode(row).assertExists()
    }

    @Test
    fun `a disabled row ignores taps`() {
        setContent(checked = false, enabled = false)

        composeRule.onNode(isToggleable())
            .assertIsNotEnabled()
            .performTouchInput { click() }

        composeRule.runOnIdle {
            changes.shouldBeEmpty()
        }
    }

    @Test
    fun `a locked row is a plain button that hands the tap on instead of a switch`() {
        setContent(checked = true, requiresUpgrade = true)

        composeRule.onAllNodes(isToggleable()).assertCountEquals(0)

        val context = ApplicationProvider.getApplicationContext<Context>()
        val badge = "${context.getString(R.string.common_upgrade_required_label)}, " +
            context.getString(R.string.upgrade_badge_label)
        val buttonRole = SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Button)
        val row = hasClickAction() and buttonRole and
            hasText("Extra notification") and
            hasText("Shows a second notification") and
            hasContentDescription(badge)
        composeRule.onNode(row).assertIsEnabled().performClick()

        composeRule.runOnIdle {
            changes shouldBe listOf(false)
        }
    }
}
