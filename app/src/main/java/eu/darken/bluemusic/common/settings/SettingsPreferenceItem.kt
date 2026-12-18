package eu.darken.bluemusic.common.settings

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.twotone.Settings
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import eu.darken.bluemusic.common.compose.Preview2
import eu.darken.bluemusic.common.compose.PreviewWrapper

@Composable
fun SettingsPreferenceItem(
    icon: ImageVector,
    title: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    titleContent: @Composable (() -> Unit)? = null,
    subtitle: String? = null,
    value: String? = null,
    showValueArrow: Boolean = true,
    enabled: Boolean = true,
    requiresUpgrade: Boolean = false,
    trailingContent: @Composable (() -> Unit)? = null,
) {
    SettingsBaseItem(
        icon = icon,
        title = title,
        onClick = onClick,
        modifier = modifier,
        titleContent = titleContent,
        subtitle = subtitle,
        value = value,
        showValueArrow = showValueArrow,
        enabled = enabled,
        requiresUpgrade = requiresUpgrade,
        trailingContent = trailingContent,
    )
}

@Preview2
@Composable
private fun SettingsPreferenceItemPreview() {
    PreviewWrapper {
        SettingsPreferenceItem(
            icon = Icons.TwoTone.Settings,
            title = "Settings",
            subtitle = "General settings",
            onClick = {},
            modifier = Modifier,
            value = "Value"
        )
    }
}
