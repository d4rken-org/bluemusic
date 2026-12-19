package eu.darken.bluemusic.common.theming

import eu.darken.bluemusic.common.upgrade.UpgradeRepo
import eu.darken.bluemusic.common.upgrade.allowsProFeatures
import eu.darken.bluemusic.main.core.GeneralSettings
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map

val GeneralSettings.themeState: Flow<ThemeState>
    get() = combine(
        themeMode.flow,
        themeStyle.flow,
        themeColor.flow,
    ) { mode, style, color ->
        ThemeState(mode = mode, style = style, color = color)
    }

/** The theme as applied: theming is a Pro feature, so without Pro it is the default theme. */
fun GeneralSettings.appliedThemeState(upgradeRepo: UpgradeRepo): Flow<ThemeState> = combine(
    themeState,
    upgradeRepo.upgradeInfo.map { it.allowsProFeatures }.distinctUntilChanged(),
) { theme, proAllowed -> if (proAllowed) theme else ThemeState() }
