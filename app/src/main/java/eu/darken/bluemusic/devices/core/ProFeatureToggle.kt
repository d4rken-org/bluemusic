package eu.darken.bluemusic.devices.core

import eu.darken.bluemusic.common.upgrade.UpgradeRepo
import eu.darken.bluemusic.common.upgrade.hasProAccess
import eu.darken.bluemusic.devices.core.database.DeviceConfigEntity

enum class ToggleResult { SUCCESS, NOT_PRO, NOT_MANAGED }

/**
 * Flips a Pro-gated device switch in the stored config, in either direction only with Pro.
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
    if (getConfig(address) == null) return ToggleResult.NOT_MANAGED
    if (!upgradeRepo.hasProAccess()) return ToggleResult.NOT_PRO

    updateDevice(address) { set(it, !isOn(it)) }
    return ToggleResult.SUCCESS
}
