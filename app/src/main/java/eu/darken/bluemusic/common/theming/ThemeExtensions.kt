package eu.darken.bluemusic.common.theming

import eu.darken.bluemusic.common.datastore.valueBlocking
import eu.darken.bluemusic.common.upgrade.UpgradeRepo
import eu.darken.bluemusic.main.core.GeneralSettings
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull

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
    upgradeRepo.upgradeInfo.map { it.isPro }.distinctUntilChanged(),
) { theme, isPro -> effectiveTheme(theme, isPro) }

/**
 * [appliedThemeState] for the first frame, before any flow runs. The first answer is a local read
 * (FOSS cache, Play grace cache), so wait for it briefly rather than guess either way.
 */
fun GeneralSettings.appliedThemeStateBlocking(upgradeRepo: UpgradeRepo): ThemeState = effectiveTheme(
    ThemeState(mode = themeMode.valueBlocking, style = themeStyle.valueBlocking, color = themeColor.valueBlocking),
    runBlocking { withTimeoutOrNull(FIRST_ANSWER_MS) { upgradeRepo.upgradeInfo.first().isPro } } ?: false,
)

fun effectiveTheme(stored: ThemeState, isPro: Boolean): ThemeState = if (isPro) stored else ThemeState()

private const val FIRST_ANSWER_MS = 500L
