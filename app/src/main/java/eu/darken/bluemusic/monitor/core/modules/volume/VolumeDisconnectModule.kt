package eu.darken.bluemusic.monitor.core.modules.volume

import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import dagger.multibindings.IntoSet
import eu.darken.bluemusic.bluetooth.core.SourceDevice
import eu.darken.bluemusic.common.debug.logging.Logging.Priority.INFO
import eu.darken.bluemusic.common.debug.logging.Logging.Priority.VERBOSE
import eu.darken.bluemusic.common.debug.logging.Logging.Priority.WARN
import eu.darken.bluemusic.common.debug.logging.log
import eu.darken.bluemusic.common.debug.logging.logTag
import eu.darken.bluemusic.devices.core.DeviceRepo
import eu.darken.bluemusic.devices.core.currentDevices
import eu.darken.bluemusic.devices.core.getVolume
import eu.darken.bluemusic.devices.core.updateVolume
import eu.darken.bluemusic.monitor.core.audio.AudioStream
import eu.darken.bluemusic.monitor.core.audio.RingerMode
import eu.darken.bluemusic.monitor.core.audio.RingerTool
import eu.darken.bluemusic.monitor.core.audio.RouteVerdict
import eu.darken.bluemusic.monitor.core.audio.VolumeMode
import eu.darken.bluemusic.monitor.core.audio.VolumeTool
import eu.darken.bluemusic.monitor.core.companion.BackgroundAudioControl
import eu.darken.bluemusic.monitor.core.audio.levelToPercentage
import eu.darken.bluemusic.monitor.core.audio.percentageToLevel
import eu.darken.bluemusic.monitor.core.audio.routeVerdict
import eu.darken.bluemusic.monitor.core.modules.ConnectionModule
import eu.darken.bluemusic.monitor.core.modules.DeviceEvent
import eu.darken.bluemusic.monitor.core.modules.SettlePolicy
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class VolumeDisconnectModule @Inject constructor(
    private val volumeTool: VolumeTool,
    private val ringerTool: RingerTool,
    private val deviceRepo: DeviceRepo,
    private val backgroundAudioControl: BackgroundAudioControl,
) : ConnectionModule {

    override val tag: String
        get() = TAG

    override val priority: Int = 1 // Run early to capture volumes before other modules
    override val cancellable: Boolean = false

    private fun isApplicable(event: DeviceEvent): Boolean =
        event is DeviceEvent.Disconnected && event.device.volumeSaveOnDisconnect

    override fun appliesTo(event: DeviceEvent): Boolean = isApplicable(event)

    /**
     * Always runs immediately — capturing the pre-reroute volume snapshot needs to happen
     * before the BT route changes; waiting the settle barrier would defeat the purpose.
     */
    override fun settlePolicy(event: DeviceEvent): SettlePolicy = SettlePolicy.Immediate

    override suspend fun handle(event: DeviceEvent) {
        if (!isApplicable(event)) return
        event as DeviceEvent.Disconnected

        val device = event.device

        val disconnectResult = event.disconnectResult
        if (disconnectResult != null && !disconnectResult.wasInOwnerGroup) {
            log(TAG, VERBOSE) { "Device ${device.label} was not in owner group, skipping disconnect save" }
            return
        }

        // The hardware level isn't the user's target if Android ignored BlueMusic's writes this session.
        if (!backgroundAudioControl.canControlSession(device)) {
            log(TAG, INFO) { "Skipping disconnect save for ${device.label}: no background audio control" }
            return
        }

        log(TAG, INFO) { "Saving volumes on disconnect for device ${device.label}" }
        val route = event.volumeSnapshot?.route
        log(TAG, INFO) { "Media route at disconnect for ${device.label}: ${route?.description}" }
        // The whole owner group counts as agreement: when grouped bud A disconnects, the route
        // may already name its still-connected sibling B, and B's level is A's level too.
        val ownerAddresses = disconnectResult?.ownerGroupBefore?.toSet()?.takeIf { it.isNotEmpty() }
            ?: setOf(device.address)
        // Media is the only stream the route query can speak for (it asks
        // USAGE_MEDIA/CONTENT_TYPE_MUSIC), so a disagreeing route drops MUSIC alone and the
        // remaining streams still save as usual.
        val musicVerdict = routeVerdict(
            route = route,
            isPhoneSpeaker = device.type == SourceDevice.Type.PHONE_SPEAKER,
            ownerAddresses = ownerAddresses,
            knownAddresses = deviceRepo.currentDevices().map { it.address }.toSet(),
        )

        // TODO: RingerTool.getCurrentRingerMode() falls back to NORMAL on unknown
        // Android modes. If Android ever adds a new ringer mode, this module will
        // treat unreliable RINGTONE/NOTIFICATION reads as reliable. Broaden
        // RingerTool to expose an unknown/null state if the need arises.
        val ringerMode = ringerTool.getCurrentRingerMode()

        // Phase 1: use the pre-reroute volume snapshot captured synchronously
        // in MonitorEventReceiver.onReceive (~2ms after ACL_DISCONNECTED).
        // Falls back to a live hardware read if no snapshot is available
        // (e.g. events from FakeSpeakerEventDebouncer or test harnesses).
        val snapshots = AudioStream.Type.entries.mapNotNull { type ->
            if (device.getVolume(type) == null) return@mapNotNull null

            if (type == AudioStream.Type.MUSIC && musicVerdict == RouteVerdict.DISAGREE) {
                log(TAG, INFO) {
                    "Route disagrees with ${device.address}/${device.label}, skipping $type " +
                        "(route=${route?.description}, routedTo=${route?.addresses})"
                }
                return@mapNotNull null
            }

            val streamId = device.getStreamId(type)
            val snapshotLevel = event.volumeSnapshot?.levels?.get(streamId)
            val currentLevel: Int
            val maxLevel: Int
            val minLevel: Int
            if (snapshotLevel != null) {
                currentLevel = snapshotLevel.current
                minLevel = snapshotLevel.min
                maxLevel = snapshotLevel.max
                log(TAG, VERBOSE) { "$type: using pre-reroute snapshot (level=$currentLevel, min=$minLevel, max=$maxLevel)" }
            } else {
                currentLevel = volumeTool.getCurrentVolume(streamId)
                minLevel = volumeTool.getMinVolume(streamId)
                maxLevel = volumeTool.getMaxVolume(streamId)
                log(TAG, VERBOSE) { "$type: no snapshot, falling back to hardware read (level=$currentLevel, min=$minLevel, max=$maxLevel)" }
            }
            if (maxLevel <= 0 || currentLevel !in 0..maxLevel) {
                log(TAG, WARN) {
                    "Skipping $type, bad hardware read (level=$currentLevel max=$maxLevel)"
                }
                return@mapNotNull null
            }

            Snapshot(type, currentLevel, minLevel, maxLevel)
        }

        if (snapshots.isEmpty()) {
            log(TAG, VERBOSE) { "No streams to capture for ${device.label}" }
            return
        }

        // Phase 2: compare-and-write inside the updateDevice transaction so we
        // decide against the DB-fresh oldConfig, not the stale event.device.config
        // snapshot. A concurrent VolumeUpdateModule write (priority 10) between
        // dispatch and our turn would otherwise be clobbered.
        var writeCount = 0
        deviceRepo.updateDevice(device.address) { oldConfig ->
            var updated = oldConfig
            for (snap in snapshots) {
                val rawStored = oldConfig.getVolume(snap.type) ?: continue
                val savedMode = VolumeMode.fromFloat(rawStored)

                val hardwareNormal = VolumeMode.Normal(
                    levelToPercentage(snap.currentLevel, snap.minLevel, snap.maxLevel)
                )

                val currentMode: VolumeMode? = when (snap.type) {
                    AudioStream.Type.RINGTONE -> when (ringerMode) {
                        // The ringer mode is a system-wide singleton that may
                        // have been set by a DIFFERENT device's connect modules
                        // (e.g. AirPods set Silent, then FakeSpeaker disconnects
                        // — the speaker's save-on-disconnect sees Silent even
                        // though the speaker's own config says Normal).
                        //
                        // Disconnect-save can only reliably capture the volume
                        // level. Ringer mode sentinels (Silent/Vibrate) should
                        // come from the BVM UI or volumeObserving, not from
                        // reading shared system state at disconnect time.
                        RingerMode.NORMAL -> hardwareNormal
                        else -> null
                    }

                    AudioStream.Type.NOTIFICATION -> when (ringerMode) {
                        RingerMode.NORMAL -> hardwareNormal
                        else -> {
                            // Non-Normal ringer mode + STREAM_NOTIFICATION is
                            // ambiguous: some devices (Pixel) clamp it to 0 as
                            // a side effect of vibrate/silent coupling, other
                            // devices leave it under independent user control.
                            //
                            // Heuristic: if the hardware reports > 0, trust the
                            // user (they set it deliberately). If it reports 0,
                            // preserve the stored value — we can't distinguish
                            // "coupling clamp" from "user muted notification"
                            // on a single read, and preserving the last
                            // explicit value is the safer default on devices
                            // that couple.
                            //
                            // Known limitation: on non-coupling devices, a
                            // user intentionally setting notification to 0
                            // while in vibrate/silent ringer mode will NOT be
                            // captured by save-on-disconnect. This heuristic
                            // intentionally prefers preserving pre-existing
                            // values on coupling devices over guessing at the
                            // meaning of a single 0-read in non-Normal mode.
                            if (snap.currentLevel > 0) hardwareNormal else null
                        }
                    }

                    else -> hardwareNormal
                }

                if (currentMode == null) {
                    log(TAG, VERBOSE) {
                        "Skipping ${snap.type}, ringer=$ringerMode hardware=0 (preserving stored $savedMode)"
                    }
                    continue
                }

                val shouldWrite = when {
                    // Corrupt / unparseable float on disk — heal the record.
                    savedMode == null -> {
                        log(TAG, WARN) {
                            "Corrupt stored ${snap.type} value ($rawStored) for " +
                                "${device.label}, healing with $currentMode"
                        }
                        true
                    }
                    // Both Normal: compare discretized levels so we don't
                    // rewrite a higher-precision stored float with the
                    // discrete level/max ratio on every disconnect cycle.
                    savedMode is VolumeMode.Normal && currentMode is VolumeMode.Normal -> {
                        val savedLevel = percentageToLevel(savedMode.percentage, snap.minLevel, snap.maxLevel)
                        savedLevel != snap.currentLevel
                    }
                    // Structural equality on Silent/Vibrate (data objects).
                    savedMode == currentMode -> false
                    // Mode changed (e.g. Normal → Vibrate, or Vibrate → Normal
                    // after a user-driven ringer mode flip mid-session).
                    else -> true
                }

                if (shouldWrite) {
                    updated = updated.updateVolume(snap.type, currentMode)
                    writeCount++
                    log(TAG, VERBOSE) { "Capturing ${snap.type}: $currentMode for ${device.label}" }
                } else {
                    log(TAG, VERBOSE) { "Skipping ${snap.type}, no change for ${device.label}" }
                }
            }
            updated
        }

        if (writeCount == 0) {
            log(TAG, VERBOSE) { "No volume changes to save on disconnect for ${device.label}" }
        } else {
            log(TAG, INFO) { "Saved $writeCount volume settings on disconnect for ${device.label}" }
        }
    }

    private data class Snapshot(
        val type: AudioStream.Type,
        val currentLevel: Int,
        val minLevel: Int,
        val maxLevel: Int,
    )

    @Module @InstallIn(SingletonComponent::class)
    abstract class Mod {
        @Binds @IntoSet abstract fun bind(entry: VolumeDisconnectModule): ConnectionModule
    }

    companion object {
        private val TAG = logTag("Monitor", "Volume", "Disconnect", "Module")
    }
}
