package eu.darken.bluemusic.devices.core

import eu.darken.bluemusic.common.upgrade.UpgradeRepo

suspend fun DeviceRepo.toggleVolumeLock(address: DeviceAddr, upgradeRepo: UpgradeRepo): ToggleResult =
    toggleProFeature(address, upgradeRepo, isOn = { it.volumeLock }) { config, on -> config.copy(volumeLock = on) }
