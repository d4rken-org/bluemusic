package eu.darken.bluemusic.devices.ui.config

import eu.darken.bluemusic.monitor.core.companion.CompanionLinkState
import eu.darken.bluemusic.common.BlueMusicLinks
import eu.darken.bluemusic.common.WebpageTool
import eu.darken.bluemusic.bluetooth.core.SourceDevice
import eu.darken.bluemusic.bluetooth.core.SourceDeviceWrapper
import eu.darken.bluemusic.common.navigation.Nav
import eu.darken.bluemusic.common.navigation.NavigationController
import eu.darken.bluemusic.common.upgrade.UpgradeRepo
import eu.darken.bluemusic.devices.core.DeviceRepo
import eu.darken.bluemusic.devices.core.ManagedDevice
import eu.darken.bluemusic.devices.core.database.DeviceConfigEntity
import eu.darken.bluemusic.eq.core.EqCapabilities
import io.kotest.matchers.shouldBe
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import eu.darken.bluemusic.monitor.core.companion.CompanionAudioAccess
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.take
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Test
import testhelpers.BaseTest
import testhelpers.coroutine.TestDispatcherProvider
import testhelpers.upgrade.FakeUpgradeInfo
import testhelpers.upgrade.fakeUpgradeInfos
import testhelpers.upgrade.mockUpgradeRepo

@OptIn(ExperimentalCoroutinesApi::class)
class DeviceConfigViewModelTest : BaseTest() {

    private val address = "AA:BB:CC:DD:EE:FF"

    private val webpageTool = mockk<WebpageTool>(relaxed = true)

    private val device = ManagedDevice(
        isConnected = true,
        device = SourceDeviceWrapper(
            address = address,
            alias = "TestDevice",
            name = "TestDevice",
            deviceType = SourceDevice.Type.HEADPHONES,
            isConnected = true,
        ),
        config = DeviceConfigEntity(address = address, isEnabled = true),
    )

    private lateinit var deviceRepo: DeviceRepo
    private lateinit var companionAudioAccess: CompanionAudioAccess
    private lateinit var navCtrl: NavigationController

    /** How often the fake equalizer probe was entered. */
    private var probeRuns = 0

    /** Completed once the equalizer probe is allowed to finish, so a test can hold it open. */
    private fun TestScope.viewModel(
        infos: MutableStateFlow<UpgradeRepo.Info>,
        probeGate: CompletableDeferred<Unit>? = null,
        device: ManagedDevice = this@DeviceConfigViewModelTest.device,
        links: Map<String, CompanionLinkState> = emptyMap(),
        isLinkRequired: Boolean = false,
    ): DeviceConfigViewModel {
        deviceRepo = mockk<DeviceRepo>(relaxed = true).apply {
            every { devices } returns MutableStateFlow(listOf(device))
            coEvery { isManaged(address) } returns true
            coEvery { getConfig(address) } returns device.config
        }
        navCtrl = mockk(relaxed = true)
        return DeviceConfigViewModel(
            deviceAddress = address,
            deviceRepo = deviceRepo,
            volumeTool = mockk(relaxed = true),
            upgradeRepo = mockUpgradeRepo(infos),
            appRepo = mockk<eu.darken.bluemusic.common.apps.AppRepo>(relaxed = true).apply {
                every { apps } returns MutableStateFlow(emptySet())
            },
            eqCapabilities = mockk<EqCapabilities>(relaxed = true).apply {
                every { capabilities } returns MutableStateFlow(null)
                coEvery { refreshIfNeeded() } coAnswers {
                    probeRuns++
                    probeGate?.await()
                    null
                }
            },
            dispatcherProvider = TestDispatcherProvider(UnconfinedTestDispatcher(testScheduler)),
            navCtrl = navCtrl,
            permissionHelper = mockk(relaxed = true),
            companionAudioAccess = mockk<CompanionAudioAccess>(relaxed = true).apply {
                every { linkStates } returns MutableStateFlow(links)
                every { linkFailures } returns emptyFlow()
                every { isAudioHardeningApplicable } returns isLinkRequired
                coEvery { unlink(any()) } returns true
            }.also { companionAudioAccess = it },
            webpageTool = webpageTool,
        )
    }

    // The equalizer probe talks to the audio framework and can take a moment: the rest of the config
    // screen has nothing to do with it and must not wait for it.
    @Test
    fun `the screen renders while the equalizer probe is still running`() = runTest {
        val probe = CompletableDeferred<Unit>()
        val vm = viewModel(fakeUpgradeInfos(FakeUpgradeInfo(isPro = true, isSettled = true)), probeGate = probe)

        val rendered = async { vm.state.filterNotNull().first() }
        runCurrent()

        // The probe has to be running, or this would pass just as happily without one.
        probeRuns shouldBe 1
        probe.isCompleted shouldBe false

        rendered.isCompleted shouldBe true
        rendered.await().eqCapabilities shouldBe null

        probe.complete(Unit)
        advanceUntilIdle()
    }

