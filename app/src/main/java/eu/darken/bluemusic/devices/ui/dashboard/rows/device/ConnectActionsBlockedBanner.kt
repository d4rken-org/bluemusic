package eu.darken.bluemusic.devices.ui.dashboard.rows.device

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Block
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import eu.darken.bluemusic.R
import eu.darken.bluemusic.common.compose.InlineBanner
import eu.darken.bluemusic.common.compose.Preview2
import eu.darken.bluemusic.common.compose.PreviewWrapper

/** A device's connect actions need "Display over other apps"; [onClick] leads to that setting. */
@Composable
fun ConnectActionsBlockedBanner(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    InlineBanner(
        icon = Icons.Outlined.Block,
        title = stringResource(R.string.devices_connect_actions_blocked_title),
        message = stringResource(R.string.devices_connect_actions_blocked_message),
        footnote = stringResource(R.string.android10_applaunch_oem_hint),
        iconTint = MaterialTheme.colorScheme.error,
        containerColor = MaterialTheme.colorScheme.error.copy(alpha = 0.12f),
        onClick = onClick,
        modifier = modifier,
    )
}

@Preview2
@Composable
private fun ConnectActionsBlockedBannerPreview() = PreviewWrapper {
    ConnectActionsBlockedBanner(onClick = {})
}
