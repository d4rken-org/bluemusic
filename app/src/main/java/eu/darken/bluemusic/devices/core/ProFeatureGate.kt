package eu.darken.bluemusic.devices.core

import eu.darken.bluemusic.devices.core.database.DeviceConfigEntity
import eu.darken.bluemusic.monitor.core.alert.AlertType

/** The config with every Pro feature at its free default. */
fun DeviceConfigEntity.withoutProFeatures(): DeviceConfigEntity = copy(
    volumeLock = false,
    volumeLimit = false,
    volumeRateLimiter = false,
    autoplay = false,
    showHomeScreen = false,
    launchPkgs = emptyList(),
    eqEnabled = false,
    connectionAlertType = AlertType.NONE,
)
