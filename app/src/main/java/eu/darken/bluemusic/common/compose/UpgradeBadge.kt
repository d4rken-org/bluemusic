package eu.darken.bluemusic.common.compose

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.twotone.Stars
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.text
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.sp
import eu.darken.bluemusic.R

private const val ICON_ONLY_FONT_SCALE = 1.5f

@Composable
fun UpgradeBadge(modifier: Modifier = Modifier) {
    val label = stringResource(R.string.upgrade_badge_label)
    val description = stringResource(R.string.common_upgrade_required_label)
    val density = LocalDensity.current
    // Text, not a content description: merged into a row, a description would replace the row's own
    // text for TalkBack instead of being read between title and description.
    val badgeModifier = modifier.clearAndSetSemantics { text = AnnotatedString("$description, $label") }

    if (density.fontScale >= ICON_ONLY_FONT_SCALE) {
        Icon(
            imageVector = Icons.TwoTone.Stars,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.primary,
            modifier = badgeModifier.size(with(density) { 18.sp.toDp() }),
        )
        return
    }

    Row(
        modifier = badgeModifier
            .background(MaterialTheme.colorScheme.primaryContainer, CircleShape)
            .padding(
                start = with(density) { 3.sp.toDp() },
                end = with(density) { 7.sp.toDp() },
                top = with(density) { 2.sp.toDp() },
                bottom = with(density) { 2.sp.toDp() },
            ),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            imageVector = Icons.TwoTone.Stars,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onPrimaryContainer,
            modifier = Modifier.size(with(density) { 14.sp.toDp() }),
        )
        Spacer(modifier = Modifier.width(with(density) { 3.sp.toDp() }))
        Text(
            text = label,
            color = MaterialTheme.colorScheme.onPrimaryContainer,
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
        )
    }
}

@Preview2
@Composable
private fun UpgradeBadgePreview() {
    PreviewWrapper {
        UpgradeBadge()
    }
}

@Preview(showBackground = true, name = "Icon only", fontScale = ICON_ONLY_FONT_SCALE)
@Composable
private fun UpgradeBadgeLargeFontPreview() {
    PreviewWrapper {
        UpgradeBadge()
    }
}
