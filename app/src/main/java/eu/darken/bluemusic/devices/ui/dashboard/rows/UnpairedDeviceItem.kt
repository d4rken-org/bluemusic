package eu.darken.bluemusic.devices.ui.dashboard.rows

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.twotone.BluetoothDisabled
import androidx.compose.material3.Card
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import eu.darken.bluemusic.R
import eu.darken.bluemusic.common.compose.Preview2
import eu.darken.bluemusic.common.compose.PreviewWrapper
import eu.darken.bluemusic.devices.ui.dashboard.DashboardViewModel
import java.text.DateFormat
import java.time.Instant
import java.util.Date

@Composable
fun UnpairedDevicesHeader(modifier: Modifier = Modifier) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 4.dp)
    ) {
        Text(
            text = stringResource(R.string.devices_unpaired_section_title),
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.primary
        )
        Spacer(modifier = Modifier.height(4.dp))
        Text(
            text = stringResource(R.string.devices_unpaired_section_desc),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@Composable
fun UnpairedDeviceItem(
    config: DashboardViewModel.UnpairedConfig,
    onForget: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Card(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 4.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 16.dp, top = 8.dp, bottom = 8.dp, end = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = Icons.TwoTone.BluetoothDisabled,
                contentDescription = null,
                modifier = Modifier.size(24.dp),
                tint = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(modifier = Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = config.label,
                    style = MaterialTheme.typography.titleMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                if (config.lastConnected != Instant.EPOCH) {
                    Text(
                        text = stringResource(
                            R.string.devices_last_connected_label,
                            DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT)
                                .format(Date(config.lastConnected.toEpochMilli()))
                        ),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
            TextButton(onClick = onForget) {
                Text(
                    text = stringResource(R.string.devices_device_config_remove_device_action),
                    color = MaterialTheme.colorScheme.error
                )
            }
        }
    }
}

@Preview2
@Composable
private fun UnpairedDeviceItemPreview() {
    PreviewWrapper {
        Column {
            UnpairedDevicesHeader()
            UnpairedDeviceItem(
                config = DashboardViewModel.UnpairedConfig(
                    address = "AA:BB:CC:DD:EE:FF",
                    label = "Car stereo",
                    lastConnected = Instant.parse("2026-11-03T18:20:00Z"),
                ),
                onForget = {},
            )
            UnpairedDeviceItem(
                config = DashboardViewModel.UnpairedConfig(
                    address = "11:22:33:44:55:66",
                    label = "11:22:33:44:55:66",
                    lastConnected = Instant.EPOCH,
                ),
                onForget = {},
            )
        }
    }
}
