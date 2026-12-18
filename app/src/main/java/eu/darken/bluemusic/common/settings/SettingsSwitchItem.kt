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
) {
    SettingsBaseItem(
        icon = icon,
        title = title,
        onClick = { onCheckedChange(!checked) },
        modifier = modifier,
        subtitle = subtitle,
        enabled = enabled,
        requiresUpgrade = requiresUpgrade,
        // A locked row is a button that leads to the upgrade, not a switch
        checked = if (requiresUpgrade) null else checked,
        trailingContent = {
            CompactSwitch(
                checked = checked && !requiresUpgrade,
                onCheckedChange = null,
                enabled = enabled && !requiresUpgrade,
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
                subtitle = "Needs the upgrade",
                checked = true,
                onCheckedChange = {},
                requiresUpgrade = true,
            )
        }
    }
}
