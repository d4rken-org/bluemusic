package eu.darken.bluemusic.common.settings

import android.content.Context
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.twotone.Notifications
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.click
import androidx.compose.ui.test.hasClickAction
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
    private var upgrades = 0

    private fun setContent(
        checked: Boolean,
        enabled: Boolean = true,
        requiresUpgrade: Boolean = false,
        withUpgradeHandler: Boolean = true,
    ) {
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
                    onUpgrade = if (withUpgradeHandler) ({ upgrades++ }) else null,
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

    private val buttonRole = SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Button)
    private val switchRole = SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Switch)

    private val badgeText: String
        get() {
            val context = ApplicationProvider.getApplicationContext<Context>()
            return "${context.getString(R.string.common_upgrade_required_label)}, " +
                context.getString(R.string.upgrade_badge_label)
        }

    @Test
    fun `a locked row that is off is a button that opens the upgrade and never turns on`() {
        setContent(checked = false, requiresUpgrade = true)

        composeRule.onAllNodes(isToggleable()).assertCountEquals(0)
        composeRule.onNode(hasClickAction() and buttonRole).assertIsEnabled().performClick()

        composeRule.runOnIdle {
            upgrades shouldBe 1
            changes.shouldBeEmpty()
        }
    }

    @Test
    fun `a locked row that is off never turns on without an upgrade handler`() {
        setContent(checked = false, requiresUpgrade = true, withUpgradeHandler = false)

        composeRule.onNode(hasClickAction() and buttonRole).performClick()

        composeRule.runOnIdle {
            changes.shouldBeEmpty()
        }
    }

    @Test
    fun `a locked row that is on is still a button that only opens the upgrade`() {
        setContent(checked = true, requiresUpgrade = true)

        composeRule.onAllNodes(isToggleable()).assertCountEquals(0)
        composeRule.onNode(hasClickAction() and buttonRole).performClick()

        composeRule.runOnIdle {
            upgrades shouldBe 1
            changes.shouldBeEmpty()
        }
    }

    @Test
    fun `TalkBack hears the state a locked row is in`() {
        setContent(checked = true, requiresUpgrade = true)

        val context = ApplicationProvider.getApplicationContext<Context>()
        composeRule.onNode(hasClickAction()).assert(
            SemanticsMatcher.expectValue(
                SemanticsProperties.StateDescription,
                context.getString(R.string.common_switch_state_on),
            )
        )
    }

    @Test
    fun `an unlocked row leaves its state to the switch semantics`() {
        setContent(checked = true)

        composeRule.onNode(isToggleable()).assert(SemanticsMatcher.keyNotDefined(SemanticsProperties.StateDescription))
    }

    @Test
    fun `TalkBack reads a locked row as title, badge, description`() {
        setContent(checked = false, requiresUpgrade = true)

        val texts = composeRule.onNode(hasClickAction()).fetchSemanticsNode()
            .config[SemanticsProperties.Text].map { it.text }
        texts shouldBe listOf("Extra notification", badgeText, "Shows a second notification")
    }
}
