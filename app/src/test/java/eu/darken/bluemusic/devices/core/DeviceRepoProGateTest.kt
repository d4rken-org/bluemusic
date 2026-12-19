package eu.darken.bluemusic.devices.core

import eu.darken.bluemusic.bluetooth.core.BluetoothRepo
import eu.darken.bluemusic.bluetooth.core.SourceDevice
import eu.darken.bluemusic.bluetooth.core.SourceDeviceWrapper
import eu.darken.bluemusic.common.upgrade.FIRST_ANSWER_TIMEOUT
import eu.darken.bluemusic.common.upgrade.UpgradeRepo
import eu.darken.bluemusic.devices.core.database.DeviceConfigEntity
import eu.darken.bluemusic.devices.core.database.DeviceDatabase
import eu.darken.bluemusic.monitor.core.alert.AlertType
import io.kotest.matchers.shouldBe
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Test
import testhelpers.BaseTest
import testhelpers.coroutine.TestDispatcherProvider
import testhelpers.upgrade.FakeUpgradeInfo
import testhelpers.upgrade.fakeUpgradeInfos
import testhelpers.upgrade.mockUpgradeRepo

@OptIn(ExperimentalCoroutinesApi::class)
class DeviceRepoProGateTest : BaseTest() {

    private val address = "AA:BB:CC:DD:EE:FF"

    private val allProOn = DeviceConfigEntity(
        address = address,
        volumeLock = true,
        volumeLimit = true,
        volumeRateLimiter = true,
        autoplay = true,
        showHomeScreen = true,
        launchPkgs = listOf("some.player"),
        eqEnabled = true,
        connectionAlertType = AlertType.SOUND,
    )

    private fun TestScope.deviceRepo(
        infos: MutableStateFlow<UpgradeRepo.Info>,
        stored: DeviceConfigEntity = allProOn,
    ) = DeviceRepo(
        appScope = backgroundScope,
        deviceDatabase = mockk<DeviceDatabase>().apply {
            every { devices.getAllDevices() } returns MutableStateFlow(listOf(stored))
        },
        bluetoothRepo = mockk<BluetoothRepo>().apply {
            every { state } returns MutableStateFlow(
                BluetoothRepo.State(
                    isEnabled = true,
                    hasPermission = true,
                    devices = setOf(
                        SourceDeviceWrapper(
                            address = address,
                            alias = "Test Device",
                            name = "Test Device",
                            deviceType = SourceDevice.Type.HEADPHONES,
                            isConnected = true,
                        )
                    ),
                )
            )
        },
        dispatcherProvider = TestDispatcherProvider(UnconfinedTestDispatcher(testScheduler)),
        upgradeRepo = mockUpgradeRepo(infos),
    )

    @Test
    fun `without pro every pro feature runs at its free default`() = runTest {
        val repo = deviceRepo(fakeUpgradeInfos(FakeUpgradeInfo(isPro = false, isSettled = true)))

        repo.devices.first().single().config shouldBe allProOn.withoutProFeatures()
    }

    @Test
    fun `with pro the stored settings run`() = runTest {
        val repo = deviceRepo(fakeUpgradeInfos(FakeUpgradeInfo(isPro = true, isSettled = true)))

        repo.devices.first().single().config shouldBe allProOn
    }

    @Test
    fun `while billing is unsettled the free behaviour applies`() = runTest {
        val repo = deviceRepo(fakeUpgradeInfos(FakeUpgradeInfo(isPro = false, isSettled = false)))

        repo.devices.first().single().config shouldBe allProOn.withoutProFeatures()
    }

    @Test
    fun `a billing error the repo reports as not Pro applies the free behaviour`() = runTest {
        val repo = deviceRepo(fakeUpgradeInfos(FakeUpgradeInfo(isPro = false, isSettled = true, error = RuntimeException())))

        repo.devices.first().single().config shouldBe allProOn.withoutProFeatures()
    }

    @Test
    fun `grace the repo reports as Pro keeps the stored settings`() = runTest {
        val repo = deviceRepo(fakeUpgradeInfos(FakeUpgradeInfo(isPro = true, isSettled = false)))

        repo.devices.first().single().config shouldBe allProOn
    }

    @Test
    fun `billing settling as Pro switches the features on`() = runTest {
        val infos = fakeUpgradeInfos(FakeUpgradeInfo(isPro = false, isSettled = false))
        val repo = deviceRepo(infos)

        repo.devices.first().single().config shouldBe allProOn.withoutProFeatures()
        infos.value = FakeUpgradeInfo(isPro = true, isSettled = true)
        repo.devices.first().single().config shouldBe allProOn
    }

    @Test
    fun `losing pro switches the features off and getting it back restores them`() = runTest {
        val infos = fakeUpgradeInfos(FakeUpgradeInfo(isPro = true, isSettled = true))
        val repo = deviceRepo(infos)

        repo.devices.first().single().config.volumeLock shouldBe true
        infos.value = FakeUpgradeInfo(isPro = false, isSettled = true)
        repo.devices.first().single().config.volumeLock shouldBe false
        infos.value = FakeUpgradeInfo(isPro = true, isSettled = true)
        repo.devices.first().single().config.volumeLock shouldBe true
    }

    // Connect dispatch on a cold start: the event must carry the settings that apply once billing answers.
    @Test
    fun `a settled device waits for the billing answer before stripping pro settings`() = runTest {
        val infos = fakeUpgradeInfos(FakeUpgradeInfo(isPro = false, isSettled = false))
        val repo = deviceRepo(infos)

        val device = async { repo.getSettledDevice(address) }
        runCurrent()
        advanceTimeBy(500)
        infos.value = FakeUpgradeInfo(isPro = true, isSettled = true)

        device.await()!!.config shouldBe allProOn
    }

    @Test
    fun `a settled device is free when billing never answers`() = runTest {
        val repo = deviceRepo(fakeUpgradeInfos(FakeUpgradeInfo(isPro = false, isSettled = false)))

        repo.getSettledDevice(address)!!.config shouldBe allProOn.withoutProFeatures()
        currentTime shouldBe FIRST_ANSWER_TIMEOUT.inWholeMilliseconds
    }

    @Test
    fun `a settled device comes at once for a settled free user`() = runTest {
        val repo = deviceRepo(fakeUpgradeInfos(FakeUpgradeInfo(isPro = false, isSettled = true)))

        repo.getSettledDevice(address)!!.config shouldBe allProOn.withoutProFeatures()
        currentTime shouldBe 0
    }

    @Test
    fun `the gate keeps everything that is not a pro feature`() {
        val stored = allProOn.copy(volumeObserving = true, keepAwake = true, nudgeVolume = true)

        stored.withoutProFeatures() shouldBe DeviceConfigEntity(
            address = address,
            volumeObserving = true,
            keepAwake = true,
            nudgeVolume = true,
        )
    }
}
