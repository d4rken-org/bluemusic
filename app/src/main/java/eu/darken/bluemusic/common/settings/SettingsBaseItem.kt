package eu.darken.bluemusic.common.settings

import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.twotone.Palette
import androidx.compose.material.icons.twotone.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.HorizontalAlignmentLine
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.Hyphens
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import eu.darken.bluemusic.common.compose.Preview2
import eu.darken.bluemusic.common.compose.PreviewWrapper
import eu.darken.bluemusic.common.compose.UpgradeBadge
import kotlin.math.roundToInt

internal const val SETTINGS_ICON_TAG = "settings_icon"
internal const val SETTINGS_TRAILING_TAG = "settings_trailing"

// Center of the title's first rendered line, so icon, badge and switch line up with it, not with a
// wrapped title's middle.
private val TitleFirstLineCenter = HorizontalAlignmentLine { old, _ -> old }

private fun Modifier.titleFirstLineCenter(center: IntArray) = layout { measurable, constraints ->
    val placeable = measurable.measure(constraints)
    layout(placeable.width, placeable.height, mapOf(TitleFirstLineCenter to center[0])) {
        placeable.place(0, 0)
    }
}

@Composable
fun SettingsBaseItem(
    title: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    subtitle: String? = null,
    value: String? = null,
    showValueArrow: Boolean = true,
    enabled: Boolean = true,
    requiresUpgrade: Boolean = false,
    checked: Boolean? = null,
    stateDescription: String? = null,
    onLongClick: (() -> Unit)? = null,
    trailingContent: @Composable (() -> Unit)? = null,
) {
    require(checked == null || onLongClick == null) { "A toggleable row can't have a long-press action" }

    // A locked row leads to the upgrade; plain rows stay without a role.
    val role = if (requiresUpgrade) Role.Button else null

    val interaction = when {
        checked != null -> Modifier.toggleable(
            value = checked,
            enabled = enabled,
            role = Role.Switch,
            onValueChange = { onClick() },
        )

        onLongClick != null -> Modifier.combinedClickable(
            enabled = enabled,
            role = role,
            onClick = onClick,
            onLongClick = onLongClick,
        )

        else -> Modifier.clickable(enabled = enabled, role = role, onClick = onClick)
    }
    Column(
        modifier = modifier
            .fillMaxWidth()
            .then(interaction)
            .semantics { if (stateDescription != null) this.stateDescription = stateDescription }
            .padding(horizontal = 16.dp, vertical = 16.dp),
    ) {
        val contentAlpha = if (enabled) 1f else 0.38f
        // Written by the title's layout and read by its alignment line in the same pass; not state.
        val firstLineCenter = remember { IntArray(1) }

        Row {
            if (icon != null) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    modifier = Modifier
                        .size(24.dp)
                        .alignBy { it.measuredHeight / 2 }
                        .testTag(SETTINGS_ICON_TAG),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = contentAlpha),
                )
            }

            Row(
                modifier = Modifier
                    .weight(1f)
                    .alignBy(TitleFirstLineCenter)
                    .padding(start = if (icon != null) 16.dp else 0.dp),
            ) {
                Text(
                    text = title,
                    // Long German compounds at large font sizes otherwise break at any letter
                    style = MaterialTheme.typography.bodyLarge.copy(hyphens = Hyphens.Auto),
                    fontWeight = FontWeight.Normal,
                    color = MaterialTheme.colorScheme.onSurface.copy(alpha = contentAlpha),
                    onTextLayout = {
                        firstLineCenter[0] = ((it.getLineTop(0) + it.getLineBottom(0)) / 2).roundToInt()
                    },
                    modifier = Modifier
                        .weight(1f, fill = false)
                        .alignBy(TitleFirstLineCenter)
                        .titleFirstLineCenter(firstLineCenter),
                )
                if (requiresUpgrade) {
                    Spacer(modifier = Modifier.width(6.dp))
                    UpgradeBadge(modifier = Modifier.alignBy { it.measuredHeight / 2 })
                }
            }

            if (trailingContent != null) {
                Box(
                    modifier = Modifier
                        .alignBy { it.measuredHeight / 2 }
                        .testTag(SETTINGS_TRAILING_TAG),
                ) { trailingContent() }
            }
        }

        if (subtitle != null) {
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = contentAlpha),
                modifier = Modifier.padding(top = 6.dp),
            )
        }

        if (value != null) {
            val valueColor = MaterialTheme.colorScheme.primary.copy(alpha = contentAlpha)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 6.dp),
                horizontalArrangement = Arrangement.End,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = value,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Medium,
                    color = valueColor,
                    textAlign = TextAlign.End,
                    modifier = Modifier.weight(1f, fill = false),
                )
                if (showValueArrow && enabled && !requiresUpgrade) {
                    Icon(
                        imageVector = Icons.Filled.ArrowDropDown,
                        contentDescription = null,
                        tint = valueColor,
                        modifier = Modifier.size(20.dp),
                    )
                }
            }
        }
    }
}

@Preview2
@Composable
private fun SettingsBaseItemPreview() {
    PreviewWrapper {
        Column {
            SettingsBaseItem(
                title = "Simple Item",
                subtitle = "This is a simple item without icon",
                onClick = {},
            )
            SettingsBaseItem(
                title = "Base Item",
                subtitle = "This is a base settings item",
                onClick = {},
                icon = Icons.TwoTone.Settings,
            )
            SettingsBaseItem(
                title = "Theme mode",
                subtitle = "Light, dark, or follow the system",
                value = "System default",
                requiresUpgrade = true,
                onClick = {},
                icon = Icons.TwoTone.Palette,
            )
            SettingsBaseItem(
                title = "Disabled item",
                subtitle = "Content is dimmed",
                enabled = false,
                onClick = {},
                icon = Icons.TwoTone.Settings,
            )
        }
    }
}
