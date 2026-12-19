package eu.darken.bluemusic.devices.ui.config

import eu.darken.bluemusic.monitor.core.companion.CompanionLinkState
import eu.darken.bluemusic.common.BlueMusicLinks
import eu.darken.bluemusic.common.WebpageTool
import android.annotation.SuppressLint
import dagger.assisted.Assisted
import dagger.assisted.AssistedFactory
import dagger.assisted.AssistedInject
import dagger.hilt.android.lifecycle.HiltViewModel
import eu.darken.bluemusic.common.apps.AppRepo
import eu.darken.bluemusic.common.coroutine.DispatcherProvider
import eu.darken.bluemusic.common.debug.logging.log
import eu.darken.bluemusic.common.debug.logging.logTag
import eu.darken.bluemusic.common.flow.SingleEventFlow
import eu.darken.bluemusic.common.navigation.Nav
import eu.darken.bluemusic.common.navigation.NavigationController
import eu.darken.bluemusic.common.permissions.PermissionHelper
import eu.darken.bluemusic.monitor.core.companion.CompanionAudioAccess
import eu.darken.bluemusic.monitor.core.companion.LinkRequest
import eu.darken.bluemusic.monitor.core.companion.needsLink
import eu.darken.bluemusic.common.ui.ViewModel4
import eu.darken.bluemusic.common.upgrade.UpgradeRepo
import eu.darken.bluemusic.common.upgrade.allowsProFeatures
import eu.darken.bluemusic.common.upgrade.isProForUi
import eu.darken.bluemusic.devices.core.DeviceAddr
import eu.darken.bluemusic.devices.core.DeviceRepo
import eu.darken.bluemusic.devices.core.database.DeviceConfigEntity
import eu.darken.bluemusic.devices.core.ManagedDevice
import eu.darken.bluemusic.devices.core.observeDevice
import eu.darken.bluemusic.devices.core.ToggleResult
import eu.darken.bluemusic.devices.core.toggleProFeature
import eu.darken.bluemusic.devices.core.toggleVolumeLimit
import eu.darken.bluemusic.devices.core.toggleVolumeLock
import eu.darken.bluemusic.devices.core.updateVolume
import eu.darken.bluemusic.eq.core.EqCapabilities
import eu.darken.bluemusic.monitor.core.audio.AudioStream
import eu.darken.bluemusic.monitor.core.audio.VolumeTool
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import java.time.Duration


