package eu.darken.bluemusic.devices.ui.dashboard

import android.app.Activity
import android.content.Intent
import android.media.AudioManager
import eu.darken.bluemusic.bluetooth.core.BluetoothRepo
import eu.darken.bluemusic.bluetooth.core.SourceDevice
import eu.darken.bluemusic.bluetooth.core.SourceDeviceWrapper
import eu.darken.bluemusic.bluetooth.core.speaker.SpeakerDeviceProvider
import eu.darken.bluemusic.common.apps.AppRepo
import eu.darken.bluemusic.common.datastore.DataStoreValue
import eu.darken.bluemusic.common.navigation.Nav
import eu.darken.bluemusic.common.navigation.NavigationController
import eu.darken.bluemusic.common.permissions.PermissionHelper
import eu.darken.bluemusic.common.permissions.PermissionState
import eu.darken.bluemusic.common.permissions.PermissionStateTracker
import eu.darken.bluemusic.common.permissions.RuntimePermission
import eu.darken.bluemusic.common.review.ReviewTool
import eu.darken.bluemusic.common.upgrade.UpgradeRepo
import eu.darken.bluemusic.devices.core.DeviceAddr
import eu.darken.bluemusic.devices.core.DeviceRepo
import eu.darken.bluemusic.devices.core.DevicesSettings
import eu.darken.bluemusic.devices.core.ManagedDevice
import eu.darken.bluemusic.devices.core.NewDeviceCreator
import eu.darken.bluemusic.devices.core.database.DeviceConfigDao
import eu.darken.bluemusic.devices.core.database.DeviceConfigEntity
import eu.darken.bluemusic.devices.core.database.DeviceDatabase
import eu.darken.bluemusic.eq.core.EqCoordinator
import eu.darken.bluemusic.eq.core.EqEligibility
import eu.darken.bluemusic.eq.core.EqSession
import eu.darken.bluemusic.eq.core.EqSessionState
import eu.darken.bluemusic.eq.ui.EqAppResolver
import eu.darken.bluemusic.eq.ui.EqStatus
import eu.darken.bluemusic.eq.ui.EqStatusApp
import eu.darken.bluemusic.main.core.GeneralSettings
import eu.darken.bluemusic.monitor.core.BackgroundActivityGuard
import eu.darken.bluemusic.monitor.core.audio.AudioStream
import eu.darken.bluemusic.monitor.core.audio.VolumeBand
import eu.darken.bluemusic.monitor.core.audio.VolumeLimitEnforcer
import eu.darken.bluemusic.monitor.core.audio.VolumeMode
import eu.darken.bluemusic.monitor.core.audio.VolumeModeTool
import eu.darken.bluemusic.monitor.core.audio.VolumeTool
import eu.darken.bluemusic.monitor.core.companion.CompanionAudioAccess
import eu.darken.bluemusic.monitor.core.companion.CompanionLinkState
import eu.darken.bluemusic.monitor.core.companion.LinkFailure
import eu.darken.bluemusic.monitor.core.companion.LinkRequest
import eu.darken.bluemusic.monitor.core.ownership.AudioStreamOwnerRegistry
import io.kotest.matchers.shouldBe
import io.mockk.coEvery
import io.mockk.coJustRun
import io.mockk.coVerify
import io.mockk.every
import io.mockk.justRun
import io.mockk.mockk
import io.mockk.slot
import io.mockk.verify
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import java.time.Instant
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import testhelpers.BaseTest
import testhelpers.audio.normalRingerTool
import testhelpers.coroutine.TestDispatcherProvider
import testhelpers.upgrade.FakeUpgradeInfo
import testhelpers.upgrade.fakeUpgradeInfos
import testhelpers.upgrade.mockUpgradeRepo

@OptIn(ExperimentalCoroutinesApi::class)
class DashboardViewModelTest : BaseTest() {

    private lateinit var permissionHelper: PermissionHelper
    private lateinit var permissionTracker: PermissionStateTracker
    private lateinit var btPermission: MutableStateFlow<PermissionState>
    private lateinit var notifPermission: MutableStateFlow<PermissionState>
    private lateinit var deviceRepo: DeviceRepo
    private lateinit var devicesFlow: MutableStateFlow<List<ManagedDevice>>
    private lateinit var unpairedFlow: MutableStateFlow<List<DeviceConfigEntity>>
    /** Null: stored configs exist exactly when a list has one. Set it for configs neither list shows. */
    private lateinit var storedOverride: MutableStateFlow<Boolean?>
    private lateinit var bondReadOverride: MutableStateFlow<Boolean>
    private lateinit var upgradeRepo: UpgradeRepo
    private lateinit var upgradeInfos: MutableStateFlow<UpgradeRepo.Info>
    private lateinit var bluetoothRepo: BluetoothRepo
    private lateinit var generalSettings: GeneralSettings
    private lateinit var devicesSettings: DevicesSettings
    private lateinit var appRepo: AppRepo
    private lateinit var navCtrl: NavigationController

    private lateinit var volumeModeTool: VolumeModeTool
    private lateinit var limitEnforcer: VolumeLimitEnforcer
    private lateinit var ownerRegistry: AudioStreamOwnerRegistry
    private lateinit var deviceCreator: NewDeviceCreator
    private lateinit var speakerProvider: SpeakerDeviceProvider
    private lateinit var reviewTool: ReviewTool
    private lateinit var reviewStates: MutableStateFlow<ReviewTool.State>

    private lateinit var eqCoordinator: EqCoordinator
    private lateinit var eqTargetAddress: MutableStateFlow<DeviceAddr?>
    private lateinit var eqSessions: MutableStateFlow<EqSessionState>
    private lateinit var eqEligibility: EqEligibility

    private lateinit var batteryHintDismissed: DataStoreValue<Boolean>
    private lateinit var notificationHintDismissed: DataStoreValue<Boolean>
    private lateinit var notificationDismissedFlow: MutableStateFlow<Boolean>
    private lateinit var dndHintDismissed: DataStoreValue<Boolean>
    private lateinit var speakerHintDismissed: DataStoreValue<Boolean>
    private lateinit var lockedDevices: DataStoreValue<Set<DeviceAddr>>
    private lateinit var monitoringEnabled: DataStoreValue<Boolean>

    private lateinit var companionAudioAccess: CompanionAudioAccess
    private lateinit var linkStates: MutableStateFlow<Map<DeviceAddr, CompanionLinkState>>
    private lateinit var linkFailures: MutableSharedFlow<LinkFailure>
    private lateinit var linksSynced: MutableStateFlow<Boolean>
    private lateinit var linkDismissed: DataStoreValue<Set<DeviceAddr>>

    private lateinit var backgroundActivityGuard: BackgroundActivityGuard

