package eu.darken.bluemusic.devices.ui.config.components

import android.content.Context
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.input.InputModeManager
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.TouchInjectionScope
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.click
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isToggleable
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import eu.darken.bluemusic.R
import eu.darken.bluemusic.common.compose.PreviewWrapper
import io.kotest.matchers.shouldBe
import org.junit.Test
import testhelpers.compose.BaseComposeRobolectricTest

// Covers ToggleCardHeader inside a real card.
class VolumeLimitCardTest : BaseComposeRobolectricTest() {

    private val context: Context get() = ApplicationProvider.getApplicationContext()
    private val title get() = context.getString(R.string.devices_device_config_volume_limit_label)
    private val description get() = context.getString(R.string.devices_device_config_volume_limit_desc)
    private val badgeText
        get() = "${context.getString(R.string.common_upgrade_required_label)}, " +
            context.getString(R.string.upgrade_badge_label)

    private var cardClicks = 0
    private var toggles = 0
    private var upgrades = 0
    private lateinit var inputModeManager: InputModeManager

    private fun setContent(checked: Boolean, isPro: Boolean) {
        composeRule.setContent {
            inputModeManager = LocalInputModeManager.current
            PreviewWrapper {
                VolumeLimitCard(
                    isEnabled = checked,
                    isProVersion = isPro,
                    summaries = emptyList(),
                    onCardClick = { cardClicks++ },
                    onToggle = { toggles++ },
                    onUpgrade = { upgrades++ },
                )
            }
        }
    }

    private val header get() = composeRule.onNode(hasText(title))
    private val body get() = composeRule.onNode(hasText(description))
    private val buttonRole = SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Button)
    private val switchRole = SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Switch)
    private val noContentDescription = SemanticsMatcher.keyNotDefined(SemanticsProperties.ContentDescription)

    private fun headerTexts() = header.fetchSemanticsNode().config[SemanticsProperties.Text].map { it.text }

    // Tap points inside the header: on the title, and on the 48dp switch target that ends 16dp before the edge.
    private val onTitle: TouchInjectionScope.() -> Unit = { click(Offset(24.dp.toPx(), centerY)) }
    private val onSwitch: TouchInjectionScope.() -> Unit = { click(Offset(width - 40.dp.toPx(), centerY)) }

    @Test
    fun `an unlocked header is the only switch and reads just its title`() {
        setContent(checked = true, isPro = true)

        composeRule.onAllNodes(hasText(title) or hasContentDescription(title)).assertCountEquals(1)
        composeRule.onAllNodes(isToggleable()).assertCountEquals(1)
        header.assert(isToggleable() and switchRole).assertIsOn()
            .assert(noContentDescription)
            .assert(SemanticsMatcher.keyNotDefined(SemanticsProperties.StateDescription))
        headerTexts() shouldBe listOf(title)

        header.performSemanticsAction(SemanticsActions.OnClick)
        composeRule.runOnIdle {
            toggles shouldBe 1
            cardClicks shouldBe 0
        }
    }

    @Test
    fun `a locked header reads title and badge with its state and opens the upgrade`() {
        setContent(checked = false, isPro = false)

        composeRule.onAllNodes(isToggleable()).assertCountEquals(0)
        composeRule.onAllNodes(buttonRole).assertCountEquals(1)
        composeRule.onAllNodes(hasText(title) or hasContentDescription(title)).assertCountEquals(1)
        header.assert(buttonRole)
            .assert(noContentDescription)
            .assert(
                SemanticsMatcher.expectValue(
                    SemanticsProperties.StateDescription,
                    context.getString(R.string.common_switch_state_off),
                )
            )
        headerTexts() shouldBe listOf(title, badgeText)
        header.fetchSemanticsNode().config[SemanticsActions.OnClick].label shouldBe
            context.getString(R.string.general_upgrade_action)

        header.performSemanticsAction(SemanticsActions.OnClick)
        composeRule.runOnIdle {
            upgrades shouldBe 1
            toggles shouldBe 0
            cardClicks shouldBe 0
        }
    }

    @Test
    fun `a locked header that is on says so`() {
        setContent(checked = true, isPro = false)

        header.assert(
            SemanticsMatcher.expectValue(
                SemanticsProperties.StateDescription,
                context.getString(R.string.common_switch_state_on),
            )
        )
    }

    @Test
    fun `the card body is its own stop without the title`() {
        setContent(checked = false, isPro = false)

        body.assert(SemanticsMatcher.keyIsDefined(SemanticsActions.OnClick))
        body.assert(!hasText(title))
        body.performSemanticsAction(SemanticsActions.OnClick)

        composeRule.runOnIdle {
            cardClicks shouldBe 1
        }
    }

    @Test
    fun `a finger toggles only on the switch, the title opens the card`() {
        setContent(checked = false, isPro = true)

        header.assertIsOff().performTouchInput(onTitle)
        composeRule.runOnIdle {
            cardClicks shouldBe 1
            toggles shouldBe 0
        }

        header.performTouchInput(onSwitch)
        composeRule.runOnIdle {
            cardClicks shouldBe 1
            toggles shouldBe 1
        }
    }

    @Test
    fun `a finger on a locked switch opens the upgrade and never toggles`() {
        setContent(checked = false, isPro = false)

        header.performTouchInput(onSwitch)
        composeRule.runOnIdle {
            upgrades shouldBe 1
            toggles shouldBe 0
            cardClicks shouldBe 0
        }

        header.performTouchInput(onTitle)
        composeRule.runOnIdle {
            cardClicks shouldBe 1
            upgrades shouldBe 1
        }
    }

    @Test
    fun `keyboard focus on the switch is announced on the header`() {
        setContent(checked = false, isPro = true)
        composeRule.runOnIdle { inputModeManager.requestInputMode(InputMode.Keyboard) }

        header.performSemanticsAction(SemanticsActions.RequestFocus)

        header.assertIsFocused()
    }
}
