package eu.darken.bluemusic.common.settings

import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertWidthIsAtLeast
import androidx.compose.ui.test.isToggleable
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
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
