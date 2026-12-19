package eu.darken.bluemusic.common.compose

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import eu.darken.bluemusic.R

/**
 * A banner inside a card. Tappable as a whole when [onClick] is set; [actions] sit end-aligned below the text,
 * [onDismiss] adds a close button in the top end corner.
 */
@Composable
fun InlineBanner(
    icon: ImageVector,
    title: String,
    modifier: Modifier = Modifier,
    message: String? = null,
    iconTint: Color = MaterialTheme.colorScheme.onSurfaceVariant,
    containerColor: Color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.08f),
    onClick: (() -> Unit)? = null,
    onDismiss: (() -> Unit)? = null,
    actions: (@Composable RowScope.() -> Unit)? = null,
) {
    val shape = RoundedCornerShape(12.dp)
    val content: @Composable () -> Unit = {
        InlineBannerContent(icon, title, message, iconTint, onDismiss, actions)
    }
    if (onClick != null) {
        Surface(onClick = onClick, color = containerColor, shape = shape, modifier = modifier.fillMaxWidth()) {
            content()
        }
    } else {
        Surface(color = containerColor, shape = shape, modifier = modifier.fillMaxWidth()) {
            content()
        }
    }
}

@Composable
private fun InlineBannerContent(
    icon: ImageVector,
    title: String,
    message: String?,
    iconTint: Color,
    onDismiss: (() -> Unit)?,
    actions: (@Composable RowScope.() -> Unit)?,
) {
    Column(
        modifier = Modifier.padding(
            start = 16.dp,
            top = 14.dp,
            end = 16.dp,
            bottom = if (actions != null) 6.dp else 16.dp,
        ),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = iconTint,
                modifier = Modifier.size(24.dp),
            )
            Spacer(modifier = Modifier.width(12.dp))
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.weight(1f),
            )
            if (onDismiss != null) {
                IconButton(
                    onClick = onDismiss,
                    modifier = Modifier
                        .size(40.dp)
                        .offset(x = 10.dp),
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Close,
                        contentDescription = stringResource(R.string.general_dismiss_action),
                        modifier = Modifier.size(20.dp),
                    )
                }
            }
        }
        if (message != null) {
            Text(
                text = message,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 4.dp),
            )
        }
        if (actions != null) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 4.dp)
                    .offset(x = 8.dp),
                horizontalArrangement = Arrangement.End,
                content = actions,
            )
        }
    }
}

@Preview2
@Composable
private fun InlineBannerPreview() = PreviewWrapper {
    InlineBanner(
        icon = Icons.Outlined.Info,
        title = "Title",
        message = "Message that explains what this banner is about.",
        onDismiss = {},
        actions = { TextButton(onClick = {}) { Text("Action") } },
    )
}