    @BeforeEach
    fun setup() {
        linkStates = MutableStateFlow(emptyMap())
        companionAudioAccess = mockk(relaxed = true)
        every { companionAudioAccess.linkStates } returns linkStates
        linkFailures = MutableSharedFlow(extraBufferCapacity = 4)
        every { companionAudioAccess.linkFailures } returns linkFailures
        every { companionAudioAccess.isAudioHardeningApplicable } returns false
        every { companionAudioAccess.isSupported } returns false
        linksSynced = MutableStateFlow(false)
        every { companionAudioAccess.isSynced } returns linksSynced
        permissionHelper = mockk(relaxed = true)
        every { permissionHelper.needsOverlayPermission() } returns false
        backgroundActivityGuard = mockk(relaxed = true)

        // Explicit, never relaxed: a relaxed tracker's state flow never emits and would hang every state test.
        btPermission = MutableStateFlow(PermissionState.GRANTED)
        notifPermission = MutableStateFlow(PermissionState.GRANTED)
        permissionTracker = mockk<PermissionStateTracker>().apply {
            every { state(RuntimePermission.BLUETOOTH) } returns btPermission
            every { state(RuntimePermission.NOTIFICATIONS) } returns notifPermission
            coJustRun { onRequestLaunched(any()) }
            justRun { updateRationale(any(), any()) }
            justRun { onRequestResult(any(), any(), any()) }
            every { settingsIntents(any()) } returns listOf(mockk(relaxed = true))
            every { manifestPermission(any()) } returns "x"
        }

        deviceRepo = mockk(relaxed = true)
        upgradeRepo = mockk(relaxed = true)
        bluetoothRepo = mockk(relaxed = true)
        generalSettings = mockk(relaxed = true)
        devicesSettings = mockk(relaxed = true)
        appRepo = mockk(relaxed = true)
        navCtrl = mockk(relaxed = true)
        volumeModeTool = mockk(relaxed = true)
        ownerRegistry = AudioStreamOwnerRegistry()
        limitEnforcer = VolumeLimitEnforcer(
            VolumeTool(mockk<AudioManager>(relaxed = true).also {
                every { it.getStreamMaxVolume(any()) } returns 15
            }),
            normalRingerTool(),
        )
        deviceCreator = mockk(relaxed = true)
        speakerProvider = mockk(relaxed = true)
        every { speakerProvider.address } returns SPEAKER_ADDR

        // Explicit, never relaxed: a relaxed ReviewTool would hand out an empty state flow and
        // silently turn every "the card is shown" assertion into a false negative.
        reviewStates = MutableStateFlow(ReviewTool.State())
        reviewTool = mockk<ReviewTool>().apply {
            every { state } returns reviewStates
            coJustRun { dismiss() }
            coJustRun { reviewNow(any()) }
        }

        eqTargetAddress = MutableStateFlow(null)
        eqSessions = MutableStateFlow(EqSessionState())
        eqCoordinator = mockk<EqCoordinator>().apply {
            every { targetAddress } returns eqTargetAddress
            every { sessionState } returns eqSessions
        }
        eqEligibility = mockk<EqEligibility>().apply {
            every { hasEngine } returns MutableStateFlow(true)
        }

        devicesFlow = MutableStateFlow(emptyList())
        unpairedFlow = MutableStateFlow(emptyList())
        storedOverride = MutableStateFlow(null)
        bondReadOverride = MutableStateFlow(true)
        every { deviceRepo.devices } returns devicesFlow
        every { deviceRepo.snapshots } returns combine(
            devicesFlow,
            unpairedFlow,
            storedOverride,
            bondReadOverride,
        ) { devices, unpaired, stored, bondRead ->
            DeviceRepo.DevicesSnapshot(
                devices,
                isProSettled = true,
                unpaired = unpaired,
                hasStoredConfigs = stored ?: (devices.isNotEmpty() || unpaired.isNotEmpty()),
                hasSuccessfulBondRead = bondRead,
            )
        }

        upgradeInfos = fakeUpgradeInfos()
        every { upgradeRepo.upgradeInfo } returns upgradeInfos
        every { bluetoothRepo.state } returns MutableStateFlow(
            BluetoothRepo.State(isEnabled = true, hasPermission = true, devices = emptySet())
        )
        every { appRepo.apps } returns MutableStateFlow(emptySet())

        batteryHintDismissed = stubBoolValue(true)
        notificationHintDismissed = stubBoolValue(true)
        notificationDismissedFlow = MutableStateFlow(true)
        every { notificationHintDismissed.flow } returns notificationDismissedFlow
        dndHintDismissed = stubBoolValue(true)
        speakerHintDismissed = stubBoolValue(false)
        lockedDevices = stubSetValue(emptySet())
        monitoringEnabled = stubBoolValue(true)

        every { generalSettings.isBatteryOptimizationHintDismissed } returns batteryHintDismissed
        every { generalSettings.isNotificationPermissionHintDismissed } returns notificationHintDismissed
        every { generalSettings.isDndAccessHintDismissed } returns dndHintDismissed
        every { generalSettings.isSpeakerHintDismissed } returns speakerHintDismissed
        every { devicesSettings.lockedDevices } returns lockedDevices
        linkDismissed = stubSetValue(emptySet())
        every { devicesSettings.companionLinkDismissed } returns linkDismissed
        every { devicesSettings.isEnabled } returns monitoringEnabled

        // Default: hint helpers report shouldShow=false unless test sets up otherwise.
        every { permissionHelper.getBatteryOptimizationHint(any()) } returns
                PermissionHelper.PermissionHint(shouldShow = false)
        every { permissionHelper.getDndAccessHint(any(), any()) } returns
                PermissionHelper.PermissionHint(shouldShow = false)
    }

    @Suppress("UNCHECKED_CAST")
    private fun stubBoolValue(initial: Boolean): DataStoreValue<Boolean> {
        val mock = mockk<DataStoreValue<Boolean>>(relaxed = true)
        every { mock.flow } returns MutableStateFlow(initial)
        return mock
    }

    @Suppress("UNCHECKED_CAST")
    private fun stubSetValue(initial: Set<DeviceAddr>): DataStoreValue<Set<DeviceAddr>> {
        val mock = mockk<DataStoreValue<Set<DeviceAddr>>>(relaxed = true)
        every { mock.flow } returns MutableStateFlow(initial)
        return mock
    }

    private fun TestScope.viewModel() = DashboardViewModel(
        permissionHelper = permissionHelper,
        permissionTracker = permissionTracker,
        deviceRepo = deviceRepo,
        volumeModeTool = volumeModeTool,
        limitEnforcer = limitEnforcer,
        ownerRegistry = ownerRegistry,
        upgradeRepo = upgradeRepo,
        bluetoothSource = bluetoothRepo,
        generalSettings = generalSettings,
        devicesSettings = devicesSettings,
        deviceCreator = deviceCreator,
        speakerProvider = speakerProvider,
        reviewTool = reviewTool,
        eqAppResolver = mockk<EqAppResolver>().apply {
            coEvery { resolved(any()) } answers { firstArg() }
        },
        backgroundActivityGuard = backgroundActivityGuard,
        companionAudioAccess = companionAudioAccess,
        eqCoordinator = eqCoordinator,
        eqEligibility = eqEligibility,
        dispatcherProvider = TestDispatcherProvider(UnconfinedTestDispatcher(testScheduler)),
        navCtrl = navCtrl,
        appRepo = appRepo,
    )

    private fun device(
        address: String = "AA:BB:CC:DD:EE:FF",
        keepAwake: Boolean = false,
        showHomeScreen: Boolean = false,
        launchPkgs: List<String> = emptyList(),
        eqEnabled: Boolean = false,
    ): ManagedDevice = ManagedDevice(
        isConnected = true,
        device = SourceDeviceWrapper(
            address = address,
            alias = "TestDevice",
            name = "TestDevice",
            deviceType = SourceDevice.Type.HEADPHONES,
            isConnected = true,
        ),
        config = DeviceConfigEntity(
            address = address,
            isEnabled = true,
            keepAwake = keepAwake,
            showHomeScreen = showHomeScreen,
            launchPkgs = launchPkgs,
            eqEnabled = eqEnabled,
        ),
    )

