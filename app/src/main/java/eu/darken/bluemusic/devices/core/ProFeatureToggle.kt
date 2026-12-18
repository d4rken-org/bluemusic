package eu.darken.bluemusic.devices.core

import eu.darken.bluemusic.common.upgrade.UpgradeRepo
import eu.darken.bluemusic.common.upgrade.isProForUi
import eu.darken.bluemusic.devices.core.database.DeviceConfigEntity
import kotlinx.coroutines.flow.first

enum class ToggleResult { SUCCESS, NOT_PRO, NOT_MANAGED }

/**
 * Flips a Pro-gated device switch. Only turning it on needs Pro: a user who lost Pro, or restored a
 * backup with the feature on, can always turn it off.
 *
 * Uses the UI gate, so call it for user taps only: a paying user must not be told "not pro" just
 * because billing hasn't settled yet.
 */
suspend fun DeviceRepo.toggleProFeature(
    address: DeviceAddr,
    upgradeRepo: UpgradeRepo,
    isOn: (DeviceConfigEntity) -> Boolean,
    set: (DeviceConfigEntity, Boolean) -> DeviceConfigEntity,
): ToggleResult {
    val stored = getConfig(address) ?: return ToggleResult.NOT_MANAGED
    val turningOn = !isOn(stored)
    // Turning off never waits for billing, the current answer is enough there.
    val proConfirmed = if (turningOn) upgradeRepo.isProForUi() else upgradeRepo.upgradeInfo.first().isPro
    if (turningOn && !proConfirmed) return ToggleResult.NOT_PRO

    // Decided again under the device lock, so rapid taps flip in turn instead of racing.
    updateDevice(address) { current ->
        val turnOn = !isOn(current)
        if (turnOn && !proConfirmed) current else set(current, turnOn)
    }
    return ToggleResult.SUCCESS
}