    @Test
    fun `a settled free user hits the pro wall on a gated toggle`() = runTest {
        val vm = viewModel(fakeUpgradeInfos(FakeUpgradeInfo(isPro = false, isSettled = true)))

        val event = async { vm.events.first() }
        runCurrent()
        vm.handleAction(ConfigAction.OnToggleAutoPlay)
        advanceUntilIdle()

        event.await() shouldBe ConfigEvent.RequiresPro
        coVerify(exactly = 0) { deviceRepo.updateDevice(any(), any()) }
    }

    @Test
    fun `a pro user is not walled on a gated toggle while billing is still settling`() = runTest {
        val infos = fakeUpgradeInfos(FakeUpgradeInfo(isPro = false, isSettled = false))
        val vm = viewModel(infos)

        vm.handleAction(ConfigAction.OnToggleAutoPlay)
        // Suspend inside the gate's wait window without burning its timeout.
        runCurrent()
        infos.value = FakeUpgradeInfo(isPro = true, isSettled = true)
        advanceUntilIdle()

        coVerify { deviceRepo.updateDevice(address, any()) }
    }

    @Test
    fun `rows stay unlocked while the pro status is unknown`() = runTest {
        val vm = viewModel(fakeUpgradeInfos(FakeUpgradeInfo(isPro = false, isSettled = false)))

        vm.state.filterNotNull().first().isProVersion shouldBe true
    }

    @Test
    fun `rows lock once the user is confirmed free`() = runTest {
        val vm = viewModel(fakeUpgradeInfos(FakeUpgradeInfo(isPro = false, isSettled = true)))

        vm.state.filterNotNull().first().isProVersion shouldBe false
    }

    @Test
    fun `the launch-app route is gated too`() = runTest {
        val vm = viewModel(fakeUpgradeInfos(FakeUpgradeInfo(isPro = false, isSettled = true)))

        val event = async { vm.events.first() }
        runCurrent()
        vm.handleAction(ConfigAction.OnLaunchAppClicked)
        advanceUntilIdle()

        event.await() shouldBe ConfigEvent.RequiresPro
        verify(exactly = 0) { navCtrl.goTo(Nav.Main.AppSelection(address), any(), any()) }
    }

    // The equalizer screen is where the feature is explained and switched on, so a free user has to
    // get there: its own switch does the upselling.
    @Test
    fun `a free user reaches the equalizer screen`() = runTest {
        val vm = viewModel(fakeUpgradeInfos(FakeUpgradeInfo(isPro = false, isSettled = true)))

        vm.handleAction(ConfigAction.OnEqClicked)
        advanceUntilIdle()

        verify { navCtrl.goTo(Nav.Main.DeviceEq(address), any(), any()) }
    }

    @Test
    fun `a pro user reaches the equalizer screen`() = runTest {
        val vm = viewModel(fakeUpgradeInfos(FakeUpgradeInfo(isPro = true, isSettled = true)))

        vm.handleAction(ConfigAction.OnEqClicked)
        advanceUntilIdle()

        verify { navCtrl.goTo(Nav.Main.DeviceEq(address), any(), any()) }
    }

    @Test
    fun `the equalizer switch is gated too`() = runTest {
        val vm = viewModel(fakeUpgradeInfos(FakeUpgradeInfo(isPro = false, isSettled = true)))

        val event = async { vm.events.first() }
        runCurrent()
        vm.handleAction(ConfigAction.OnToggleEq)
        advanceUntilIdle()

        event.await() shouldBe ConfigEvent.RequiresPro
        coVerify(exactly = 0) { deviceRepo.updateDevice(any(), any()) }
    }

    @Test
    fun `a pro user can flip the equalizer switch`() = runTest {
        val vm = viewModel(fakeUpgradeInfos(FakeUpgradeInfo(isPro = true, isSettled = true)))

        vm.handleAction(ConfigAction.OnToggleEq)
        advanceUntilIdle()

        coVerify { deviceRepo.updateDevice(address, any()) }
    }

    @Test
    fun `the volume lock toggle routes a late-settling pro user through`() = runTest {
        val infos = fakeUpgradeInfos(FakeUpgradeInfo(isPro = false, isSettled = false))
        val vm = viewModel(infos)

        vm.handleAction(ConfigAction.OnToggleVolumeLock)
        runCurrent()
        infos.value = FakeUpgradeInfo(isPro = true, isSettled = true)
        advanceUntilIdle()

        coVerify { deviceRepo.updateDevice(address, any()) }
    }

    private fun DeviceConfigEntity.allGatedFeaturesOn() = copy(
        volumeLock = true,
        volumeLimit = true,
        volumeRateLimiter = true,
        autoplay = true,
        showHomeScreen = true,
        eqEnabled = true,
    )