    private fun speakerDevice(): ManagedDevice = ManagedDevice(
        isConnected = false,
        device = SourceDeviceWrapper(
            address = SPEAKER_ADDR,
            alias = "Device speaker",
            name = "Device speaker",
            deviceType = SourceDevice.Type.PHONE_SPEAKER,
            isConnected = false,
        ),
        config = DeviceConfigEntity(
            address = SPEAKER_ADDR,
            isEnabled = true,
        ),
    )

    // region connect actions blocked

    private fun TestScope.blockedFlags(): List<Boolean> =
        collectedState().devicesWithApps.map { it.isConnectActionBlocked }

    private fun TestScope.collectedState(): DashboardViewModel.State {
        val vm = viewModel()
        backgroundScope.launch { vm.state.collect { } }
        runCurrent()
        return vm.state.value!!
    }

    @Test
    fun `a device with launch apps is blocked without the overlay permission`() = runTest(UnconfinedTestDispatcher()) {
        upgradeInfos.value = FakeUpgradeInfo(isPro = true, isSettled = true)
        every { permissionHelper.needsOverlayPermission() } returns true
        devicesFlow.value = listOf(device(launchPkgs = listOf("com.example.app")))

        blockedFlags() shouldBe listOf(true)
    }

    @Test
    fun `a device that shows the home screen is blocked without the overlay permission`() =
        runTest(UnconfinedTestDispatcher()) {
            upgradeInfos.value = FakeUpgradeInfo(isPro = true, isSettled = true)
            every { permissionHelper.needsOverlayPermission() } returns true
            devicesFlow.value = listOf(device(showHomeScreen = true))

            blockedFlags() shouldBe listOf(true)
        }

    @Test
    fun `a keep awake device is blocked without the overlay permission`() = runTest(UnconfinedTestDispatcher()) {
        every { permissionHelper.needsOverlayPermission() } returns true
        devicesFlow.value = listOf(device(keepAwake = true))

        blockedFlags() shouldBe listOf(true)
    }

    @Test
    fun `a disabled keep awake device is still blocked`() = runTest(UnconfinedTestDispatcher()) {
        every { permissionHelper.needsOverlayPermission() } returns true
        devicesFlow.value = listOf(device(keepAwake = true).let { it.copy(config = it.config.copy(isEnabled = false)) })

        blockedFlags() shouldBe listOf(true)
    }

    @Test
    fun `with the overlay permission granted nothing is blocked`() = runTest(UnconfinedTestDispatcher()) {
        upgradeInfos.value = FakeUpgradeInfo(isPro = true, isSettled = true)
        every { permissionHelper.needsOverlayPermission() } returns false
        devicesFlow.value = listOf(
            device(address = "AA:AA:AA:AA:AA:AA", keepAwake = true),
            device(address = "BB:BB:BB:BB:BB:BB", showHomeScreen = true),
            device(address = "CC:CC:CC:CC:CC:CC", launchPkgs = listOf("com.example.app")),
        )

        blockedFlags() shouldBe listOf(false, false, false)
    }

    @Test
    fun `a device without connect actions is not blocked`() = runTest(UnconfinedTestDispatcher()) {
        every { permissionHelper.needsOverlayPermission() } returns true
        devicesFlow.value = listOf(device())

        blockedFlags() shouldBe listOf(false)
    }

    @Test
    fun `only the device with connect actions is blocked`() = runTest(UnconfinedTestDispatcher()) {
        every { permissionHelper.needsOverlayPermission() } returns true
        devicesFlow.value = listOf(
            device(address = "AA:AA:AA:AA:AA:AA"),
            device(address = "BB:BB:BB:BB:BB:BB", keepAwake = true),
        )

        val state = collectedState()

        state.devicesWithApps.associate { it.device.address to it.isConnectActionBlocked } shouldBe mapOf(
            "AA:AA:AA:AA:AA:AA" to false,
            "BB:BB:BB:BB:BB:BB" to true,
        )
    }

    @Test
    fun `granting the overlay permission clears the block and frees the review card`() =
        runTest(UnconfinedTestDispatcher()) {
            quietDashboard()
            devicesFlow.value = listOf(device(keepAwake = true))
            var needsOverlay = true
            every { permissionHelper.needsOverlayPermission() } answers { needsOverlay }

            val vm = viewModel()
            backgroundScope.launch { vm.state.collect { } }
            runCurrent()

            vm.state.value!!.devicesWithApps.single().isConnectActionBlocked shouldBe true
            vm.state.value!!.showReviewCard shouldBe false

            needsOverlay = false
            advanceTimeBy(1000)
            runCurrent()

            vm.state.value!!.devicesWithApps.single().isConnectActionBlocked shouldBe false
            vm.state.value!!.showReviewCard shouldBe true
        }

    @Test
    fun `the overlay poll syncs the blocked-action notification on every tick`() =
        runTest(UnconfinedTestDispatcher()) {
            every { permissionHelper.needsOverlayPermission() } returns true
            devicesFlow.value = listOf(device(keepAwake = true))

            val vm = viewModel()
            backgroundScope.launch { vm.state.collect { } }
            runCurrent()
            verify(exactly = 1) { backgroundActivityGuard.syncNotificationState() }

            advanceTimeBy(1000)
            runCurrent()
            verify(exactly = 2) { backgroundActivityGuard.syncNotificationState() }

            advanceTimeBy(1000)
            runCurrent()
            verify(exactly = 3) { backgroundActivityGuard.syncNotificationState() }
            vm.state.value!!.devicesWithApps.single().isConnectActionBlocked shouldBe true
        }

    @Test
    fun `the review card stays hidden while a device is blocked`() = runTest(UnconfinedTestDispatcher()) {
        quietDashboard()
        every { permissionHelper.needsOverlayPermission() } returns true
        devicesFlow.value = listOf(device(keepAwake = true))

        viewModel().state.filterNotNull().first().showReviewCard shouldBe false
    }

    @Test
    fun `fixing connect actions opens the overlay settings`() = runTest(UnconfinedTestDispatcher()) {
        val vm = viewModel()
        val events = mutableListOf<DashboardEvent>()
        backgroundScope.launch { vm.events.collect { events.add(it) } }

        vm.action(DashboardAction.FixConnectActions)
        advanceUntilIdle()

        events shouldBe listOf(DashboardEvent.OpenOverlaySettings)
    }

    // endregion

    @Test
    fun `upgrade icon tap routes a settled non-pro user to the acquisition screen`() =
        runTest(UnconfinedTestDispatcher()) {
            upgradeInfos.value = FakeUpgradeInfo(isPro = false, isSettled = true)

            viewModel().onUpgradeClicked()
            advanceUntilIdle()

            verify { navCtrl.goTo(Nav.Main.Upgrade(manage = false), any(), any()) }
        }

    @Test
    fun `upgrade icon tap waits out the unsettled window and routes a pro user to manage`() =
        runTest(UnconfinedTestDispatcher()) {
            upgradeInfos.value = FakeUpgradeInfo(isPro = false, isSettled = false)

            val vm = viewModel()
            vm.onUpgradeClicked()
            // Still gated: nothing decided while billing hasn't settled.
            verify(exactly = 0) { navCtrl.goTo(any(), any(), any()) }

            upgradeInfos.value = FakeUpgradeInfo(isPro = true, isSettled = true)
            advanceUntilIdle()

            verify { navCtrl.goTo(Nav.Main.Upgrade(manage = true), any(), any()) }
        }

    @Test
    fun `speaker hint shows while the speaker is unmanaged`() = runTest(UnconfinedTestDispatcher()) {
        devicesFlow.value = listOf(device())

        viewModel().state.filterNotNull().first().showSpeakerHint shouldBe true
    }

