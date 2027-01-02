package eu.darken.bluemusic.devices.ui.dashboard

import eu.darken.bluemusic.common.permissions.RuntimePermission
import eu.darken.bluemusic.devices.core.DeviceAddr
import eu.darken.bluemusic.monitor.core.audio.AudioStream
import eu.darken.bluemusic.monitor.core.audio.VolumeMode

sealed interface DashboardAction {

    data class AdjustVolume(
        val addr: DeviceAddr,
        val type: AudioStream.Type,
        val volumeMode: VolumeMode
    ) : DashboardAction

    data object EnableMonitoring : DashboardAction

    data class RequestPermission(val permission: RuntimePermission) : DashboardAction

    data class OpenPermissionSettings(val permission: RuntimePermission) : DashboardAction

    data object DismissBatteryOptimizationHint : DashboardAction

    data class LinkCompanion(val addr: DeviceAddr) : DashboardAction

    data class DismissCompanionLink(val addr: DeviceAddr) : DashboardAction

    data object DismissAndroid10AppLaunchHint : DashboardAction

    data object DismissNotificationPermissionHint : DashboardAction

    data object DismissDndAccessHint : DashboardAction

    data object DismissSpeakerHint : DashboardAction

    data object AddSpeakerDevice : DashboardAction

    data class ToggleAdjustmentLock(val addr: DeviceAddr) : DashboardAction

    data class ForgetUnpaired(val addr: DeviceAddr) : DashboardAction
}