    @Test
    fun `a free user changes no gated feature, on or off`() = runTest {
        val on = device.copy(config = device.config.allGatedFeaturesOn())
        val vm = viewModel(fakeUpgradeInfos(FakeUpgradeInfo(isPro = false, isSettled = true)), device = on)

        val actions = listOf(
            ConfigAction.OnToggleVolumeLock,
            ConfigAction.OnToggleVolumeLimit,
            ConfigAction.OnToggleVolumeRateLimiter,
            ConfigAction.OnToggleAutoPlay,
            ConfigAction.OnToggleShowHomeScreen,
            ConfigAction.OnToggleEq,
        )
        val events = async { vm.events.take(actions.size).toList() }
        runCurrent()
        actions.forEach { vm.handleAction(it) }
        advanceUntilIdle()

        events.await() shouldBe List(actions.size) { ConfigEvent.RequiresPro }
        coVerify(exactly = 0) { deviceRepo.updateDevice(any(), any()) }
    }

    @Test
    fun `a free user's upgrade tap opens the upgrade`() = runTest {
        val vm = viewModel(fakeUpgradeInfos(FakeUpgradeInfo(isPro = false, isSettled = true)))

        val event = async { vm.events.first() }
        runCurrent()
        vm.handleAction(ConfigAction.OnUpgradeClicked)
        advanceUntilIdle()

        event.await() shouldBe ConfigEvent.RequiresPro
        coVerify(exactly = 0) { deviceRepo.updateDevice(any(), any()) }
    }

    @Test
    fun `an unlinked device offers the link even after a dashboard dismissal`() = runTest {
        val vm = viewModel(
            fakeUpgradeInfos(FakeUpgradeInfo(isPro = true, isSettled = true)),
            links = mapOf(address to CompanionLinkState.UNLINKED),
        )

        val state = vm.state.filterNotNull().first()

        state.needsCompanionLink shouldBe true
        state.isCompanionLinked shouldBe false
        state.isCompanionLinkRequired shouldBe false
        state.hasCompanionAssociation shouldBe false
    }

    @Test
    fun `a device whose presence can't be observed offers the link and has an association to remove`() = runTest {
        val vm = viewModel(
            fakeUpgradeInfos(FakeUpgradeInfo(isPro = true, isSettled = true)),
            links = mapOf(address to CompanionLinkState.OBSERVE_FAILED),
        )

        val state = vm.state.filterNotNull().first()

        state.needsCompanionLink shouldBe true
        state.isCompanionLinked shouldBe false
        state.hasCompanionAssociation shouldBe true
    }

    @Test
    fun `a linked device shows its linked state`() = runTest {
        val vm = viewModel(
            fakeUpgradeInfos(FakeUpgradeInfo(isPro = true, isSettled = true)),
            links = mapOf(address to CompanionLinkState.LINKED),
            isLinkRequired = true,
        )

        val state = vm.state.filterNotNull().first()

        state.needsCompanionLink shouldBe false
        state.isCompanionLinked shouldBe true
    }

    @Test
    fun `learn more opens the companion link docs`() = runTest {
        val vm = viewModel(fakeUpgradeInfos(FakeUpgradeInfo(isPro = true, isSettled = true)))

        vm.handleAction(ConfigAction.OnOpenCompanionLinkDocs)
        advanceUntilIdle()

        verify { webpageTool.open(BlueMusicLinks.COMPANION_LINK) }
    }

    @Test
    fun `unlink asks for confirmation first`() = runTest {
        val vm = viewModel(
            fakeUpgradeInfos(FakeUpgradeInfo(isPro = true, isSettled = true)),
            links = mapOf(address to CompanionLinkState.LINKED),
        )

        val event = async { vm.events.first() }
        runCurrent()
        vm.handleAction(ConfigAction.OnUnlinkCompanion)
        advanceUntilIdle()

        event.await() shouldBe ConfigEvent.ShowUnlinkCompanionDialog
        coVerify(exactly = 0) { companionAudioAccess.unlink(any()) }
    }

    @Test
    fun `confirming the unlink removes the link of this device`() = runTest {
        val vm = viewModel(
            fakeUpgradeInfos(FakeUpgradeInfo(isPro = true, isSettled = true)),
            links = mapOf(address to CompanionLinkState.LINKED),
        )

        vm.handleAction(ConfigAction.OnConfirmUnlinkCompanion)
        advanceUntilIdle()

        coVerify(exactly = 1) { companionAudioAccess.unlink(address) }
    }

    @Test
    fun `a failed unlink is reported`() = runTest {
        val vm = viewModel(
            fakeUpgradeInfos(FakeUpgradeInfo(isPro = true, isSettled = true)),
            links = mapOf(address to CompanionLinkState.LINKED),
        )
        coEvery { companionAudioAccess.unlink(address) } returns false

        val event = async { vm.events.first() }
        runCurrent()
        vm.handleAction(ConfigAction.OnConfirmUnlinkCompanion)
        advanceUntilIdle()

        event.await() shouldBe ConfigEvent.CompanionUnlinkFailed
    }
}
