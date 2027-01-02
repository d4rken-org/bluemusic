package eu.darken.bluemusic.devices.ui.dashboard

import eu.darken.bluemusic.monitor.core.companion.CompanionLinkState
import android.app.Activity
import android.content.Intent
import dagger.hilt.android.lifecycle.HiltViewModel
import eu.darken.bluemusic.bluetooth.core.BluetoothRepo
import eu.darken.bluemusic.bluetooth.core.SourceDevice
import eu.darken.bluemusic.bluetooth.core.speaker.SpeakerDeviceProvider
import eu.darken.bluemusic.common.apps.AppInfo
import eu.darken.bluemusic.common.apps.AppRepo
import eu.darken.bluemusic.common.coroutine.DispatcherProvider
import eu.darken.bluemusic.common.debug.logging.log
import eu.darken.bluemusic.common.debug.logging.logTag
import eu.darken.bluemusic.common.navigation.Nav
import eu.darken.bluemusic.common.navigation.NavigationController
import eu.darken.bluemusic.common.permissions.PermissionHelper
import eu.darken.bluemusic.common.permissions.PermissionState
import eu.darken.bluemusic.common.permissions.PermissionStateTracker
import eu.darken.bluemusic.common.permissions.RuntimePermission
import eu.darken.bluemusic.common.review.ReviewTool
import eu.darken.bluemusic.common.ui.ViewModel4
import eu.darken.bluemusic.common.upgrade.UpgradeRepo
import eu.darken.bluemusic.common.upgrade.hasProAccess
import eu.darken.bluemusic.devices.core.DeviceAddr
import eu.darken.bluemusic.devices.core.DeviceLimits
import eu.darken.bluemusic.devices.core.DeviceRepo
import eu.darken.bluemusic.devices.core.DevicesSettings
import eu.darken.bluemusic.devices.core.ManagedDevice
import eu.darken.bluemusic.devices.core.NewDeviceCreator
import eu.darken.bluemusic.devices.core.currentDevices
import eu.darken.bluemusic.devices.core.getDevice
import eu.darken.bluemusic.devices.core.updateVolume
import eu.darken.bluemusic.eq.core.EqCoordinator
import eu.darken.bluemusic.eq.core.EqEligibility
import eu.darken.bluemusic.eq.ui.EqAppResolver
import eu.darken.bluemusic.eq.ui.EqStatus
import eu.darken.bluemusic.eq.ui.deriveEqStatus
import eu.darken.bluemusic.main.core.GeneralSettings
import eu.darken.bluemusic.monitor.core.BackgroundActivityGuard
import eu.darken.bluemusic.monitor.core.companion.CompanionAudioAccess
import eu.darken.bluemusic.monitor.core.companion.LinkRequest
import eu.darken.bluemusic.monitor.core.companion.needsLink
import eu.darken.bluemusic.monitor.core.audio.AudioStream
import eu.darken.bluemusic.monitor.core.audio.VolumeBand
import eu.darken.bluemusic.monitor.core.audio.VolumeLimitEnforcer
import eu.darken.bluemusic.monitor.core.audio.VolumeMode
import eu.darken.bluemusic.monitor.core.audio.VolumeModeTool
import eu.darken.bluemusic.monitor.core.ownership.AudioStreamOwnerRegistry
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.mapLatest
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.receiveAsFlow
import java.time.Instant
import javax.inject.Inject
import kotlin.time.Duration.Companion.milliseconds

