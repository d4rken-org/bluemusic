package eu.darken.bluemusic.devices.ui.config.components

import androidx.compose.foundation.layout.Box
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.twotone.Delete
import androidx.compose.material.icons.twotone.Edit
import androidx.compose.material.icons.twotone.MoreVert
import androidx.compose.material.icons.twotone.Power
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.res.stringResource
import eu.darken.bluemusic.R

/** The config screen's toolbar overflow: rename, enable or disable, and forget the device. */
@Composable
fun DeviceConfigMenu(
    isEnabled: Boolean,
    onRename: () -> Unit,
    onToggleEnabled: () -> Unit,
    onForget: () -> Unit,
) {
    var expanded by remember { mutableStateOf(false) }
    Box {
        IconButton(onClick = { expanded = true }) {
            Icon(
                imageVector = Icons.TwoTone.MoreVert,
                contentDescription = stringResource(R.string.general_more_options_action),
            )
        }
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            DropdownMenuItem(
                text = { Text(stringResource(R.string.devices_device_config_rename_device_action)) },
                leadingIcon = { Icon(Icons.TwoTone.Edit, contentDescription = null) },
                onClick = {
                    expanded = false
                    onRename()
                },
            )
            DropdownMenuItem(
                text = {
                    Text(
                        stringResource(
                            if (isEnabled) R.string.devices_device_config_disable_action
                            else R.string.devices_device_config_enable_action
                        )
                    )
                },
                leadingIcon = { Icon(Icons.TwoTone.Power, contentDescription = null) },
                onClick = {
                    expanded = false
                    onToggleEnabled()
                },
            )
            DropdownMenuItem(
                text = { Text(stringResource(R.string.devices_device_config_remove_device_action)) },
                leadingIcon = { Icon(Icons.TwoTone.Delete, contentDescription = null) },
                onClick = {
                    expanded = false
                    onForget()
                },
            )
        }
    }
}
