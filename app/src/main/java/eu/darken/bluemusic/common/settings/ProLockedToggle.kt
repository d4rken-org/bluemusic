package eu.darken.bluemusic.common.settings

import androidx.compose.foundation.Indication
import androidx.compose.foundation.clickable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role

/**
 * Tap target of a switch that may be Pro-locked. Locked, it is a button for [onUpgrade] and never
 * toggles, also without a handler.
 */
fun Modifier.proLockedToggleable(
    checked: Boolean,
    requiresUpgrade: Boolean,
    indication: Indication?,
    onCheckedChange: (Boolean) -> Unit,
    onUpgrade: (() -> Unit)?,
    upgradeLabel: String?,
    enabled: Boolean = true,
): Modifier = if (requiresUpgrade) {
    clickable(
        interactionSource = null,
        indication = indication,
        enabled = enabled,
        onClickLabel = upgradeLabel,
        role = Role.Button,
        onClick = { onUpgrade?.invoke() },
    )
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