    @Test
    fun `speaker hint stays hidden once dismissed`() = runTest(UnconfinedTestDispatcher()) {
        every { speakerHintDismissed.flow } returns MutableStateFlow(true)
        devicesFlow.value = listOf(device())

        viewModel().state.filterNotNull().first().showSpeakerHint shouldBe false
    }

    @Test
    fun `speaker hint stays hidden without any managed device`() = runTest(UnconfinedTestDispatcher()) {
        devicesFlow.value = emptyList()

        viewModel().state.filterNotNull().first().showSpeakerHint shouldBe false
    }

    @Test
    fun `speaker hint stays hidden when the speaker is already managed`() = runTest(UnconfinedTestDispatcher()) {
        devicesFlow.value = listOf(device(), speakerDevice())

        viewModel().state.filterNotNull().first().showSpeakerHint shouldBe false
    }

    @Test
    fun `speaker hint shows for a free user at the device limit`() = runTest(UnconfinedTestDispatcher()) {
        upgradeInfos.value = FakeUpgradeInfo(isPro = false, isSettled = true)
        devicesFlow.value = listOf(device(address = "AA:AA:AA:AA:AA:AA"), device(address = "BB:BB:BB:BB:BB:BB"))

        viewModel().state.filterNotNull().first().showSpeakerHint shouldBe true
    }

    @Test
    fun `adding the speaker creates it and opens its config`() = runTest(UnconfinedTestDispatcher()) {
        devicesFlow.value = listOf(device())

        viewModel().action(DashboardAction.AddSpeakerDevice)
        advanceUntilIdle()

        coVerify { deviceCreator.createNewdevice(SPEAKER_ADDR) }
        verify { navCtrl.goTo(Nav.Main.DeviceConfig(SPEAKER_ADDR), any(), any()) }
    }

    @Test
    fun `adding the speaker at the free limit routes to upgrade`() = runTest(UnconfinedTestDispatcher()) {
        upgradeInfos.value = FakeUpgradeInfo(isPro = false, isSettled = true)
        devicesFlow.value = listOf(device(address = "AA:AA:AA:AA:AA:AA"), device(address = "BB:BB:BB:BB:BB:BB"))

        viewModel().action(DashboardAction.AddSpeakerDevice)
        advanceUntilIdle()

        coVerify(exactly = 0) { deviceCreator.createNewdevice(any()) }
        verify { navCtrl.goTo(Nav.Main.Upgrade(), any(), any()) }
    }

    @Test
    fun `adding an already managed speaker opens its config even at the free limit`() =
        runTest(UnconfinedTestDispatcher()) {
            upgradeInfos.value = FakeUpgradeInfo(isPro = false, isSettled = true)
            devicesFlow.value = listOf(device(address = "AA:AA:AA:AA:AA:AA"), speakerDevice())

            viewModel().action(DashboardAction.AddSpeakerDevice)
            advanceUntilIdle()

            coVerify(exactly = 0) { deviceCreator.createNewdevice(any()) }
            verify(exactly = 0) { navCtrl.goTo(Nav.Main.Upgrade(), any(), any()) }
            verify { navCtrl.goTo(Nav.Main.DeviceConfig(SPEAKER_ADDR), any(), any()) }
        }

    @Test
    fun `dismissing the speaker hint persists the flag`() = runTest(UnconfinedTestDispatcher()) {
        val updateSlot = slot<(Boolean) -> Boolean?>()

        viewModel().action(DashboardAction.DismissSpeakerHint)
        advanceUntilIdle()

        coVerify { speakerHintDismissed.update(capture(updateSlot)) }
        updateSlot.captured(false) shouldBe true
    }

    @Test
    fun `state reports monitoring disabled when the master switch is off`() = runTest(UnconfinedTestDispatcher()) {
        val enabled = MutableStateFlow(false)
        every { monitoringEnabled.flow } returns enabled

        val vm = viewModel()
        backgroundScope.launch { vm.state.collect { } }
        runCurrent()

        vm.state.value!!.isMonitoringEnabled shouldBe false

        enabled.value = true
        runCurrent()

        vm.state.value!!.isMonitoringEnabled shouldBe true
    }

    @Test
    fun `enable monitoring action writes the setting`() = runTest(UnconfinedTestDispatcher()) {
        viewModel().action(DashboardAction.EnableMonitoring)
        advanceUntilIdle()

        coVerify { devicesSettings.setEnabled(true) }
    }

    /**
     * Every gate the review card sits behind, satisfied at once. The negative tests below each flip
     * exactly one of them, so a gate that silently stops mattering surfaces as a failure.
     */
    private fun quietDashboard() {
        every { bluetoothRepo.state } returns MutableStateFlow(
            BluetoothRepo.State(isEnabled = true, hasPermission = true, devices = emptySet())
        )
        every { permissionHelper.getBatteryOptimizationHint(any()) } returns
                PermissionHelper.PermissionHint(shouldShow = false)
        every { permissionHelper.needsOverlayPermission() } returns false
        notifPermission.value = PermissionState.GRANTED
        every { permissionHelper.getDndAccessHint(any(), any()) } returns
                PermissionHelper.PermissionHint(shouldShow = false)
        // The shared fixture leaves the speaker hint active as soon as a device exists.
        every { speakerHintDismissed.flow } returns MutableStateFlow(true)
        devicesFlow.value = listOf(device())
        reviewStates.value = ReviewTool.State(shouldAskForReview = true)
    }

    @Test
    fun `the review card shows on a quiet dashboard`() = runTest(UnconfinedTestDispatcher()) {
        quietDashboard()

        viewModel().state.filterNotNull().first().showReviewCard shouldBe true
    }

    @Test
    fun `the review card yields to a permission hint`() = runTest(UnconfinedTestDispatcher()) {
        quietDashboard()
        notifPermission.value = PermissionState.CAN_ASK
        notificationDismissedFlow.value = false

        val state = viewModel().state.filterNotNull().first()

        state.showNotificationPermissionHint shouldBe true
        state.showReviewCard shouldBe false
    }

    @Test
    fun `the review card stays hidden while bluetooth is off`() = runTest(UnconfinedTestDispatcher()) {
        quietDashboard()
        every { bluetoothRepo.state } returns MutableStateFlow(
            BluetoothRepo.State(isEnabled = false, hasPermission = true, devices = emptySet())
        )

        viewModel().state.filterNotNull().first().showReviewCard shouldBe false
    }

    @Test
    fun `the review card stays hidden while monitoring is off`() = runTest(UnconfinedTestDispatcher()) {
        quietDashboard()
        every { monitoringEnabled.flow } returns MutableStateFlow(false)

        viewModel().state.filterNotNull().first().showReviewCard shouldBe false
    }

    @Test
    fun `the review card stays hidden without any managed device`() = runTest(UnconfinedTestDispatcher()) {
        quietDashboard()
        devicesFlow.value = emptyList()

        viewModel().state.filterNotNull().first().showReviewCard shouldBe false
    }

    @Test
    fun `dismissing the review card delegates to the review tool`() = runTest(UnconfinedTestDispatcher()) {
        viewModel().reviewDismiss()
        advanceUntilIdle()

        coVerify { reviewTool.dismiss() }
    }

    @Test
    fun `the review action forwards the hosting activity unchanged`() = runTest(UnconfinedTestDispatcher()) {
        val activity = mockk<Activity>()
        val activitySlot = slot<Activity>()

        viewModel().reviewNow(activity)
        advanceUntilIdle()

        // Play's flow is launched on whatever Activity the screen handed over, a substitute would
        // put the review dialog on the wrong window.
        coVerify { reviewTool.reviewNow(capture(activitySlot)) }
        activitySlot.captured shouldBe activity
    }

