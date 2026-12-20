package eu.darken.bluemusic.devices.ui.config.components

import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.focused
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.requestFocus
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.semantics.toggleableState
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.unit.dp
import eu.darken.bluemusic.R
import eu.darken.bluemusic.common.compose.Preview2
import eu.darken.bluemusic.common.compose.PreviewWrapper
import eu.darken.bluemusic.common.compose.UpgradeBadge
import eu.darken.bluemusic.common.settings.CompactSwitch
import eu.darken.bluemusic.common.settings.switchStateDescription

/**
 * Title line of a card whose body opens a screen and whose switch flips the feature.
 *
 * A finger toggles only on the switch, the rest of the line belongs to the card. TalkBack gets one stop
 * for title, badge and state that acts like the switch, so the title isn't read twice.
 */
@Composable
fun ToggleCardHeader(
    title: String,
    checked: Boolean,
    requiresUpgrade: Boolean,
    onToggle: () -> Unit,
    onUpgrade: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val upgradeLabel = stringResource(R.string.general_upgrade_action)
    val lockedState = switchStateDescription(checked)
    // Keyboard focus lands on the switch, which has no semantics of its own; the header speaks for it.
    var switchFocused by remember { mutableStateOf(false) }
    val switchFocus = remember { FocusRequester() }
    Row(
        modifier = modifier
            .fillMaxWidth()
            .semantics(mergeDescendants = true) {
                focused = switchFocused
                requestFocus { switchFocus.requestFocus(FocusDirection.Enter) }
                if (requiresUpgrade) {
                    role = Role.Button
                    stateDescription = lockedState
                    onClick(label = upgradeLabel) {
                        onUpgrade()
                        true
                    }
                } else {
                    role = Role.Switch
                    toggleableState = ToggleableState(checked)
                    onClick {
                        onToggle()
                        true
                    }
                }
            }
            .padding(end = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(
            modifier = Modifier.weight(1f),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            SectionHeader(
                title = title,
                modifier = Modifier
                    .weight(1f, fill = false)
                    .padding(top = 8.dp, bottom = 4.dp)
            )

            if (requiresUpgrade) UpgradeBadge()
        }

        CompactSwitch(
            checked = checked,
            onCheckedChange = { onToggle() },
            requiresUpgrade = requiresUpgrade,
            onUpgrade = onUpgrade,
            modifier = Modifier
                .clearAndSetSemantics {}
                .focusRequester(switchFocus)
                .onFocusChanged { switchFocused = it.isFocused },
        )
    }
}

@Preview2
@Composable
private fun ToggleCardHeaderPreview() {
    PreviewWrapper {
        ToggleCardHeader(
            title = "Equalizer",
            checked = true,
            requiresUpgrade = false,
            onToggle = {},
            onUpgrade = {},
        )
    }
}

@Preview2
@Composable
private fun ToggleCardHeaderLockedPreview() {
    PreviewWrapper {
        ToggleCardHeader(
            title = "Volume limit",
            checked = false,
            requiresUpgrade = true,
            onToggle = {},
            onUpgrade = {},
        )
    }
}
