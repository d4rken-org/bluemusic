package eu.darken.bluemusic.devices.ui.config.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.twotone.Power
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import eu.darken.bluemusic.R
import eu.darken.bluemusic.bluetooth.core.MockDevice
import eu.darken.bluemusic.bluetooth.core.toIcon
import eu.darken.bluemusic.common.compose.InlineBanner
import eu.darken.bluemusic.common.compose.Preview2
import eu.darken.bluemusic.common.compose.PreviewWrapper
import eu.darken.bluemusic.devices.core.ManagedDevice
import java.text.DateFormat
import java.time.Instant
import java.util.Date

/** The device's name, address and connection state; [content] holds its status banners. */
@Composable
fun DeviceHeaderCard(
    device: ManagedDevice,
    modifier: Modifier = Modifier,
    content: (@Composable ColumnScope.() -> Unit)? = null,
) {
    Card(
        modifier = modifier,
        elevation = CardDefaults.cardElevation(defaultElevation = 2.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceVariant
        )
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                val iconColor = if (device.isEnabled) {
                    MaterialTheme.colorScheme.primary
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                }
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .size(52.dp)
                        .background(iconColor.copy(alpha = 0.12f), RoundedCornerShape(14.dp)),
                ) {
                    Icon(
                        imageVector = device.device.deviceType.toIcon(),
                        contentDescription = null,
                        modifier = Modifier.size(28.dp),
                        tint = iconColor,
                    )
                }
                Spacer(modifier = Modifier.width(14.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = device.label,
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = device.address,
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                    )
                    when {
                        device.isConnected -> Text(
                            text = stringResource(R.string.devices_currently_connected_label),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.primary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )

                        device.lastConnected != Instant.EPOCH -> Text(
                            text = stringResource(
                                R.string.devices_last_connected_label,
                                DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT)
                                    .format(Date(device.lastConnected.toEpochMilli()))
                            ),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }

            if (content != null) {
                Column(
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.padding(top = 16.dp),
                    content = content,
                )
            }
        }
    }
}

@Composable
fun DeviceDisabledBanner(
    onEnable: () -> Unit,
    modifier: Modifier = Modifier,
) {
    InlineBanner(
        icon = Icons.TwoTone.Power,
        title = stringResource(R.string.devices_device_disabled_label),
        message = stringResource(R.string.devices_device_config_disabled_message),
        actions = {
            FilledTonalButton(onClick = onEnable) {
                Text(text = stringResource(R.string.devices_device_config_enable_action))
            }
        },
        modifier = modifier,
    )
}

@Preview2
@Composable
private fun DeviceHeaderCardPreview() = PreviewWrapper {
    DeviceHeaderCard(
        device = MockDevice().toManagedDevice().copy(isConnected = true),
        modifier = Modifier.padding(16.dp),
    )
}

@Preview2
@Composable
private fun DeviceHeaderCardDisabledPreview() = PreviewWrapper {
    DeviceHeaderCard(
        device = MockDevice().toManagedDevice(isEnabled = false),
        modifier = Modifier.padding(16.dp),
    ) {
        DeviceDisabledBanner(onEnable = {})
    }
}
