package eu.darken.bluemusic.devices.ui.config.dialogs

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.LinkOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import eu.darken.bluemusic.R
import eu.darken.bluemusic.common.compose.Preview2
import eu.darken.bluemusic.common.compose.PreviewWrapper

@Composable
fun UnlinkCompanionDialog(
    isRequired: Boolean,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        icon = { Icon(Icons.Outlined.LinkOff, contentDescription = null) },
        title = { Text(stringResource(R.string.companion_link_unlink_dialog_title)) },
        text = {
            Text(
                stringResource(
                    if (isRequired) R.string.companion_link_unlink_dialog_required_message
                    else R.string.companion_link_unlink_dialog_optional_message
                )
            )
        },
        confirmButton = {
            TextButton(onClick = {
                onConfirm()
                onDismiss()
            }) {
                Text(stringResource(R.string.companion_link_unlink_action))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.general_cancel_action))
            }
        },
    )
}

@Preview2
@Composable
private fun UnlinkCompanionDialogRequiredPreview() = PreviewWrapper {
    UnlinkCompanionDialog(isRequired = true, onConfirm = {}, onDismiss = {})
}

@Preview2
@Composable
private fun UnlinkCompanionDialogOptionalPreview() = PreviewWrapper {
    UnlinkCompanionDialog(isRequired = false, onConfirm = {}, onDismiss = {})
}
