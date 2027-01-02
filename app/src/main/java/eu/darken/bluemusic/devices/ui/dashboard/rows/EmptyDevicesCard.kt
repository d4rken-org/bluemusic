package eu.darken.bluemusic.devices.ui.dashboard.rows

import android.content.Intent
import android.provider.Settings
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.twotone.Add
import androidx.compose.material.icons.twotone.Devices
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import eu.darken.bluemusic.R
import eu.darken.bluemusic.common.compose.Preview2
import eu.darken.bluemusic.common.compose.PreviewWrapper
import eu.darken.bluemusic.common.permissions.PermissionState
import eu.darken.bluemusic.common.permissions.ui.startFirstOrToast

/** What stands between a new user and their first device. */
sealed interface AddFirstDeviceMode {
    data class Permission(val state: PermissionState) : AddFirstDeviceMode
    data object BluetoothOff : AddFirstDeviceMode
    data object Ready : AddFirstDeviceMode
}

@Composable
fun EmptyDevicesCard(
    mode: AddFirstDeviceMode,
    onRequestPermission: () -> Unit,
    onOpenSettings: () -> Unit,
    onAddDevice: () -> Unit,
) {
    val context = LocalContext.current
    val contentColor = MaterialTheme.colorScheme.onPrimaryContainer
    val isBlocked = mode is AddFirstDeviceMode.Permission && mode.state == PermissionState.BLOCKED

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 8.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.primaryContainer
        )
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    imageVector = Icons.TwoTone.Devices,
                    contentDescription = null,
                    modifier = Modifier.size(24.dp),
                    tint = contentColor
                )
                Spacer(modifier = Modifier.width(12.dp))
                Text(
                    text = stringResource(R.string.dashboard_add_device_title),
                    style = MaterialTheme.typography.titleMedium,
                    color = contentColor
                )
            }
            Spacer(modifier = Modifier.height(8.dp))
            Text(
                text = stringResource(
                    when (mode) {
                        is AddFirstDeviceMode.Permission -> when (mode.state) {
                            PermissionState.CAN_ASK_RATIONALE -> R.string.bluetooth_permission_rationale_message
                            PermissionState.BLOCKED -> R.string.permission_blocked_settings_message
                            PermissionState.CAN_ASK, PermissionState.GRANTED -> R.string.dashboard_add_device_permission_message
                        }

                        AddFirstDeviceMode.BluetoothOff -> R.string.dashboard_add_device_bluetooth_off_message
                        AddFirstDeviceMode.Ready -> R.string.dashboard_add_device_ready_message
                    }
                ),
                style = MaterialTheme.typography.bodyMedium,
                color = contentColor
            )
            if (isBlocked) {
                Spacer(modifier = Modifier.height(8.dp))
                PermissionSettingsPath(
                    text = stringResource(R.string.bluetooth_permission_settings_path),
                    contentColor = contentColor,
                )
            }
            Spacer(modifier = Modifier.height(12.dp))
            Button(
                onClick = {
                    when (mode) {
                        is AddFirstDeviceMode.Permission -> if (isBlocked) onOpenSettings() else onRequestPermission()
                        AddFirstDeviceMode.BluetoothOff -> context.startFirstOrToast(
                            listOf(Intent(Settings.ACTION_BLUETOOTH_SETTINGS), Intent(Settings.ACTION_SETTINGS))
                        )

                        AddFirstDeviceMode.Ready -> onAddDevice()
                    }
                },
                modifier = Modifier.fillMaxWidth()
            ) {
                when (mode) {
                    is AddFirstDeviceMode.Permission -> Text(
                        stringResource(
                            if (isBlocked) R.string.action_open_app_settings else R.string.action_grant_bluetooth_access
                        )
                    )

                    AddFirstDeviceMode.BluetoothOff -> Text(stringResource(R.string.action_enable_bluetooth))
                    AddFirstDeviceMode.Ready -> {
                        Icon(
                            imageVector = Icons.TwoTone.Add,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(stringResource(R.string.label_add_device))
                    }
                }
            }
        }
    }
}

@Composable
private fun EmptyDevicesCardPreview(mode: AddFirstDeviceMode) {
    PreviewWrapper {
        EmptyDevicesCard(
            mode = mode,
            onRequestPermission = {},
            onOpenSettings = {},
            onAddDevice = {},
        )
    }
}

@Preview2
@Composable
private fun EmptyDevicesCardReadyPreview() = EmptyDevicesCardPreview(AddFirstDeviceMode.Ready)

@Preview2
@Composable
private fun EmptyDevicesCardCanAskPreview() =
    EmptyDevicesCardPreview(AddFirstDeviceMode.Permission(PermissionState.CAN_ASK))

@Preview2
@Composable
private fun EmptyDevicesCardRationalePreview() =
    EmptyDevicesCardPreview(AddFirstDeviceMode.Permission(PermissionState.CAN_ASK_RATIONALE))

@Preview2
@Composable
private fun EmptyDevicesCardBlockedPreview() =
    EmptyDevicesCardPreview(AddFirstDeviceMode.Permission(PermissionState.BLOCKED))

@Preview2
@Composable
private fun EmptyDevicesCardBluetoothOffPreview() = EmptyDevicesCardPreview(AddFirstDeviceMode.BluetoothOff)