    // region permission and empty states

    private fun bluetooth(isEnabled: Boolean = true, hasPermission: Boolean = true) {
        every { bluetoothRepo.state } returns MutableStateFlow(
            BluetoothRepo.State(isEnabled = isEnabled, hasPermission = hasPermission, devices = emptySet())
        )
    }

    private suspend fun TestScope.firstState(): DashboardViewModel.State = viewModel().state.filterNotNull().first()

    @Test
    fun `no permission and nothing stored - the add-first-device card takes the tracker state`() =
        runTest(UnconfinedTestDispatcher()) {
            bluetooth(hasPermission = false)

            listOf(
                PermissionState.CAN_ASK,
                PermissionState.CAN_ASK_RATIONALE,
                PermissionState.BLOCKED,
            ).forEach { permission ->
                btPermission.value = permission
                firstState().topCard shouldBe DashboardViewModel.TopCard.AddFirstDevicePermission(permission)
            }
        }

    @Test
    fun `no permission with a stored config - the standalone permission card`() = runTest(UnconfinedTestDispatcher()) {
        bluetooth(hasPermission = false)
        btPermission.value = PermissionState.BLOCKED
        storedOverride.value = true

        firstState().topCard shouldBe DashboardViewModel.TopCard.BluetoothPermission(PermissionState.BLOCKED)
    }

    @Test
    fun `no permission with only the speaker stored - the standalone permission card`() =
        runTest(UnconfinedTestDispatcher()) {
            bluetooth(hasPermission = false)
            btPermission.value = PermissionState.CAN_ASK
            devicesFlow.value = listOf(speakerDevice())

            firstState().topCard shouldBe DashboardViewModel.TopCard.BluetoothPermission(PermissionState.CAN_ASK)
        }

    @Test
    fun `a tracker still reporting granted without permission reads as can ask`() = runTest(UnconfinedTestDispatcher()) {
        bluetooth(hasPermission = false)
        btPermission.value = PermissionState.GRANTED

        firstState().topCard shouldBe DashboardViewModel.TopCard.AddFirstDevicePermission(PermissionState.CAN_ASK)

        storedOverride.value = true
        firstState().topCard shouldBe DashboardViewModel.TopCard.BluetoothPermission(PermissionState.CAN_ASK)
    }

    @Test
    fun `bluetooth off and nothing stored - the add-first-device card asks to turn it on`() =
        runTest(UnconfinedTestDispatcher()) {
            bluetooth(isEnabled = false)

            firstState().topCard shouldBe DashboardViewModel.TopCard.AddFirstDeviceBluetoothOff
        }

    @Test
    fun `bluetooth off with a stored config - the bluetooth disabled card`() = runTest(UnconfinedTestDispatcher()) {
        bluetooth(isEnabled = false)
        storedOverride.value = true

        firstState().topCard shouldBe DashboardViewModel.TopCard.BluetoothDisabled
    }

    @Test
    fun `permission and bluetooth ok - no top card`() = runTest(UnconfinedTestDispatcher()) {
        firstState().topCard shouldBe null

        devicesFlow.value = listOf(device())
        firstState().topCard shouldBe null
    }

    @Test
    fun `nothing stored - the empty slot offers the first device`() = runTest(UnconfinedTestDispatcher()) {
        firstState().emptySlot shouldBe DashboardViewModel.EmptySlot.AddFirstDeviceReady
    }

    @Test
    fun `stored configs with both lists empty - the empty slot is loading`() = runTest(UnconfinedTestDispatcher()) {
        storedOverride.value = true
        bondReadOverride.value = false

        firstState().emptySlot shouldBe DashboardViewModel.EmptySlot.Loading
    }

    @Test
    fun `only a config for a bonded device the health filter excludes - the empty slot offers the first device`() =
        runTest(UnconfinedTestDispatcher()) {
            val filtered = "11:22:33:44:55:66"
            // A successful bond read that lists the address as bonded while the health filter keeps it off devices.
            val btState = MutableStateFlow(
                BluetoothRepo.State(
                    isEnabled = true,
                    hasPermission = true,
                    devices = emptySet(),
                    bondedAddresses = setOf(filtered),
                )
            )
            val repoBluetooth = mockk<BluetoothRepo>(relaxed = true).apply { every { state } returns btState }
            val dao = mockk<DeviceConfigDao>().apply {
                every { getAllDevices() } returns MutableStateFlow(listOf(DeviceConfigEntity(address = filtered)))
            }
            val realRepo = DeviceRepo(
                appScope = backgroundScope,
                deviceDatabase = mockk<DeviceDatabase>().apply { every { devices } returns dao },
                bluetoothRepo = repoBluetooth,
                dispatcherProvider = TestDispatcherProvider(UnconfinedTestDispatcher(testScheduler)),
                upgradeRepo = mockUpgradeRepo(fakeUpgradeInfos(FakeUpgradeInfo(isPro = true))),
            )
            every { deviceRepo.snapshots } returns realRepo.snapshots
            every { deviceRepo.devices } returns realRepo.devices
            every { bluetoothRepo.state } returns btState

            val state = firstState()

            state.devicesWithApps shouldBe emptyList()
            state.unpairedConfigs shouldBe emptyList()
            state.emptySlot shouldBe DashboardViewModel.EmptySlot.AddFirstDeviceReady
        }

    @Test
    fun `stored configs with both lists empty after a bond read - the empty slot offers the first device`() =
        runTest(UnconfinedTestDispatcher()) {
            storedOverride.value = true
            bondReadOverride.value = true

            firstState().emptySlot shouldBe DashboardViewModel.EmptySlot.AddFirstDeviceReady
        }

    @Test
    fun `unpaired configs only - no empty slot`() = runTest(UnconfinedTestDispatcher()) {
        unpairedFlow.value = listOf(DeviceConfigEntity(address = "11:11:11:11:11:11"))

        firstState().emptySlot shouldBe null
    }

    @Test
    fun `a paired device - no empty slot`() = runTest(UnconfinedTestDispatcher()) {
        devicesFlow.value = listOf(device())

        firstState().emptySlot shouldBe null
    }

    @Test
    fun `the notification card waits for a paired device`() = runTest(UnconfinedTestDispatcher()) {
        notifPermission.value = PermissionState.CAN_ASK
        notificationDismissedFlow.value = false

        firstState().showNotificationPermissionHint shouldBe false

        unpairedFlow.value = listOf(DeviceConfigEntity(address = "11:11:11:11:11:11"))
        firstState().showNotificationPermissionHint shouldBe false

        devicesFlow.value = listOf(device())
        firstState().showNotificationPermissionHint shouldBe true
    }

    @Test
    fun `the notification card stays hidden once dismissed`() = runTest(UnconfinedTestDispatcher()) {
        notifPermission.value = PermissionState.CAN_ASK
        notificationDismissedFlow.value = true
        devicesFlow.value = listOf(device())

        firstState().showNotificationPermissionHint shouldBe false
    }

    @Test
    fun `the notification card follows the permission and the devices live`() = runTest(UnconfinedTestDispatcher()) {
        notifPermission.value = PermissionState.CAN_ASK
        notificationDismissedFlow.value = false
        devicesFlow.value = listOf(device())

        val vm = viewModel()
        backgroundScope.launch { vm.state.collect { } }
        runCurrent()
        vm.state.value!!.showNotificationPermissionHint shouldBe true

        notifPermission.value = PermissionState.GRANTED
        runCurrent()
        vm.state.value!!.showNotificationPermissionHint shouldBe false

        notifPermission.value = PermissionState.BLOCKED
        runCurrent()
        vm.state.value!!.showNotificationPermissionHint shouldBe true

        devicesFlow.value = emptyList()
        runCurrent()
        vm.state.value!!.showNotificationPermissionHint shouldBe false
    }

