package eu.darken.bluemusic.common.settings

import android.content.Context
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.assertWidthIsAtLeast
import androidx.compose.ui.test.isToggleable
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import eu.darken.bluemusic.R
import eu.darken.bluemusic.common.compose.PreviewWrapper
import io.kotest.matchers.shouldBe
import org.junit.Test
import testhelpers.compose.BaseComposeRobolectricTest

class CompactSwitchTest : BaseComposeRobolectricTest() {

    private val changes = mutableListOf<Boolean>()

    @Test
    fun `a standalone switch is one switch target that reports the inverted state once`() {
        composeRule.setContent {
            PreviewWrapper {
                CompactSwitch(checked = false, onCheckedChange = { changes += it })
            }
        }

        composeRule.onAllNodes(isToggleable()).assertCountEquals(1)
        composeRule.onNode(isToggleable() and SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Switch))
            .assertIsOff()
            .performClick()

        composeRule.runOnIdle {
            changes shouldBe listOf(true)
        }
    }

    @Test
    fun `a standalone switch keeps the 48dp touch target although it is drawn small`() {
        composeRule.setContent {
            PreviewWrapper {
                CompactSwitch(checked = true, onCheckedChange = {})
            }
        }

        composeRule.onNode(isToggleable())
            .assertWidthIsAtLeast(48.dp)
            .assertHeightIsAtLeast(48.dp)
    }

    private var upgrades = 0

    private fun setLocked(checked: Boolean) {
        composeRule.setContent {
            PreviewWrapper {
                CompactSwitch(
                    checked = checked,
                    onCheckedChange = { changes += it },
                    requiresUpgrade = true,
                    onUpgrade = { upgrades++ },
                )
            }
        }
    }

    @Test
    fun `a locked switch that is off opens the upgrade and never turns on`() {
        setLocked(checked = false)

        composeRule.onAllNodes(isToggleable()).assertCountEquals(0)
        composeRule.onNode(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Button))
            .assertWidthIsAtLeast(48.dp)
            .assertHeightIsAtLeast(48.dp)
            .performClick()

        composeRule.runOnIdle {
            upgrades shouldBe 1
            changes shouldBe emptyList()
        }
    }

    @Test
    fun `TalkBack hears the state a locked switch is in`() {
        setLocked(checked = false)

        val off = ApplicationProvider.getApplicationContext<Context>().getString(R.string.common_switch_state_off)
        composeRule.onNode(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Button))
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, off))
    }

    @Test
    fun `a locked switch that is on is still a button that only opens the upgrade`() {
        setLocked(checked = true)

        composeRule.onAllNodes(isToggleable()).assertCountEquals(0)
        composeRule.onNode(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Button)).performClick()

        composeRule.runOnIdle {
            upgrades shouldBe 1
            changes shouldBe emptyList()
        }
    }

    @Test
    fun `a passive switch leaves toggling to its parent`() {
        composeRule.setContent {
            PreviewWrapper {
                CompactSwitch(checked = true, onCheckedChange = null)
            }
        }

        composeRule.onAllNodes(isToggleable()).assertCountEquals(0)
    }
}