@OptIn(FlowPreview::class, ExperimentalCoroutinesApi::class)
@HiltViewModel
class DashboardViewModel @Inject constructor(
    private val permissionHelper: PermissionHelper,
    private val permissionTracker: PermissionStateTracker,
    private val deviceRepo: DeviceRepo,
    private val volumeModeTool: VolumeModeTool,
    private val limitEnforcer: VolumeLimitEnforcer,
    private val ownerRegistry: AudioStreamOwnerRegistry,
    private val upgradeRepo: UpgradeRepo,
    bluetoothSource: BluetoothRepo,
    private val generalSettings: GeneralSettings,
    private val devicesSettings: DevicesSettings,
    private val deviceCreator: NewDeviceCreator,
    private val speakerProvider: SpeakerDeviceProvider,
    private val reviewTool: ReviewTool,
    private val eqAppResolver: EqAppResolver,
    private val backgroundActivityGuard: BackgroundActivityGuard,
    private val companionAudioAccess: CompanionAudioAccess,
    eqCoordinator: EqCoordinator,
    eqEligibility: EqEligibility,
    dispatcherProvider: DispatcherProvider,
    navCtrl: NavigationController,
    appRepo: AppRepo,
) : ViewModel4(dispatcherProvider, logTag("Devices", "Managed", "VM"), navCtrl) {

    private val eventChannel = Channel<DashboardEvent>()
    val events = eventChannel.receiveAsFlow()

    private val devicesFlow = deviceRepo.devices

    private val batteryOptimizationHintFlow = combine(
        flow {
            while (true) {
                emit(System.currentTimeMillis())
                delay(1000)
            }
        },
        generalSettings.isBatteryOptimizationHintDismissed.flow,
        devicesFlow,
        devicesSettings.isEnabled.flow,
        combine(companionAudioAccess.linkStates, companionAudioAccess.isSynced) { states, synced -> states to synced },
    ) { _, isDismissed, devices, isMonitoringEnabled, (linkStates, isSynced) ->
        val isRequired = isMonitoringEnabled && batteryExemptionRequired(devices)
        val isRelevant = batteryHintRelevant(devices, linkStates, isSynced)
        BatteryHint(
            hint = permissionHelper.getBatteryOptimizationHint(isDismissed = (isDismissed || !isRelevant) && !isRequired),
            isRequired = isRequired,
        )
    }

    /**
     * Linking gets BlueMusic the system's own exemption while the device is around, so the optional hint stays only
     * while an enabled Bluetooth device is unlinked, or on phones that can't link once any device is enabled.
     * Unknown before the first sync.
     */
    private fun batteryHintRelevant(
        devices: List<ManagedDevice>,
        linkStates: Map<DeviceAddr, CompanionLinkState>,
        isSynced: Boolean,
    ): Boolean {
        if (!companionAudioAccess.isSupported) return devices.any { it.isEnabled }
        if (!isSynced) return false
        return devices.any { device ->
            device.isEnabled && device.type != SourceDevice.Type.PHONE_SPEAKER && linkStates[device.address].needsLink
        }
    }

    /**
     * On Android 17 a write from the background only applies with audio control. A linked device's
     * presence gives that; the phone speaker has nothing to link, and some devices can't link at all,
     * which leaves the battery exemption.
     */
    private fun batteryExemptionRequired(devices: List<ManagedDevice>): Boolean {
        if (!companionAudioAccess.isAudioHardeningApplicable) return false
        if (!companionAudioAccess.isSupported && devices.any { it.isEnabled }) return true
        return devices.any { device ->
            device.type == SourceDevice.Type.PHONE_SPEAKER && device.isEnabled &&
                (device.volumeLock || device.volumeObserving || device.volumeRateLimiter ||
                    device.hasEffectiveVolumeLimit || device.volumeSaveOnDisconnect)
        }
    }

    private data class BatteryHint(
        val hint: PermissionHelper.PermissionHint,
        val isRequired: Boolean,
    )

    @Volatile private var pendingLinkRequestId: Long? = null

    init {
        launch {
            companionAudioAccess.linkFailures.collect { failure ->
                if (failure.requestId == pendingLinkRequestId) eventChannel.send(DashboardEvent.CompanionLinkFailed)
            }
        }
    }

    private val needsOverlayFlow = flow {
        while (true) {
            // Piggyback on this poll to retire the blocked-action notification: granting the permission
            // from the system settings or a device's banner doesn't otherwise reach the monitor until
            // the next connect event, which can be hours away.
            backgroundActivityGuard.syncNotificationState()
            emit(permissionHelper.needsOverlayPermission())
            delay(1000)
        }
    }.distinctUntilChanged()

    private val notificationHintFlow = combine(
        permissionTracker.state(RuntimePermission.NOTIFICATIONS),
        generalSettings.isNotificationPermissionHintDismissed.flow,
    ) { permission, isDismissed ->
        NotificationHint(permission = permission, isDismissed = isDismissed)
    }

    private data class NotificationHint(
        val permission: PermissionState,
        val isDismissed: Boolean,
    )

    private val dndAccessHintFlow = combine(
        flow {
            while (true) {
                emit(System.currentTimeMillis())
                delay(1000)
            }
        },
        generalSettings.isDndAccessHintDismissed.flow,
        devicesFlow,
    ) { _, isDismissed, devices ->
        val hasDevicesNeedingDnd = devices.any { device ->
            device.getVolume(AudioStream.Type.RINGTONE) != null ||
                device.getVolume(AudioStream.Type.NOTIFICATION) != null ||
                device.dndMode != null
        }
        permissionHelper.getDndAccessHint(isDismissed, hasDevicesNeedingDnd)
    }

    /**
     * At most one device can have the equalizer running, so the dashboard only ever tracks that one.
     *
     * Debounced like the equalizer screen's own row: players announce a close/open pair around every
     * track change, and the dashboard has no business flickering along with it.
     */
    private val eqStatusFlow: Flow<EqStatusFor?> = combine(
        devicesFlow,
        eqEligibility.hasEngine,
        eqCoordinator.targetAddress,
        eqCoordinator.sessionState,
    ) { devices, hasEngine, targetAddress, sessionState ->
        val address = targetAddress ?: return@combine null
        val device = devices.firstOrNull { it.address == address } ?: return@combine null
        deriveEqStatus(
            deviceAddress = address,
            eqEnabled = device.eqEnabled,
            hasCapabilities = hasEngine,
            targetAddress = targetAddress,
            sessionState = sessionState,
        )?.let { EqStatusFor(address, it) }
    }
        .distinctUntilChanged()
        .debounce(EQ_STATUS_DEBOUNCE)
        .mapLatest { statusFor -> statusFor?.let { it.copy(status = eqAppResolver.resolved(it.status)) } }

    // Both sections from one snapshot, so a device that pairs again never shows in both.
    private val deviceListsFlow = eu.darken.bluemusic.common.flow.combine(
        deviceRepo.snapshots,
        appRepo.apps,
        ownerRegistry.ownerSnapshots,
        companionAudioAccess.linkStates,
        devicesSettings.companionLinkDismissed.flow,
        needsOverlayFlow,
    ) { snapshot, appInfos, ownerSnapshot, linkStates, linkDismissed, needsOverlay ->
        val devices = snapshot.devices
        val appInfoMap = appInfos.associateBy { it.packageName }
        val isLinkRequired = companionAudioAccess.isAudioHardeningApplicable
        val ownerAddresses = ownerSnapshot.ownerAddresses.toSet()
        val devicesWithApps = devices.map { device ->
            DeviceWithApps(
                device = device,
                needsCompanionLink = linkStates[device.address].needsLink &&
                    (isLinkRequired || (device.isEnabled && device.address !in linkDismissed)),
                isCompanionLinkRequired = isLinkRequired,
                isConnectActionBlocked = needsOverlay && device.hasConnectActions,
                launchApps = device.launchPkgs.mapNotNull { pkgName ->
                    appInfoMap[pkgName]
                },
                volumeBands = AudioStream.Type.entries.mapNotNull { type ->
                    val band = if (device.address in ownerAddresses) {
                        // Same range [DashboardAction.AdjustVolume] will write through, so the
                        // travel the slider offers is the travel the hardware will accept.
                        limitEnforcer.allowedBand(device.getStreamId(type), devices, ownerAddresses)
                    } else {
                        // Not an owner: nothing is applied to the hardware, its own bounds are
                        // all that describe what it will be restored to.
                        device.getVolumeBand(type)
                    }
                    band?.let { type to it }
                }.toMap(),
            )
        }
        DeviceLists(
            devicesWithApps = devicesWithApps,
            unpairedConfigs = snapshot.unpaired.map { config ->
                UnpairedConfig(
                    address = config.address,
                    label = config.customName?.takeIf { it.isNotBlank() } ?: config.address,
                    lastConnected = Instant.ofEpochMilli(config.lastConnected),
                )
            },
            hasStoredConfigs = snapshot.hasStoredConfigs,
            hasSuccessfulBondRead = snapshot.hasSuccessfulBondRead,
        )
    }

    private data class DeviceLists(
        val devicesWithApps: List<DeviceWithApps>,
        val unpairedConfigs: List<UnpairedConfig>,
        val hasStoredConfigs: Boolean,
        val hasSuccessfulBondRead: Boolean,
    )

    val state = eu.darken.bluemusic.common.flow.combine(
        upgradeRepo.upgradeInfo,
        bluetoothSource.state,
        deviceListsFlow,
        batteryOptimizationHintFlow,
        notificationHintFlow,
        permissionTracker.state(RuntimePermission.BLUETOOTH),
        dndAccessHintFlow,
        devicesSettings.lockedDevices.flow,
        generalSettings.isSpeakerHintDismissed.flow,
        // The review prompt is a nice-to-have: a failing review backend must never take the whole
        // dashboard down with it, so it falls back to "don't ask".
        reviewTool.state.catch { e ->
            if (e is kotlinx.coroutines.CancellationException) throw e
            emit(ReviewTool.State())
        },
        // Seeded, so the debounce and the equalizer engine probe behind it can never hold up the
        // dashboard itself.
        eqStatusFlow.onStart { emit(null) },
        devicesSettings.isEnabled.flow,
    ) { upgradeInfo, bluetoothState, deviceLists, batteryHint, notificationHint, bluetoothPermission, dndHint, lockedDevices, speakerHintDismissed, review, eqStatus, isMonitoringEnabled ->
        val devicesWithApps = deviceLists.devicesWithApps
        val showSpeakerHint = !speakerHintDismissed &&
            devicesWithApps.any { it.device.type != SourceDevice.Type.PHONE_SPEAKER } &&
            devicesWithApps.none { it.device.type == SourceDevice.Type.PHONE_SPEAKER }
        // Waits for a paired device, so a new user's first card is the add-first-device card.
        val showNotificationHint = notificationHint.permission != PermissionState.GRANTED &&
            !notificationHint.isDismissed &&
            devicesWithApps.isNotEmpty()
        State(
            isProVersion = upgradeInfo.isPro,
            isBluetoothEnabled = bluetoothState.isEnabled,
            hasBluetoothPermission = bluetoothState.hasPermission,
            devicesWithApps = devicesWithApps,
            unpairedConfigs = deviceLists.unpairedConfigs,
            hasStoredConfigs = deviceLists.hasStoredConfigs,
            hasSuccessfulBondRead = deviceLists.hasSuccessfulBondRead,
            bluetoothPermission = bluetoothPermission,
            notificationPermission = notificationHint.permission,
            lockedDevices = lockedDevices,
            showBatteryOptimizationHint = batteryHint.hint.shouldShow,
            batteryOptimizationIntent = batteryHint.hint.intent,
            isBatteryOptimizationRequired = batteryHint.isRequired,
            showNotificationPermissionHint = showNotificationHint,
            showDndAccessHint = dndHint.shouldShow,
            dndAccessIntent = dndHint.intent,
            showSpeakerHint = showSpeakerHint,
            // Lowest priority card: only asked for on an otherwise quiet dashboard, i.e. no hint or
            // permission card is competing for attention and the user actually has devices set up.
            showReviewCard = review.shouldAskForReview &&
                isMonitoringEnabled &&
                bluetoothState.hasPermission &&
                bluetoothState.isEnabled &&
                !batteryHint.hint.shouldShow &&
                devicesWithApps.none { it.isConnectActionBlocked } &&
                !dndHint.shouldShow &&
                !showNotificationHint &&
                !showSpeakerHint &&
                devicesWithApps.isNotEmpty(),
            eqStatus = eqStatus,
            isMonitoringEnabled = isMonitoringEnabled,
        )
    }.asStateFlow()

    data class DeviceWithApps(
        val device: ManagedDevice,
        val launchApps: List<AppInfo> = emptyList(),
        /** Per stream travel the sliders may offer, already resolved across the owner group. */
        val volumeBands: Map<AudioStream.Type, VolumeBand> = emptyMap(),
        /** The device's companion link prompt is shown. */
        val needsCompanionLink: Boolean = false,
        /** Android 17: without the link BlueMusic can't set its volumes; the prompt can't be dismissed. */
        val isCompanionLinkRequired: Boolean = false,
        /** The device has connect actions that Android blocks without the overlay permission. */
        val isConnectActionBlocked: Boolean = false,
    )

    /** A stored config whose device a successful bond read no longer lists; it can only be forgotten. */
    data class UnpairedConfig(
        val address: DeviceAddr,
        /** The custom name if one was set, else the address: the device's own name isn't stored. */
        val label: String,
        val lastConnected: Instant,
    )

    /** What the equalizer is doing, and which device it is doing it for. */
    data class EqStatusFor(
        val address: DeviceAddr,
        val status: EqStatus,
    )

    /** The blocking card above the hints. */
    sealed interface TopCard {
        /** Nothing stored: the add-first-device card in a permission mode. */
        data class AddFirstDevicePermission(val state: PermissionState) : TopCard

        /** Nothing stored, permission ok, Bluetooth off. */
        data object AddFirstDeviceBluetoothOff : TopCard

        /** Configs stored, no permission: the standalone permission card. */
        data class BluetoothPermission(val state: PermissionState) : TopCard

        /** Configs stored, permission ok, Bluetooth off. */
        data object BluetoothDisabled : TopCard
    }

    /** What stands in for the device lists while both are empty. */
    sealed interface EmptySlot {
        /** Nothing stored: the add-first-device card, ready to pick a device. */
        data object AddFirstDeviceReady : EmptySlot

        /** Configs stored but neither list has them because a bond read hasn't succeeded yet. */
        data object Loading : EmptySlot
    }

    data class State(
        val isProVersion: Boolean = false,
        val isBluetoothEnabled: Boolean = false,
        val hasBluetoothPermission: Boolean = true,
        val bluetoothPermission: PermissionState = PermissionState.GRANTED,
        val notificationPermission: PermissionState = PermissionState.GRANTED,
        val devicesWithApps: List<DeviceWithApps> = emptyList(),
        val unpairedConfigs: List<UnpairedConfig> = emptyList(),
        /** Any config is stored, including ones neither list shows because Bluetooth can't list their device. */
        val hasStoredConfigs: Boolean = false,
        val hasSuccessfulBondRead: Boolean = false,
        val lockedDevices: Set<DeviceAddr> = emptySet(),
        val isLoading: Boolean = false,
        val showBatteryOptimizationHint: Boolean = false,
        val batteryOptimizationIntent: Intent? = null,
        val isBatteryOptimizationRequired: Boolean = false,
        val showNotificationPermissionHint: Boolean = false,
        val showDndAccessHint: Boolean = false,
        val dndAccessIntent: Intent? = null,
        val showSpeakerHint: Boolean = false,
        val showReviewCard: Boolean = false,
        val eqStatus: EqStatusFor? = null,
        val isMonitoringEnabled: Boolean = true,
    ) {
        // Convenience property for backwards compatibility
        val devices: List<ManagedDevice> get() = devicesWithApps.map { it.device }

        val topCard: TopCard?
            get() = when {
                !hasBluetoothPermission && !hasStoredConfigs -> TopCard.AddFirstDevicePermission(cardPermission)
                !hasBluetoothPermission -> TopCard.BluetoothPermission(cardPermission)
                !isBluetoothEnabled && !hasStoredConfigs -> TopCard.AddFirstDeviceBluetoothOff
                !isBluetoothEnabled -> TopCard.BluetoothDisabled
                else -> null
            }

        val emptySlot: EmptySlot?
            get() = when {
                !hasBluetoothPermission || !isBluetoothEnabled -> null
                devicesWithApps.isNotEmpty() || unpairedConfigs.isNotEmpty() || isLoading -> null
                hasStoredConfigs && !hasSuccessfulBondRead -> EmptySlot.Loading
                else -> EmptySlot.AddFirstDeviceReady
            }

        // hasBluetoothPermission decides whether a permission card shows; a lagging GRANTED from the tracker reads as CAN_ASK.
        private val cardPermission: PermissionState
            get() = bluetoothPermission.takeIf { it != PermissionState.GRANTED } ?: PermissionState.CAN_ASK
    }

    // The upgrade icon is rendered off the passively collected state, which reports non-Pro while
    // billing is still settling. Through the gate, so an actual Pro user lands on the status view
    // instead of an acquisition screen that immediately navigates back out.
    fun onUpgradeClicked() = launch {
        log(tag) { "onUpgradeClicked()" }
        navTo(Nav.Main.Upgrade(manage = upgradeRepo.hasProAccess()))
    }

    // Play's in-app review flow needs the hosting Activity, which never belongs in a [DashboardAction]
    // value. Kept symmetrical with its dismiss counterpart, same shape as [onUpgradeClicked].
    fun reviewNow(activity: Activity) = launch {
        log(tag) { "reviewNow($activity)" }
        reviewTool.reviewNow(activity)
    }

    /** The consent screen of [requestId] returned; [launchFailed] when it could not even be shown. */
    fun onCompanionLinkResult(requestId: Long, launchFailed: Boolean) = launch {
        // pendingLinkRequestId stays set: CDM can report the failure after the consent screen returned.
        companionAudioAccess.finishLink(requestId)
        if (launchFailed) eventChannel.send(DashboardEvent.CompanionLinkFailed)
    }

    /** Associations can change outside BlueMusic (system settings), and there is no listener for that. */
    fun refreshCompanionLinks() {
        companionAudioAccess.refresh()
    }

    fun manifestPermission(permission: RuntimePermission): String? = permissionTracker.manifestPermission(permission)

    fun onPermissionRationale(permission: RuntimePermission, showRationale: Boolean) =
        permissionTracker.updateRationale(permission, showRationale)

    fun onPermissionResult(permission: RuntimePermission, granted: Boolean, showRationale: Boolean) =
        permissionTracker.onRequestResult(permission, granted, showRationale)

    fun reviewDismiss() = launch {
        log(tag) { "reviewDismiss()" }
        reviewTool.dismiss()
    }

    fun action(action: DashboardAction) = launch {
        log(tag) { "action: $action" }
        when (action) {
            is DashboardAction.EnableMonitoring -> {
                devicesSettings.setEnabled(true)
            }

            is DashboardAction.RequestPermission -> {
                permissionTracker.onRequestLaunched(action.permission)
                eventChannel.send(DashboardEvent.RequestPermission(action.permission))
            }

            is DashboardAction.OpenPermissionSettings -> {
                eventChannel.send(DashboardEvent.OpenSettings(permissionTracker.settingsIntents(action.permission)))
            }

            is DashboardAction.FixConnectActions -> {
                eventChannel.send(DashboardEvent.OpenOverlaySettings)
            }

            is DashboardAction.LinkCompanion -> {
                when (val request = companionAudioAccess.link(action.addr)) {
                    is LinkRequest.Consent -> {
                        pendingLinkRequestId = request.requestId
                        eventChannel.send(DashboardEvent.LaunchCompanionConsent(request))
                    }

                    LinkRequest.Failed -> eventChannel.send(DashboardEvent.CompanionLinkFailed)
                    LinkRequest.Busy, LinkRequest.Cancelled -> Unit
                }
            }

            is DashboardAction.DismissCompanionLink -> {
                launch { companionAudioAccess.dismissLinkPrompt(action.addr) }
            }

            is DashboardAction.DismissBatteryOptimizationHint -> {
                launch {
                    generalSettings.isBatteryOptimizationHintDismissed.update { true }
                }
            }

            is DashboardAction.DismissNotificationPermissionHint -> {
                launch {
                    generalSettings.isNotificationPermissionHintDismissed.update { true }
                }
            }

            is DashboardAction.DismissDndAccessHint -> {
                launch {
                    generalSettings.isDndAccessHintDismissed.update { true }
                }
            }

            is DashboardAction.DismissSpeakerHint -> {
                launch {
                    generalSettings.isSpeakerHintDismissed.update { true }
                }
            }

            is DashboardAction.AddSpeakerDevice -> {
                val devices = deviceRepo.devices.first()
                val speakerAddr = speakerProvider.address

                if (devices.any { it.type == SourceDevice.Type.PHONE_SPEAKER }) {
                    navTo(Nav.Main.DeviceConfig(speakerAddr))
                    return@launch
                }

                if (devices.size >= DeviceLimits.FREE_DEVICE_LIMIT && !upgradeRepo.hasProAccess()) {
                    navTo(Nav.Main.Upgrade())
                    return@launch
                }

                deviceCreator.createNewdevice(speakerAddr)
                navTo(Nav.Main.DeviceConfig(speakerAddr))
            }

            is DashboardAction.ToggleAdjustmentLock -> {
                devicesSettings.lockedDevices.update { locked ->
                    if (action.addr in locked) locked - action.addr else locked + action.addr
                }
            }

            is DashboardAction.ForgetUnpaired -> {
                // The device may have paired again while the dialog was open; its config is in use again then.
                val isUnpaired = deviceRepo.snapshots.first().unpaired.any { it.address == action.addr }
                if (!isUnpaired) {
                    log(tag) { "ForgetUnpaired: ${action.addr} is no longer unpaired, keeping it" }
                    return@launch
                }
                deviceRepo.deleteDevice(action.addr)
            }

            is DashboardAction.AdjustVolume -> {
                val locked = devicesSettings.lockedDevices.flow.first()
                if (action.addr in locked) return@launch

                deviceRepo.updateDevice(action.addr) { oldConfig ->
                    oldConfig.updateVolume(action.type, action.volumeMode)
                }

                val device = deviceRepo.getDevice(action.addr)
                if (device?.isActive != true) return@launch

                val streamId = device.getStreamId(action.type)
                val ownerAddresses = ownerRegistry.ownerAddressesFor(streamId).toSet()
                // Only the routed device may touch the hardware. A non-owner's slider moves its
                // stored target, which is applied when that device becomes the routed one.
                if (device.address !in ownerAddresses) return@launch

                volumeModeTool.apply(
                    streamId = streamId,
                    streamType = action.type,
                    volumeMode = action.volumeMode,
                    visible = device.visibleAdjustments,
                    band = device.getVolumeBand(action.type),
                    allowedLevels = limitEnforcer.allowedLevels(
                        streamId = streamId,
                        devices = deviceRepo.currentDevices(),
                        ownerAddresses = ownerAddresses,
                    ),
                )
            }
        }
    }

    /** Launching apps, showing the home screen and waking the screen all start an activity from the background. */
    private val ManagedDevice.hasConnectActions: Boolean
        get() = launchPkgs.isNotEmpty() || showHomeScreen || keepAwake

    companion object {
        /** How long the session picture has to hold still before the dashboard follows it. */
        private val EQ_STATUS_DEBOUNCE = 400.milliseconds
    }
}
