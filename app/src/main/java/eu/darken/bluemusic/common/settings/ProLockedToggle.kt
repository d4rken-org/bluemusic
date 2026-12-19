package eu.darken.bluemusic.common.settings

import androidx.compose.foundation.Indication
import androidx.compose.foundation.clickable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import eu.darken.bluemusic.R

/**
 * Tap target of a switch that may be Pro-locked. Locked, it is a button for [onUpgrade] that never
 * toggles, also without a handler, and announces [lockedState] as its state.
 */
fun Modifier.proLockedToggleable(
    checked: Boolean,
    requiresUpgrade: Boolean,
    indication: Indication?,
    onCheckedChange: (Boolean) -> Unit,
    onUpgrade: (() -> Unit)?,
    upgradeLabel: String?,
    lockedState: String,
    enabled: Boolean = true,
): Modifier = if (requiresUpgrade) {
    clickable(
        interactionSource = null,
        indication = indication,
        enabled = enabled,
        onClickLabel = upgradeLabel,
        role = Role.Button,
        onClick = { onUpgrade?.invoke() },
    ).semantics { stateDescription = lockedState }
} else {
    toggleable(
        value = checked,
        interactionSource = null,
        indication = indication,
        enabled = enabled,
        role = Role.Switch,
        onValueChange = onCheckedChange,
    )
}

/** What a locked switch tells TalkBack it is set to. */
@Composable
fun switchStateDescription(checked: Boolean): String =
    stringResource(if (checked) R.string.common_switch_state_on else R.string.common_switch_state_off)
