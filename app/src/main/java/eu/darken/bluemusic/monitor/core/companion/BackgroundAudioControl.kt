package eu.darken.bluemusic.monitor.core.companion

import eu.darken.bluemusic.bluetooth.core.SourceDevice
import eu.darken.bluemusic.common.permissions.PermissionHelper
import eu.darken.bluemusic.devices.core.DeviceAddr
import eu.darken.bluemusic.devices.core.ManagedDevice
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Whether BlueMusic's volume and ringer writes for [ManagedDevice] reach the hardware while it runs in
 * the background. On Android 17 that takes a linked device or the battery-optimization exemption.
 */
@Singleton
class BackgroundAudioControl @Inject constructor(
    private val companionAudioAccess: CompanionAudioAccess,
    private val permissionHelper: PermissionHelper,
) {

    /** Address to the connection (its lastConnected) and whether control was there when it was first seen. */
    private val sessions = ConcurrentHashMap<DeviceAddr, Pair<Long, Boolean>>()

    fun canControl(device: ManagedDevice): Boolean {
        if (!companionAudioAccess.isAudioHardeningApplicable) return true
        if (permissionHelper.isIgnoringBatteryOptimizations()) return true
        if (device.type == SourceDevice.Type.PHONE_SPEAKER) return false
        return companionAudioAccess.linkStates.value[device.address] == CompanionLinkState.LINKED
    }

    /**
     * Like [canControl], but false for the rest of a connection that started without control: linking
     * mid-connection doesn't re-apply the volumes that were ignored when it connected.
     */
    fun canControlSession(device: ManagedDevice): Boolean {
        val now = canControl(device)
        val connection = device.config.lastConnected
        val first = sessions.compute(device.address) { _, seen ->
            if (seen?.first == connection) seen else connection to now
        }!!
        return now && first.second
    }
}