@HiltViewModel(assistedFactory = DeviceConfigViewModel.Factory::class)
class DeviceConfigViewModel @AssistedInject constructor(
    @Assisted private val deviceAddress: DeviceAddr,
    private val deviceRepo: DeviceRepo,
    private val volumeTool: VolumeTool,
    private val upgradeRepo: UpgradeRepo,
    appRepo: AppRepo,
    private val eqCapabilities: EqCapabilities,
    dispatcherProvider: DispatcherProvider,
    navCtrl: NavigationController,
    private val permissionHelper: PermissionHelper,
    private val companionAudioAccess: CompanionAudioAccess,
    private val webpageTool: WebpageTool,
) : ViewModel4(dispatcherProvider, logTag("Devices", "Config", "VM"), navCtrl) {

    data class State(
        val device: ManagedDevice,
        /** The device can be linked as companion device and isn't. */
        val needsCompanionLink: Boolean = false,
        /** Android 17: without the link BlueMusic can't set the device's volumes. */
        val isCompanionLinkRequired: Boolean = false,
        val isCompanionLinked: Boolean = false,
        /** An association exists, whether or not its presence is observed. */
        val hasCompanionAssociation: Boolean = false,
        val isProVersion: Boolean = false,
        val isLoading: Boolean = true,
        val error: String? = null,
        val launchAppLabel: String? = null,
        val launchAppLabels: List<String> = emptyList(),
        val eqCapabilities: EqCapabilities.Caps? = null,
    )

    val events = SingleEventFlow<ConfigEvent>()

    init {
        // Probing the engine takes a moment, and the screen is about far more than the equalizer:
        // the curve preview shows up once the answer is in, nothing waits for it.
        launch { eqCapabilities.refreshIfNeeded() }
    }

    val state = combine(
        upgradeRepo.upgradeInfo,
        deviceRepo.observeDevice(deviceAddress).filterNotNull(),
        appRepo.apps,
        eqCapabilities.capabilities,
        companionAudioAccess.linkStates,
    ) { upgradeInfo, device, appInfos, eqCaps, linkStates ->
        val appInfoMap = appInfos.associateBy { it.packageName }
        
        // For backward compatibility, show first app if any
        val launchAppLabel = device.launchPkgs.firstOrNull()?.let { pkg ->
            appInfoMap[pkg]?.label
        }
        
        val launchAppLabels = device.launchPkgs.mapNotNull { pkg ->
            appInfoMap[pkg]?.label
        }
        
        State(
            device = device,
            needsCompanionLink = linkStates[device.address].needsLink,
            isCompanionLinkRequired = companionAudioAccess.isAudioHardeningApplicable,
            isCompanionLinked = linkStates[device.address] == CompanionLinkState.LINKED,
            hasCompanionAssociation = linkStates[device.address] == CompanionLinkState.LINKED ||
                linkStates[device.address] == CompanionLinkState.OBSERVE_FAILED,
            isProVersion = upgradeInfo.allowsProFeatures,
            launchAppLabel = launchAppLabel,
            launchAppLabels = launchAppLabels,
            eqCapabilities = eqCaps,
        )
    }.asStateFlow()

    private suspend fun currentState(): State = state.filterNotNull().first()

    private suspend fun toggleGated(
        isOn: (DeviceConfigEntity) -> Boolean,
        set: (DeviceConfigEntity, Boolean) -> DeviceConfigEntity,
    ) {
        val result = deviceRepo.toggleProFeature(deviceAddress, upgradeRepo, isOn, set)
        if (result == ToggleResult.NOT_PRO) events.emit(ConfigEvent.RequiresPro)
    }

    @Volatile private var pendingLinkRequestId: Long? = null

    init {
        launch {
            companionAudioAccess.linkFailures.collect { failure ->
                if (failure.requestId == pendingLinkRequestId) events.emit(ConfigEvent.CompanionLinkFailed)
            }
        }
    }

    /** The consent screen of [requestId] returned; [launchFailed] when it could not even be shown. */
    fun onCompanionLinkResult(requestId: Long, launchFailed: Boolean) = launch {
        // pendingLinkRequestId stays set: CDM can report the failure after the consent screen returned.
        companionAudioAccess.finishLink(requestId)
        if (launchFailed) events.emit(ConfigEvent.CompanionLinkFailed)
    }

    fun refreshCompanionLinks() {
        companionAudioAccess.refresh()
    }

    fun handleAction(action: ConfigAction) = launch {
        log(tag) { "handleAction: $action" }
        when (action) {
            is ConfigAction.DeleteDevice -> {
                if (!action.confirmed) {
                    // Show delete confirmation dialog
                    events.emit(ConfigEvent.ShowDeleteDialog)
                }
            }

            is ConfigAction.OnLinkCompanion -> {
                when (val request = companionAudioAccess.link(deviceAddress)) {
                    is LinkRequest.Consent -> {
                        pendingLinkRequestId = request.requestId
                        events.emit(ConfigEvent.LaunchCompanionConsent(request))
                    }

                    LinkRequest.Failed -> events.emit(ConfigEvent.CompanionLinkFailed)
                    LinkRequest.Busy, LinkRequest.Cancelled -> Unit
                }
            }

            is ConfigAction.OnOpenCompanionLinkDocs -> {
                webpageTool.open(BlueMusicLinks.COMPANION_LINK)
            }

            is ConfigAction.OnUnlinkCompanion -> events.emit(ConfigEvent.ShowUnlinkCompanionDialog)

            is ConfigAction.OnConfirmUnlinkCompanion -> {
                if (!companionAudioAccess.unlink(deviceAddress)) events.emit(ConfigEvent.CompanionUnlinkFailed)
            }

            is ConfigAction.OnConfirmDelete -> {
                if (action.confirmed) {
                    // Delete the device and navigate back
                    deviceRepo.deleteDevice(deviceAddress)
                    events.emit(ConfigEvent.NavigateBack)
                }
            }

            is ConfigAction.OnEditAdjustmentDelay -> {
                deviceRepo.updateDevice(deviceAddress) { oldConfig ->
                    oldConfig.copy(adjustmentDelay = action.delay?.toMillis())
                }
            }

            is ConfigAction.OnEditAdjustmentDelayClicked -> {
                val device = currentState().device
                val currentDelay = device.adjustmentDelay
                events.emit(ConfigEvent.ShowAdjustmentDelayDialog(currentDelay))
            }

            is ConfigAction.OnEditMonitoringDuration -> {
                deviceRepo.updateDevice(deviceAddress) { oldConfig ->
                    oldConfig.copy(monitoringDuration = action.duration?.toMillis())
                }
            }

            is ConfigAction.OnEditMonitoringDurationClicked -> {
                val device = currentState().device
                val currentDuration = device.monitoringDuration
                events.emit(ConfigEvent.ShowMonitoringDurationDialog(currentDuration))
            }

            is ConfigAction.OnEditReactionDelay -> {
                deviceRepo.updateDevice(deviceAddress) { oldConfig ->
                    oldConfig.copy(actionDelay = action.delay?.toMillis())
                }
            }

            is ConfigAction.OnEditReactionDelayClicked -> {
                val device = currentState().device
                val currentDelay = device.actionDelay
                events.emit(ConfigEvent.ShowReactionDelayDialog(currentDelay))
            }

            is ConfigAction.OnEditVolumeRateLimitIncrease -> {
                deviceRepo.updateDevice(deviceAddress) { oldConfig ->
                    oldConfig.copy(volumeRateLimitIncreaseMs = action.duration?.toMillis())
                }
            }

            is ConfigAction.OnEditVolumeRateLimitDecrease -> {
                deviceRepo.updateDevice(deviceAddress) { oldConfig ->
                    oldConfig.copy(volumeRateLimitDecreaseMs = action.duration?.toMillis())
                }
            }

            is ConfigAction.OnEditVolumeRateLimitIncreaseClicked -> {
                val device = currentState().device
                val currentLimit = Duration.ofMillis(device.volumeRateLimitIncreaseMs)
                events.emit(ConfigEvent.ShowVolumeRateLimitIncreaseDialog(currentLimit))
            }

            is ConfigAction.OnEditVolumeRateLimitDecreaseClicked -> {
                val device = currentState().device
                val currentLimit = Duration.ofMillis(device.volumeRateLimitDecreaseMs)
                events.emit(ConfigEvent.ShowVolumeRateLimitDecreaseDialog(currentLimit))
            }

            is ConfigAction.OnLaunchAppClicked -> {
                if (!upgradeRepo.isProForUi()) {
                    events.emit(ConfigEvent.RequiresPro)
                } else {
                    navTo(Nav.Main.AppSelection(deviceAddress))
                }
            }

            // Not gated: the equalizer screen is where the feature is explained and enabled, the
            // upsell happens there when the switch is flipped.
            is ConfigAction.OnEqClicked -> navTo(Nav.Main.DeviceEq(deviceAddress))

            is ConfigAction.OnToggleEq -> toggleGated({ it.eqEnabled }) { config, on ->
                config.copy(eqEnabled = on)
            }

            is ConfigAction.OnRename -> {
                deviceRepo.renameDevice(deviceAddress, action.newName)
            }

            is ConfigAction.OnRenameClicked -> {
                val device = currentState().device
                events.emit(ConfigEvent.ShowRenameDialog(device.label))
            }

            is ConfigAction.OnToggleAutoPlay -> toggleGated({ it.autoplay }) { config, on ->
                config.copy(autoplay = on)
            }

            is ConfigAction.OnEditAutoplayKeycodesClicked -> {
                if (!upgradeRepo.isProForUi()) {
                    events.emit(ConfigEvent.RequiresPro)
                } else {
                    events.emit(ConfigEvent.ShowAutoplayKeycodesDialog)
                }
            }

            is ConfigAction.OnEditAutoplayKeycodes -> {
                deviceRepo.updateDevice(deviceAddress) { oldConfig ->
                    oldConfig.copy(autoplayKeycodes = action.keycodes)
                }
            }

            is ConfigAction.OnToggleKeepAwake -> deviceRepo.updateDevice(deviceAddress) { oldConfig ->
                oldConfig.copy(keepAwake = !oldConfig.keepAwake)
            }

            is ConfigAction.OnToggleNudgeVolume -> deviceRepo.updateDevice(deviceAddress) { oldConfig ->
                oldConfig.copy(nudgeVolume = !oldConfig.nudgeVolume)
            }

            is ConfigAction.OnToggleVisibleAdjustments -> deviceRepo.updateDevice(deviceAddress) { oldConfig ->
                oldConfig.copy(visibleAdjustments = if (oldConfig.visibleAdjustments == null) false else !oldConfig.visibleAdjustments)
            }

            is ConfigAction.OnToggleShowHomeScreen -> toggleGated({ it.showHomeScreen }) { config, on ->
                config.copy(showHomeScreen = on)
            }

            is ConfigAction.OnToggleVolumeLock -> {
                val result = deviceRepo.toggleVolumeLock(deviceAddress, upgradeRepo)
                if (result == ToggleResult.NOT_PRO) events.emit(ConfigEvent.RequiresPro)
            }

            is ConfigAction.OnToggleVolumeLimit -> {
                val result = deviceRepo.toggleVolumeLimit(deviceAddress, upgradeRepo)
                if (result == ToggleResult.NOT_PRO) events.emit(ConfigEvent.RequiresPro)
            }

            // Not gated: the limit screen is where the bounds are set and the switch is explained,
            // the upsell happens there when it is flipped.
            is ConfigAction.OnVolumeLimitClicked -> navTo(Nav.Main.DeviceVolumeLimit(deviceAddress))

            is ConfigAction.OnToggleVolumeObserving -> deviceRepo.updateDevice(deviceAddress) { oldConfig ->
                oldConfig.copy(
                    volumeObserving = !oldConfig.volumeObserving,
                )
            }

            is ConfigAction.OnToggleVolumeSaveOnDisconnect -> deviceRepo.updateDevice(deviceAddress) { oldConfig ->
                oldConfig.copy(volumeSaveOnDisconnect = !oldConfig.volumeSaveOnDisconnect)
            }

            is ConfigAction.OnToggleVolumeRestoreOnRegain -> deviceRepo.updateDevice(deviceAddress) { oldConfig ->
                oldConfig.copy(volumeRestoreOnRegain = !oldConfig.volumeRestoreOnRegain)
            }

            is ConfigAction.OnToggleVolumeRateLimiter -> toggleGated({ it.volumeRateLimiter }) { config, on ->
                config.copy(volumeRateLimiter = on)
            }

            is ConfigAction.OnUpgradeClicked -> {
                if (!upgradeRepo.isProForUi()) events.emit(ConfigEvent.RequiresPro)
            }

            is ConfigAction.OnToggleVolume -> {
                val device = currentState().device

                // Check if trying to enable a volume type that requires notification policy access
                if (device.getVolume(action.type) == null) {
                    when (action.type) {
                        AudioStream.Type.RINGTONE -> {
                            if (!permissionHelper.hasNotificationPolicyAccess()) {
                                @SuppressLint("NewApi")
                                val intent = permissionHelper.getNotificationPolicyAccessIntent()
                                events.emit(
                                    ConfigEvent.RequiresNotificationPolicyAccess(
                                        intent,
                                        ConfigEvent.RequiresNotificationPolicyAccess.Feature.RINGTONE
                                    )
                                )
                                return@launch
                            }
                        }

                        AudioStream.Type.NOTIFICATION -> {
                            if (!permissionHelper.hasNotificationPolicyAccess()) {
                                @SuppressLint("NewApi")
                                val intent = permissionHelper.getNotificationPolicyAccessIntent()
                                events.emit(
                                    ConfigEvent.RequiresNotificationPolicyAccess(
                                        intent,
                                        ConfigEvent.RequiresNotificationPolicyAccess.Feature.NOTIFICATION
                                    )
                                )
                                return@launch
                            }
                        }

                        else -> {
                            // Other volume types don't require notification policy access
                        }
                    }
                }

                val newVolume = if (device.getVolume(action.type) == null) {
                    volumeTool.getVolumePercentage(device.getStreamId(action.type))
                } else {
                    null
                }
                log(tag) { "toggleVolume: newVolume=$newVolume" }
                deviceRepo.updateDevice(device.address) { oldConfig ->
                    oldConfig.updateVolume(action.type, newVolume)
                }
            }

            is ConfigAction.OnToggleEnabled -> {
                deviceRepo.updateDevice(deviceAddress) { oldConfig ->
                    oldConfig.copy(isEnabled = !oldConfig.isEnabled)
                }
            }

            is ConfigAction.OnEditDndModeClicked -> {
                val device = currentState().device
                if (device.dndMode == null && !permissionHelper.hasNotificationPolicyAccess()) {
                    @SuppressLint("NewApi")
                    val intent = permissionHelper.getNotificationPolicyAccessIntent()
                    events.emit(
                        ConfigEvent.RequiresNotificationPolicyAccess(
                            intent,
                            ConfigEvent.RequiresNotificationPolicyAccess.Feature.DND
                        )
                    )
                } else {
                    events.emit(ConfigEvent.ShowDndModeDialog(device.dndMode))
                }
            }

            is ConfigAction.OnEditDndMode -> {
                deviceRepo.updateDevice(deviceAddress) { oldConfig ->
                    oldConfig.copy(dndMode = action.mode)
                }
            }

            is ConfigAction.OnEditConnectionAlertClicked -> {
                if (!upgradeRepo.isProForUi()) {
                    events.emit(ConfigEvent.RequiresPro)
                } else {
                    val device = currentState().device
                    events.emit(
                        ConfigEvent.ShowConnectionAlertDialog(
                            device.connectionAlertType,
                            device.connectionAlertSoundUri
                        )
                    )
                }
            }

            is ConfigAction.OnEditConnectionAlertType -> {
                deviceRepo.updateDevice(deviceAddress) { oldConfig ->
                    oldConfig.copy(connectionAlertType = action.type)
                }
            }

            is ConfigAction.OnEditConnectionAlertSoundUri -> {
                deviceRepo.updateDevice(deviceAddress) { oldConfig ->
                    oldConfig.copy(connectionAlertSoundUri = action.uri)
                }
            }
        }
    }


    @AssistedFactory
    interface Factory {
        fun create(deviceAddress: DeviceAddr): DeviceConfigViewModel
    }
}
