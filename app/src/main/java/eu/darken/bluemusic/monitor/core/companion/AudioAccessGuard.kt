package eu.darken.bluemusic.monitor.core.companion

import eu.darken.bluemusic.bluetooth.core.SourceDevice
import eu.darken.bluemusic.common.coroutine.AppScope
import eu.darken.bluemusic.common.coroutine.DispatcherProvider
import eu.darken.bluemusic.common.debug.logging.Logging.Priority.ERROR
import eu.darken.bluemusic.common.debug.logging.asLog
import eu.darken.bluemusic.common.debug.logging.log
import eu.darken.bluemusic.common.debug.logging.logTag
import eu.darken.bluemusic.common.flow.setupCommonEventHandlers
import eu.darken.bluemusic.devices.core.DeviceAddr
import eu.darken.bluemusic.devices.core.DeviceRepo
import eu.darken.bluemusic.devices.core.DevicesSettings
import eu.darken.bluemusic.devices.core.ManagedDevice
import eu.darken.bluemusic.monitor.ui.AudioAccessNotifications
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.retryWhen
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Tells the user when a connected device isn't linked, so someone who never opens BlueMusic after an
 * update learns why its volumes stopped being applied on Android 17.
 */
@Singleton
class AudioAccessGuard @Inject constructor(
    @param:AppScope private val appScope: CoroutineScope,
    private val dispatcherProvider: DispatcherProvider,
    private val companionAudioAccess: CompanionAudioAccess,
    private val deviceRepo: DeviceRepo,
    private val devicesSettings: DevicesSettings,
    private val backgroundAudioControl: BackgroundAudioControl,
    private val notifications: AudioAccessNotifications,
) {

    /** Address to the connection (its lastConnected) that was already notified. */
    private val notified = mutableMapOf<DeviceAddr, Long>()

    /** Addresses known to need no link; a notification is cleared once when an address enters this set. */
    private val settled = mutableSetOf<DeviceAddr>()

    fun start() {
        if (!companionAudioAccess.isAudioHardeningApplicable || !companionAudioAccess.isSupported) return
        log(TAG) { "start()" }

        combine(
            deviceRepo.devices,
            companionAudioAccess.linkStates,
            companionAudioAccess.isSynced,
            devicesSettings.isEnabled.flow,
            // A linked device leaving can take the system's temporary battery exemption with it.
            companionAudioAccess.presenceChanges,
        ) { devices, linkStates, isSynced, isMonitoringEnabled, _ ->
            Snapshot(devices, linkStates, isSynced, isMonitoringEnabled)
        }
            .filter { it.isSynced }
            .onEach { reconcile(it.devices, it.linkStates, it.isMonitoringEnabled) }
            .flowOn(dispatcherProvider.IO)
            .retryWhen { cause, attempt ->
                if (cause !is Exception) return@retryWhen false
                log(TAG, ERROR) { "reconcile failed (attempt $attempt): ${cause.asLog()}" }
                delay(1000L * (1L shl attempt.coerceAtMost(5).toInt()))
                true
            }
            .setupCommonEventHandlers(TAG) { "reconcile" }
            .launchIn(appScope)
    }

    internal fun reconcile(
        devices: List<ManagedDevice>,
        linkStates: Map<DeviceAddr, CompanionLinkState>,
        isMonitoringEnabled: Boolean,
    ) {
        // Pins each connection's starting state, see BackgroundAudioControl.canControlSession.
        devices.filter { it.isActive }.forEach { backgroundAudioControl.canControlSession(it) }

        // Linked, controllable anyway (battery exemption), or no longer managed at all (deleted).
        val controllable = devices.filter { it.address in notified && backgroundAudioControl.canControl(it) }
        val noLinkNeeded = linkStates.filterValues { !it.needsLink }.keys +
            notified.keys.filter { it !in linkStates } +
            controllable.map { it.address }
        noLinkNeeded.filter { it !in settled || it in notified }.forEach { address ->
            notifications.clearLinkNeeded(address)
            notified.remove(address)
        }
        settled.retainAll(noLinkNeeded)
        settled.addAll(noLinkNeeded)

        if (!isMonitoringEnabled) return

        devices
            .filter { it.isActive && it.type != SourceDevice.Type.PHONE_SPEAKER }
            .filter { linkStates[it.address].needsLink && !backgroundAudioControl.canControl(it) }
            .filter { notified[it.address] != it.config.lastConnected }
            .forEach { device ->
                if (notifications.showLinkNeeded(device.address, device.label)) {
                    notified[device.address] = device.config.lastConnected
                }
            }
    }

    private data class Snapshot(
        val devices: List<ManagedDevice>,
        val linkStates: Map<DeviceAddr, CompanionLinkState>,
        val isSynced: Boolean,
        val isMonitoringEnabled: Boolean,
    ) {
        override fun toString(): String =
            "Snapshot(active=${devices.filter { it.isActive }.map { it.address }}, links=$linkStates, " +
                "synced=$isSynced, monitoring=$isMonitoringEnabled)"
    }

    companion object {
        private val TAG = logTag("Monitor", "Companion", "AudioAccessGuard")
    }
}
