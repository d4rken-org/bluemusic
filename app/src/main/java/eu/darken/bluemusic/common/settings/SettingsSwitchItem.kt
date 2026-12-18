package eu.darken.bluemusic.common.settings

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.twotone.Settings
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import eu.darken.bluemusic.common.compose.Preview2
import eu.darken.bluemusic.common.compose.PreviewWrapper

/**
 * With [requiresUpgrade] the switch still shows the stored state, drawn disabled. A locked row that
 * is on can only be turned off; a locked row that is off is a button for [onUpgrade] and never
 * turns on.
 */
@Composable
fun SettingsSwitchItem(
    icon: ImageVector,
    title: String,
    subtitle: String?,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    requiresUpgrade: Boolean = false,
    onUpgrade: (() -> Unit)? = null,
) {
    val upgradeButton = requiresUpgrade && !checked
    SettingsBaseItem(
        icon = icon,
        title = title,
        onClick = { if (upgradeButton) onUpgrade?.invoke() else onCheckedChange(!checked) },
        modifier = modifier,
        subtitle = subtitle,
        enabled = enabled,
        requiresUpgrade = requiresUpgrade,
        checked = if (upgradeButton) null else checked,
        trailingContent = {
            CompactSwitch(
                checked = checked,
                onCheckedChange = null,
                enabled = enabled,
                requiresUpgrade = requiresUpgrade,
                modifier = Modifier.padding(start = 16.dp),
            )
        }
    )
}

@Preview2
@Composable
private fun SettingsSwitchItemPreview() {
    PreviewWrapper {
        Column {
            SettingsSwitchItem(
                icon = Icons.TwoTone.Settings,
                title = "Settings",
                subtitle = "General settings",
                checked = true,
                onCheckedChange = {},
            )
            SettingsSwitchItem(
                icon = Icons.TwoTone.Settings,
                title = "Locked setting",
                subtitle = "Still on, a tap turns it off",
                checked = true,
                onCheckedChange = {},
                requiresUpgrade = true,
            )
            SettingsSwitchItem(
                icon = Icons.TwoTone.Settings,
                title = "Locked setting",
                subtitle = "Off, a tap opens the upgrade",
                checked = false,
                onCheckedChange = {},
                requiresUpgrade = true,
            )
        }
    }
}
