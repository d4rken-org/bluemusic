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
 * With [requiresUpgrade] the row is a button for [onUpgrade] and never toggles; the switch is drawn
 * disabled and shows [checked], which should be what the app actually does without Pro.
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
    SettingsBaseItem(
        icon = icon,
        title = title,
        onClick = { if (requiresUpgrade) onUpgrade?.invoke() else onCheckedChange(!checked) },
        modifier = modifier,
        subtitle = subtitle,
        enabled = enabled,
        requiresUpgrade = requiresUpgrade,
        checked = if (requiresUpgrade) null else checked,
        stateDescription = if (requiresUpgrade) switchStateDescription(checked) else null,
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
                subtitle = "Drawn as the app runs it, a tap opens the upgrade",
                checked = true,
                onCheckedChange = {},
                requiresUpgrade = true,
            )
        }
    }
}