    @Test
    fun `the notification permission passes through to the state`() = runTest(UnconfinedTestDispatcher()) {
        notifPermission.value = PermissionState.BLOCKED

        firstState().notificationPermission shouldBe PermissionState.BLOCKED
    }

    @Test
    fun `requesting a permission marks it launched before the request goes out`() = runTest(UnconfinedTestDispatcher()) {
        val calls = mutableListOf<Any>()
        coEvery { permissionTracker.onRequestLaunched(any()) } coAnswers {
            calls.add("launched:${firstArg<RuntimePermission>()}")
        }
        val vm = viewModel()
        backgroundScope.launch { vm.events.collect { calls.add(it) } }

        vm.action(DashboardAction.RequestPermission(RuntimePermission.BLUETOOTH))
        advanceUntilIdle()

        calls shouldBe listOf(
            "launched:${RuntimePermission.BLUETOOTH}",
            DashboardEvent.RequestPermission(RuntimePermission.BLUETOOTH),
        )
    }

    @Test
    fun `opening permission settings hands out the tracker's intents`() = runTest(UnconfinedTestDispatcher()) {
        val intents = listOf(mockk<Intent>(relaxed = true), mockk<Intent>(relaxed = true))
        every { permissionTracker.settingsIntents(RuntimePermission.NOTIFICATIONS) } returns intents
        val vm = viewModel()
        val events = mutableListOf<DashboardEvent>()
        backgroundScope.launch { vm.events.collect { events.add(it) } }

        vm.action(DashboardAction.OpenPermissionSettings(RuntimePermission.NOTIFICATIONS))
        advanceUntilIdle()

        events shouldBe listOf(DashboardEvent.OpenSettings(intents))
    }

    // endregion

    // region equalizer status

    /** One controlled session, the way an app that cooperates with the system equalizer reports it. */
    private fun playingSessions(packageName: String = "com.spotify.music") = EqSessionState(
        listening = true,
        generation = 1L,
        sessions = mapOf(
            11 to EqSession(
                sessionId = 11,
                generation = 1L,
                openedAt = Instant.EPOCH,
                packageName = packageName,
                attached = true,
                hasControl = true,
            )
        ),
    )

    /** The state once the status debounce has run out. */
    private fun TestScope.settledState(): DashboardViewModel.State {
        val vm = viewModel()
        backgroundScope.launch { vm.state.collect { } }
        runCurrent()
        advanceTimeBy(500)
        runCurrent()
        return vm.state.value!!
    }

    @Test
    fun `the device the equalizer runs for gets a status`() = runTest(UnconfinedTestDispatcher()) {
        devicesFlow.value = listOf(device(eqEnabled = true))
        eqTargetAddress.value = "AA:BB:CC:DD:EE:FF"
        eqSessions.value = playingSessions()

        settledState().eqStatus shouldBe DashboardViewModel.EqStatusFor(
            address = "AA:BB:CC:DD:EE:FF",
            status = EqStatus.Active(
                app = EqStatusApp("com.spotify.music"),
                multiple = false,
                since = Instant.EPOCH,
            ),
        )
    }

    @Test
    fun `a device that is not the equalizer target gets no status`() = runTest(UnconfinedTestDispatcher()) {
        devicesFlow.value = listOf(device(eqEnabled = true))
        // The equalizer runs for a device that isn't on the dashboard list at all.
        eqTargetAddress.value = "11:22:33:44:55:66"
        eqSessions.value = playingSessions()

        settledState().eqStatus shouldBe null
    }

    @Test
    fun `no target at all means no status`() = runTest(UnconfinedTestDispatcher()) {
        devicesFlow.value = listOf(device(eqEnabled = true))
        eqSessions.value = playingSessions()

        settledState().eqStatus shouldBe null
    }

    @Test
    fun `a target with the equalizer switched off gets no status`() = runTest(UnconfinedTestDispatcher()) {
        devicesFlow.value = listOf(device(eqEnabled = false))
        eqTargetAddress.value = "AA:BB:CC:DD:EE:FF"
        eqSessions.value = playingSessions()

        settledState().eqStatus shouldBe null
    }

    @Test
    fun `without an equalizer engine there is no status`() = runTest(UnconfinedTestDispatcher()) {
        every { eqEligibility.hasEngine } returns MutableStateFlow(false)
        devicesFlow.value = listOf(device(eqEnabled = true))
        eqTargetAddress.value = "AA:BB:CC:DD:EE:FF"
        eqSessions.value = playingSessions()

        settledState().eqStatus shouldBe null
    }

    // endregion

    companion object {
        private const val SPEAKER_ADDR = "self:speaker:main"
    }

    @Test
    fun `grouped earbuds - the slider band is the strictest bound in the group`() = runTest(UnconfinedTestDispatcher()) {
        val budL = "AA:BB:CC:DD:EE:01"
        val budR = "AA:BB:CC:DD:EE:02"

        fun bud(addr: String, musicVolumeMax: Float) = ManagedDevice(
            isConnected = true,
            device = SourceDeviceWrapper(
                address = addr,
                alias = "Buds3 Pro",
                name = "Buds3 Pro",
                deviceType = SourceDevice.Type.HEADPHONES,
                isConnected = true,
            ),
            config = DeviceConfigEntity(
                address = addr,
                isEnabled = true,
                musicVolume = 1f,
                volumeLimit = true,
                musicVolumeMax = musicVolumeMax,
            ),
        )

        devicesFlow.value = listOf(bud(budL, 0.8f), bud(budR, 0.4f))
        ownerRegistry.onDeviceConnected(budL, "Buds3 Pro", SourceDevice.Type.HEADPHONES, 1000L, 0L)
        ownerRegistry.onDeviceConnected(budR, "Buds3 Pro", SourceDevice.Type.HEADPHONES, 1002L, 1L)

        val state = viewModel().state.filterNotNull().first()

        // Strictest ceiling is 0.4 → level 6 of 0..15 → 0.4 back in percent space, for both cards.
        state.devicesWithApps.forEach {
            it.volumeBands[AudioStream.Type.MUSIC] shouldBe VolumeBand(min = 0f, max = 0.4f)
        }
    }

    @Test
    fun `a device outside the owner group keeps its own band`() = runTest(UnconfinedTestDispatcher()) {
        val ownerAddr = "AA:BB:CC:DD:EE:01"
        val otherAddr = "11:22:33:44:55:66"

        fun dev(addr: String, name: String, musicVolumeMax: Float) = ManagedDevice(
            isConnected = true,
            device = SourceDeviceWrapper(
                address = addr,
                alias = name,
                name = name,
                deviceType = SourceDevice.Type.HEADPHONES,
                isConnected = true,
            ),
            config = DeviceConfigEntity(
                address = addr,
                isEnabled = true,
                musicVolume = 1f,
                volumeLimit = true,
                musicVolumeMax = musicVolumeMax,
            ),
        )

        devicesFlow.value = listOf(dev(ownerAddr, "AirPods", 0.4f), dev(otherAddr, "Speaker", 0.8f))
        ownerRegistry.onDeviceConnected(otherAddr, "Speaker", SourceDevice.Type.HEADPHONES, 1000L, 0L)
        ownerRegistry.onDeviceConnected(ownerAddr, "AirPods", SourceDevice.Type.HEADPHONES, 5000L, 1L)

        val state = viewModel().state.filterNotNull().first()

        val bands = state.devicesWithApps.associate { it.device.address to it.volumeBands[AudioStream.Type.MUSIC] }
        bands[ownerAddr] shouldBe VolumeBand(min = 0f, max = 0.4f)
        bands[otherAddr] shouldBe VolumeBand(min = null, max = 0.8f)
    }

