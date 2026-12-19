package eu.darken.bluemusic.devices.ui.companion

import androidx.compose.foundation.layout.Spacer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AddLink
import androidx.compose.material.icons.outlined.Link
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import eu.darken.bluemusic.R
import eu.darken.bluemusic.common.compose.InlineBanner
import eu.darken.bluemusic.common.compose.Preview2
import eu.darken.bluemusic.common.compose.PreviewWrapper

/**
 * Offers the companion link of one device. [isRequired] on Android 17, where unlinked devices lose background volume
 * control; otherwise the link is optional and [onDismiss] may hide the prompt.
 */
@Composable
fun CompanionLinkBanner(
    isRequired: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    onLearnMore: (() -> Unit)? = null,
    onDismiss: (() -> Unit)? = null,
) {
    InlineBanner(
        icon = Icons.Outlined.AddLink,
        title = stringResource(R.string.companion_link_banner_title),
        message = stringResource(
            if (isRequired) R.string.companion_link_banner_required_message
            else R.string.companion_link_banner_optional_message
        ),
        iconTint = MaterialTheme.colorScheme.tertiary,
        containerColor = MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.4f),
        onClick = onClick,
        onDismiss = onDismiss,
        actions = onLearnMore?.let { { LearnMoreButton(it) } },
        modifier = modifier,
    )
}

/** Shown on the device config screen once the device is linked; [isRequired] as for [CompanionLinkBanner]. */
@Composable
fun CompanionLinkedInfo(
    isRequired: Boolean,
    onUnlink: () -> Unit,
    onLearnMore: () -> Unit,
    modifier: Modifier = Modifier,
) {
    InlineBanner(
        icon = Icons.Outlined.Link,
        title = stringResource(R.string.companion_link_linked_title),
        message = stringResource(
            if (isRequired) R.string.companion_link_linked_required_message
            else R.string.companion_link_linked_optional_message
        ),
        iconTint = MaterialTheme.colorScheme.tertiary,
        actions = {
            TextButton(onClick = onUnlink) {
                Text(text = stringResource(R.string.companion_link_unlink_action))
            }
            Spacer(modifier = Modifier.weight(1f))
            LearnMoreButton(onLearnMore)
        },
        modifier = modifier,
    )
}

@Composable
private fun LearnMoreButton(onClick: () -> Unit) {
    TextButton(onClick = onClick) {
        Text(text = stringResource(R.string.general_learn_more_action))
    }
}

@Preview2
@Composable
private fun CompanionLinkBannerRequiredPreview() = PreviewWrapper {
    CompanionLinkBanner(isRequired = true, onClick = {})
}

@Preview2
@Composable
private fun CompanionLinkBannerOptionalPreview() = PreviewWrapper {
    CompanionLinkBanner(isRequired = false, onClick = {}, onDismiss = {})
}

@Preview2
@Composable
private fun CompanionLinkBannerLearnMorePreview() = PreviewWrapper {
    CompanionLinkBanner(isRequired = true, onClick = {}, onLearnMore = {})
}

@Preview2
@Composable
private fun CompanionLinkedInfoRequiredPreview() = PreviewWrapper {
    CompanionLinkedInfo(isRequired = true, onUnlink = {}, onLearnMore = {})
}

@Preview2
@Composable
private fun CompanionLinkedInfoOptionalPreview() = PreviewWrapper {
    CompanionLinkedInfo(isRequired = false, onUnlink = {}, onLearnMore = {})
}
