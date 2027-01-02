package eu.darken.bluemusic.devices.ui.dashboard.rows

import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import eu.darken.bluemusic.R
import eu.darken.bluemusic.common.compose.Preview2
import eu.darken.bluemusic.common.compose.PreviewWrapper

/** The path to a permission inside the app's settings page, set off from the card text around it. */
@Composable
fun PermissionSettingsPath(
    text: String,
    contentColor: Color,
    modifier: Modifier = Modifier,
) {
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(8.dp),
        color = contentColor.copy(alpha = 0.1f),
        contentColor = contentColor,
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.bodyMedium,
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
        )
    }
}

@Preview2
@Composable
private fun PermissionSettingsPathPreview() {
    PreviewWrapper {
        PermissionSettingsPath(
            text = stringResource(R.string.bluetooth_permission_settings_path),
            contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
        )
    }
}
