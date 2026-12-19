package eu.darken.bluemusic.common.settings

import android.content.Context
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.twotone.Palette
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpRect
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.height
import androidx.compose.ui.unit.width
import androidx.test.core.app.ApplicationProvider
import eu.darken.bluemusic.R
import eu.darken.bluemusic.common.compose.PreviewWrapper
import io.kotest.matchers.comparables.shouldBeGreaterThan
import io.kotest.matchers.comparables.shouldBeGreaterThanOrEqualTo
import io.kotest.matchers.comparables.shouldBeLessThan
import io.kotest.matchers.floats.plusOrMinus
import io.kotest.matchers.shouldBe
import org.junit.Test
import org.robolectric.annotation.GraphicsMode
import testhelpers.compose.BaseComposeRobolectricTest

// Real text measurement: the default graphics mode fakes glyph sizes, which breaks the layout checks
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class SettingsBaseItemTest : BaseComposeRobolectricTest() {

    private val context: Context get() = ApplicationProvider.getApplicationContext()

    private val badgeDescription: String
        get() = "${context.getString(R.string.common_upgrade_required_label)}, " +
            context.getString(R.string.upgrade_badge_label)

    private fun setContent(
        title: String = TITLE,
        enabled: Boolean = true,
        requiresUpgrade: Boolean = false,
        showValueArrow: Boolean = true,
        layoutDirection: LayoutDirection = LayoutDirection.Ltr,
        fontScale: Float? = null,
        withTrailing: Boolean = false,
    ) {
        composeRule.setContent {
            val density = LocalDensity.current
            CompositionLocalProvider(
                LocalLayoutDirection provides layoutDirection,
                LocalDensity provides Density(density.density, fontScale ?: density.fontScale),
            ) {
                PreviewWrapper {
                    SettingsBaseItem(
                        title = title,
                        onClick = {},
                        modifier = Modifier.testTag(ROW),
                        icon = Icons.TwoTone.Palette,
                        subtitle = SUBTITLE,
                        value = VALUE,
                        showValueArrow = showValueArrow,
                        enabled = enabled,
                        requiresUpgrade = requiresUpgrade,
                        trailingContent = if (withTrailing) {
                            { CompactSwitch(checked = true, onCheckedChange = null) }
                        } else {
                            null
                        },
                    )
                }
            }
        }
    }

    private fun rowBounds() = composeRule.onNodeWithTag(ROW).getBoundsInRoot()
    private fun textBounds(text: String) = composeRule.onNodeWithText(text, useUnmergedTree = true).getBoundsInRoot()
    private fun badgeBounds() = composeRule.onNode(hasText(badgeDescription), useUnmergedTree = true)
        .getBoundsInRoot()

    private infix fun Dp.shouldBeAbout(expected: Dp) {
        value shouldBe (expected.value plusOrMinus 1f)
    }

    // Space between the value text and the row's end edge, after the 16dp row padding
    private fun valueEndGap(row: DpRect = rowBounds(), value: DpRect = textBounds(VALUE)) = row.right - 16.dp - value.right

    @Test
    fun `the value sits below the description and ends at the end edge, followed by the arrow`() {
        setContent()

        textBounds(VALUE).top shouldBeGreaterThanOrEqualTo textBounds(SUBTITLE).bottom
        valueEndGap() shouldBeAbout ARROW
    }

    @Test
    fun `no arrow when the row does not open a picker`() {
        setContent(showValueArrow = false)

        valueEndGap() shouldBeAbout 0.dp
    }

    @Test
    fun `no arrow on a disabled row`() {
        setContent(enabled = false)

        valueEndGap() shouldBeAbout 0.dp
    }

    @Test
    fun `no arrow on a locked row`() {
        setContent(requiresUpgrade = true)

        valueEndGap() shouldBeAbout 0.dp
    }

    @Test
    fun `in RTL the value sits at the start edge`() {
        setContent(layoutDirection = LayoutDirection.Rtl)

        val row = rowBounds()
        val value = textBounds(VALUE)
        value.left - row.left - 16.dp shouldBeAbout ARROW
        value.right shouldBeLessThan row.right - row.width / 2
    }

    @Test
    fun `at normal text size the badge is a chip with its label`() {
        setContent(requiresUpgrade = true)

        // The label is hidden from semantics; without it the chip would be about 24x18dp
        val badge = badgeBounds()
        badge.width shouldBeGreaterThan badge.height * 2
    }

    @Test
    fun `large text wraps a long title instead of truncating it and shrinks the badge to a star`() {
        setContent(title = LONG_GERMAN_TITLE, requiresUpgrade = true, fontScale = 2f)

        val layouts = mutableListOf<TextLayoutResult>()
        composeRule.onNodeWithText(LONG_GERMAN_TITLE, useUnmergedTree = true)
            .performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(layouts) shouldBe true }
        val title = layouts.single()
        title.hasVisualOverflow shouldBe false
        title.lineCount shouldBeGreaterThan 1

        val badge = badgeBounds()
        badge.width shouldBeAbout badge.height
    }

    @Test
    fun `a plain row is not announced as a button`() {
        setContent()

        composeRule.onNodeWithTag(ROW).fetchSemanticsNode().config
            .getOrNull(SemanticsProperties.Role) shouldBe null
    }

    @Test
    fun `a locked row is announced as a button`() {
        setContent(requiresUpgrade = true)

        composeRule.onNodeWithTag(ROW).fetchSemanticsNode().config
            .getOrNull(SemanticsProperties.Role) shouldBe Role.Button
    }

    /** Vertical center of each line-1 element minus the center of the title's first line, in px. */
    private fun offsetsFromFirstTitleLine(title: String): List<Float> {
        val layouts = mutableListOf<TextLayoutResult>()
        val titleNode = composeRule.onNodeWithText(title, useUnmergedTree = true)
        titleNode.performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(layouts) shouldBe true }
        val layout = layouts.single()
        if (title == LONG_GERMAN_TITLE) layout.lineCount shouldBeGreaterThan 1
        val lineCenter = titleNode.fetchSemanticsNode().positionInRoot.y + (layout.getLineTop(0) + layout.getLineBottom(0)) / 2
        return listOf(
            composeRule.onNodeWithTag(SETTINGS_ICON_TAG, useUnmergedTree = true),
            composeRule.onNode(hasText(badgeDescription), useUnmergedTree = true),
            composeRule.onNodeWithTag(SETTINGS_TRAILING_TAG, useUnmergedTree = true),
        ).map { it.fetchSemanticsNode().boundsInRoot.center.y - lineCenter }
    }

    @Test
    fun `icon, badge and switch center on the first line of a wrapped title`() {
        setContent(title = LONG_GERMAN_TITLE, requiresUpgrade = true, fontScale = 2f, withTrailing = true)

        offsetsFromFirstTitleLine(LONG_GERMAN_TITLE).forEach { it shouldBe (0f plusOrMinus composeRule.density.density) }
    }

    @Test
    fun `icon, badge and switch center on a short title`() {
        setContent(requiresUpgrade = true, withTrailing = true)

        offsetsFromFirstTitleLine(TITLE).forEach { it shouldBe (0f plusOrMinus composeRule.density.density) }
    }

    companion object {
        private const val ROW = "row"
        private const val TITLE = "Theme mode"
        private const val SUBTITLE = "Light, dark, or follow the system"
        private const val VALUE = "System default"
        private const val LONG_GERMAN_TITLE = "Lautstärkeänderungsbenachrichtigungen für Kopfhörerverbindungen"
        private val ARROW = 20.dp
    }
}