    @Test
    fun `adjusting a device outside the owner group never reaches the hardware`() =
        runTest(UnconfinedTestDispatcher()) {
            val ownerAddr = "AA:BB:CC:DD:EE:01"
            val otherAddr = "11:22:33:44:55:66"

            fun config(addr: String, musicVolumeMax: Float) = DeviceConfigEntity(
                address = addr,
                isEnabled = true,
                musicVolume = 0.1f,
                volumeLimit = true,
                musicVolumeMax = musicVolumeMax,
            )

            fun dev(addr: String, name: String, musicVolumeMax: Float) = ManagedDevice(
                isConnected = true,
                device = SourceDeviceWrapper(
                    address = addr,
                    alias = name,
                    name = name,
                    deviceType = SourceDevice.Type.HEADPHONES,
                    isConnected = true,
                ),
                config = config(addr, musicVolumeMax),
            )

            devicesFlow.value = listOf(dev(ownerAddr, "AirPods", 0.4f), dev(otherAddr, "Speaker", 0.8f))
            ownerRegistry.onDeviceConnected(otherAddr, "Speaker", SourceDevice.Type.HEADPHONES, 1000L, 0L)
            ownerRegistry.onDeviceConnected(ownerAddr, "AirPods", SourceDevice.Type.HEADPHONES, 5000L, 1L)

            val update = slot<(DeviceConfigEntity) -> DeviceConfigEntity>()
            coJustRun { deviceRepo.updateDevice(otherAddr, capture(update)) }

            viewModel().action(
                DashboardAction.AdjustVolume(otherAddr, AudioStream.Type.MUSIC, VolumeMode.Normal(0.8f))
            )
            advanceUntilIdle()

            // Its own target is stored, ready for when it becomes the routed device.
            update.captured(config(otherAddr, 0.8f)).musicVolume shouldBe 0.8f
            // The routed group's hardware stays untouched.
            coVerify(exactly = 0) {
                volumeModeTool.apply(any(), any(), any(), any(), any(), any(), any())
            }
        }

    @Test
    fun `an unlinked device offers the companion link`() = runTest(UnconfinedTestDispatcher()) {
        devicesFlow.value = listOf(device())
        linkStates.value = mapOf("AA:BB:CC:DD:EE:FF" to CompanionLinkState.UNLINKED)

        viewModel().state.filterNotNull().first().devicesWithApps.single().needsCompanionLink shouldBe true
    }

    @Test
    fun `a device whose presence can't be observed offers the link again`() = runTest(UnconfinedTestDispatcher()) {
        devicesFlow.value = listOf(device())
        linkStates.value = mapOf("AA:BB:CC:DD:EE:FF" to CompanionLinkState.OBSERVE_FAILED)

        viewModel().state.filterNotNull().first().devicesWithApps.single().needsCompanionLink shouldBe true
    }

    @Test
    fun `a link failure reported after the consent screen returned still shows`() =
        runTest(UnconfinedTestDispatcher()) {
            coEvery { companionAudioAccess.link(any()) } returns LinkRequest.Consent(7L, mockk())
            val vm = viewModel()
            val events = mutableListOf<DashboardEvent>()
            backgroundScope.launch { vm.events.collect { events.add(it) } }

            vm.action(DashboardAction.LinkCompanion("AA:BB:CC:DD:EE:FF"))
            vm.onCompanionLinkResult(7L, launchFailed = false)
            linkFailures.emit(LinkFailure(7L, "discovery timed out"))

            events.last() shouldBe DashboardEvent.CompanionLinkFailed
        }

    @Test
    fun `a linked device offers no link`() = runTest(UnconfinedTestDispatcher()) {
        devicesFlow.value = listOf(device())
        linkStates.value = mapOf("AA:BB:CC:DD:EE:FF" to CompanionLinkState.LINKED)

        viewModel().state.filterNotNull().first().devicesWithApps.single().needsCompanionLink shouldBe false
    }

    @Test
    fun `state lists unpaired configs by custom name, else by address`() = runTest(UnconfinedTestDispatcher()) {
        devicesFlow.value = listOf(device())
        unpairedFlow.value = listOf(
            DeviceConfigEntity(address = "11:11:11:11:11:11", customName = "Car", lastConnected = 1000L),
            DeviceConfigEntity(address = "22:22:22:22:22:22"),
        )

        val state = viewModel().state.filterNotNull().first()

        state.devicesWithApps.map { it.device.address } shouldBe listOf("AA:BB:CC:DD:EE:FF")
        state.unpairedConfigs shouldBe listOf(
            DashboardViewModel.UnpairedConfig("11:11:11:11:11:11", "Car", Instant.ofEpochMilli(1000L)),
            DashboardViewModel.UnpairedConfig("22:22:22:22:22:22", "22:22:22:22:22:22", Instant.EPOCH),
        )
    }

    @Test
    fun `forgetting an unpaired config deletes it`() = runTest(UnconfinedTestDispatcher()) {
        unpairedFlow.value = listOf(DeviceConfigEntity(address = "11:11:11:11:11:11"))

        viewModel().action(DashboardAction.ForgetUnpaired("11:11:11:11:11:11"))
        advanceUntilIdle()

        coVerify(exactly = 1) { deviceRepo.deleteDevice("11:11:11:11:11:11") }
    }

    @Test
    fun `forgetting a config that paired again keeps it`() = runTest(UnconfinedTestDispatcher()) {
        devicesFlow.value = listOf(device())
        unpairedFlow.value = emptyList()

        viewModel().action(DashboardAction.ForgetUnpaired("AA:BB:CC:DD:EE:FF"))
        advanceUntilIdle()

        coVerify(exactly = 0) { deviceRepo.deleteDevice(any()) }
    }

    private fun speakerWithVolumeLock(): ManagedDevice = speakerDevice().let {
        it.copy(config = it.config.copy(volumeLock = true))
    }

    @Test
    fun `android 17 - a speaker that saves on disconnect makes the battery card mandatory`() =
        runTest(UnconfinedTestDispatcher()) {
            every { companionAudioAccess.isAudioHardeningApplicable } returns true
            every { companionAudioAccess.isSupported } returns true
            val speaker = speakerDevice().let { it.copy(config = it.config.copy(volumeSaveOnDisconnect = true)) }
            devicesFlow.value = listOf(device(), speaker)

            viewModel().state.filterNotNull().first().isBatteryOptimizationRequired shouldBe true
        }

    @Test
    fun `android 17 - a speaker with a volume lock makes the dismissed battery card mandatory`() =
        runTest(UnconfinedTestDispatcher()) {
            every { companionAudioAccess.isAudioHardeningApplicable } returns true
            every { companionAudioAccess.isSupported } returns true
            val dismissed = slot<Boolean>()
            every { permissionHelper.getBatteryOptimizationHint(capture(dismissed)) } returns
                    PermissionHelper.PermissionHint(shouldShow = true)
            devicesFlow.value = listOf(device(), speakerWithVolumeLock())

            val state = viewModel().state.filterNotNull().first()

            state.isBatteryOptimizationRequired shouldBe true
            dismissed.captured shouldBe false
        }

    @Test
    fun `android 17 - a speaker without background features keeps the dismissal`() =
        runTest(UnconfinedTestDispatcher()) {
            every { companionAudioAccess.isAudioHardeningApplicable } returns true
            every { companionAudioAccess.isSupported } returns true
            val dismissed = slot<Boolean>()
            every { permissionHelper.getBatteryOptimizationHint(capture(dismissed)) } returns
                    PermissionHelper.PermissionHint(shouldShow = false)
            devicesFlow.value = listOf(device(), speakerDevice())

            val state = viewModel().state.filterNotNull().first()

            state.isBatteryOptimizationRequired shouldBe false
            dismissed.captured shouldBe true
        }

    @Test
    fun `android 17 without companion support - any enabled device makes the battery card mandatory`() =
        runTest(UnconfinedTestDispatcher()) {
            every { companionAudioAccess.isAudioHardeningApplicable } returns true
            every { companionAudioAccess.isSupported } returns false
            devicesFlow.value = listOf(device())

            viewModel().state.filterNotNull().first().isBatteryOptimizationRequired shouldBe true
        }

    @Test
    fun `below android 17 the battery card stays optional`() = runTest(UnconfinedTestDispatcher()) {
        devicesFlow.value = listOf(device(), speakerWithVolumeLock())

        viewModel().state.filterNotNull().first().isBatteryOptimizationRequired shouldBe false
    }

    @Test
    fun `with monitoring off the battery card stays optional`() = runTest(UnconfinedTestDispatcher()) {
        every { companionAudioAccess.isAudioHardeningApplicable } returns true
        every { companionAudioAccess.isSupported } returns false
        every { monitoringEnabled.flow } returns MutableStateFlow(false)
        devicesFlow.value = listOf(device())

        viewModel().state.filterNotNull().first().isBatteryOptimizationRequired shouldBe false
    }

    @Test
    fun `below android 17 a dismissed link prompt stays hidden on the dashboard`() =
        runTest(UnconfinedTestDispatcher()) {
            devicesFlow.value = listOf(device())
            linkStates.value = mapOf("AA:BB:CC:DD:EE:FF" to CompanionLinkState.UNLINKED)
            every { linkDismissed.flow } returns MutableStateFlow(setOf("AA:BB:CC:DD:EE:FF"))

            val item = viewModel().state.filterNotNull().first().devicesWithApps.single()

            item.needsCompanionLink shouldBe false
            item.isCompanionLinkRequired shouldBe false
        }

    @Test
    fun `android 17 - a dismissal from an older version can't hide the required link`() =
        runTest(UnconfinedTestDispatcher()) {
            every { companionAudioAccess.isAudioHardeningApplicable } returns true
            devicesFlow.value = listOf(device())
            linkStates.value = mapOf("AA:BB:CC:DD:EE:FF" to CompanionLinkState.UNLINKED)
            every { linkDismissed.flow } returns MutableStateFlow(setOf("AA:BB:CC:DD:EE:FF"))

            val item = viewModel().state.filterNotNull().first().devicesWithApps.single()

            item.needsCompanionLink shouldBe true
            item.isCompanionLinkRequired shouldBe true
        }

    @Test
    fun `dismissing a link prompt delegates to companion access`() = runTest(UnconfinedTestDispatcher()) {
        viewModel().action(DashboardAction.DismissCompanionLink("AA:BB:CC:DD:EE:FF"))

        coVerify { companionAudioAccess.dismissLinkPrompt("AA:BB:CC:DD:EE:FF") }
    }

    @Test
    fun `below android 17 a disabled unlinked device offers no link`() = runTest(UnconfinedTestDispatcher()) {
        devicesFlow.value = listOf(disabledDevice())
        linkStates.value = mapOf("AA:BB:CC:DD:EE:FF" to CompanionLinkState.UNLINKED)

        viewModel().state.filterNotNull().first().devicesWithApps.single().needsCompanionLink shouldBe false
    }

    @Test
    fun `android 17 - a disabled unlinked device still offers the required link`() =
        runTest(UnconfinedTestDispatcher()) {
            every { companionAudioAccess.isAudioHardeningApplicable } returns true
            devicesFlow.value = listOf(disabledDevice())
            linkStates.value = mapOf("AA:BB:CC:DD:EE:FF" to CompanionLinkState.UNLINKED)

            viewModel().state.filterNotNull().first().devicesWithApps.single().needsCompanionLink shouldBe true
        }

    private fun disabledDevice(): ManagedDevice = device().let { it.copy(config = it.config.copy(isEnabled = false)) }

    private suspend fun TestScope.batteryHintDismissedArg(): Boolean {
        every { batteryHintDismissed.flow } returns MutableStateFlow(false)
        val dismissed = slot<Boolean>()
        every { permissionHelper.getBatteryOptimizationHint(capture(dismissed)) } returns
                PermissionHelper.PermissionHint(shouldShow = false)
        viewModel().state.filterNotNull().first()
        return dismissed.captured
    }

    @Test
    fun `battery hint shows on phones that can't link`() = runTest(UnconfinedTestDispatcher()) {
        devicesFlow.value = listOf(device())

        batteryHintDismissedArg() shouldBe false
    }

    @Test
    fun `battery hint waits for a device on phones that can't link`() = runTest(UnconfinedTestDispatcher()) {
        devicesFlow.value = emptyList()

        batteryHintDismissedArg() shouldBe true
    }

    @Test
    fun `battery hint stays hidden on phones that can't link while every device is disabled`() =
        runTest(UnconfinedTestDispatcher()) {
            devicesFlow.value = listOf(disabledDevice())

            batteryHintDismissedArg() shouldBe true
        }

    @Test
    fun `battery hint shows while an enabled bluetooth device is unlinked`() = runTest(UnconfinedTestDispatcher()) {
        every { companionAudioAccess.isSupported } returns true
        linksSynced.value = true
        devicesFlow.value = listOf(device(), device(address = "11:22:33:44:55:66"))
        linkStates.value = mapOf(
            "AA:BB:CC:DD:EE:FF" to CompanionLinkState.LINKED,
            "11:22:33:44:55:66" to CompanionLinkState.UNLINKED,
        )

        batteryHintDismissedArg() shouldBe false
    }

    @Test
    fun `battery hint hides once every bluetooth device is linked`() = runTest(UnconfinedTestDispatcher()) {
        every { companionAudioAccess.isSupported } returns true
        linksSynced.value = true
        devicesFlow.value = listOf(device(), speakerDevice())
        linkStates.value = mapOf("AA:BB:CC:DD:EE:FF" to CompanionLinkState.LINKED)

        batteryHintDismissedArg() shouldBe true
    }

    @Test
    fun `battery hint stays hidden until the links are known`() = runTest(UnconfinedTestDispatcher()) {
        every { companionAudioAccess.isSupported } returns true
        devicesFlow.value = listOf(device())

        batteryHintDismissedArg() shouldBe true
    }

    @Test
    fun `android 17 - the required battery card ignores an all linked fleet`() = runTest(UnconfinedTestDispatcher()) {
        every { companionAudioAccess.isAudioHardeningApplicable } returns true
        every { companionAudioAccess.isSupported } returns true
        linksSynced.value = true
        devicesFlow.value = listOf(device(), speakerWithVolumeLock())
        linkStates.value = mapOf("AA:BB:CC:DD:EE:FF" to CompanionLinkState.LINKED)

        batteryHintDismissedArg() shouldBe false
    }
}
