package eu.darken.bluemusic.devices.core

import eu.darken.bluemusic.bluetooth.core.SourceDevice
import eu.darken.bluemusic.bluetooth.core.SourceDeviceWrapper
import eu.darken.bluemusic.devices.core.database.DeviceConfigEntity
import io.kotest.matchers.shouldBe
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.slot
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Test
import testhelpers.BaseTest
import testhelpers.upgrade.FakeUpgradeInfo
import testhelpers.upgrade.fakeUpgradeInfos
import testhelpers.upgrade.mockUpgradeRepo

@OptIn(ExperimentalCoroutinesApi::class)
class VolumeLockToggleTest : BaseTest() {

    private val address = "AA:BB:CC:DD:EE:FF"

    private fun deviceRepo(
        config: DeviceConfigEntity = DeviceConfigEntity(address = address),
        managed: Boolean = true,
    ): DeviceRepo = mockk<DeviceRepo>(relaxed = true).apply {
        coEvery { isManaged(address) } returns managed
        coEvery { getConfig(address) } returns config.takeIf { managed }
        every { devices } returns MutableStateFlow(
            listOf(
                ManagedDevice(
                    isConnected = true,
                    device = SourceDeviceWrapper(
                        address = address,
                        alias = "Test Device",
                        name = "Test Device",
                        deviceType = SourceDevice.Type.HEADPHONES,
                        isConnected = true,
                    ),
                    config = config,
                )
            )
        )
    }

    @Test
    fun `a settled non-pro user cannot turn the lock on`() = runTest {
        val repo = deviceRepo()
        val upgradeRepo = mockUpgradeRepo(fakeUpgradeInfos(FakeUpgradeInfo(isPro = false, isSettled = true)))

        repo.toggleVolumeLock(address, upgradeRepo) shouldBe ToggleResult.NOT_PRO
        coVerify(exactly = 0) { repo.updateDevice(any(), any()) }
    }

    @Test
    fun `a non-pro user can always turn the lock off`() = runTest {
        val locked = DeviceConfigEntity(address = address, volumeLock = true)
        val repo = deviceRepo(locked)
        val upgradeRepo = mockUpgradeRepo(fakeUpgradeInfos(FakeUpgradeInfo(isPro = false, isSettled = true)))
        val update = slot<(DeviceConfigEntity) -> DeviceConfigEntity>()
        coEvery { repo.updateDevice(address, capture(update)) } returns Unit

        repo.toggleVolumeLock(address, upgradeRepo) shouldBe ToggleResult.SUCCESS
        update.captured(locked).volumeLock shouldBe false
    }

    // Bluetooth off or the device unpaired: it drops out of the device list but stays configured.
    @Test
    fun `a non-pro user can turn the lock off while the device is not listed`() = runTest {
        val locked = DeviceConfigEntity(address = address, volumeLock = true)
        val repo = deviceRepo(locked).apply { every { devices } returns MutableStateFlow(emptyList()) }
        val upgradeRepo = mockUpgradeRepo(fakeUpgradeInfos(FakeUpgradeInfo(isPro = false, isSettled = true)))
        val update = slot<(DeviceConfigEntity) -> DeviceConfigEntity>()
        coEvery { repo.updateDevice(address, capture(update)) } returns Unit

        repo.toggleVolumeLock(address, upgradeRepo) shouldBe ToggleResult.SUCCESS
        update.captured(locked).volumeLock shouldBe false
    }

    @Test
    fun `a pro user flips the lock both ways`() = runTest {
        val upgradeRepo = mockUpgradeRepo(fakeUpgradeInfos(FakeUpgradeInfo(isPro = true, isSettled = true)))
        val update = slot<(DeviceConfigEntity) -> DeviceConfigEntity>()

        val off = DeviceConfigEntity(address = address)
        deviceRepo(off).apply { coEvery { updateDevice(address, capture(update)) } returns Unit }
            .toggleVolumeLock(address, upgradeRepo) shouldBe ToggleResult.SUCCESS
        update.captured(off).volumeLock shouldBe true

        val on = DeviceConfigEntity(address = address, volumeLock = true)
        deviceRepo(on).apply { coEvery { updateDevice(address, capture(update)) } returns Unit }
            .toggleVolumeLock(address, upgradeRepo) shouldBe ToggleResult.SUCCESS
        update.captured(on).volumeLock shouldBe false
    }

    // Both taps read the row before either wrote it.
    @Test
    fun `two quick taps by a pro user flip twice`() = runTest {
        val on = DeviceConfigEntity(address = address, volumeLock = true)
        val repo = deviceRepo(on)
        val upgradeRepo = mockUpgradeRepo(fakeUpgradeInfos(FakeUpgradeInfo(isPro = true, isSettled = true)))
        val updates = mutableListOf<(DeviceConfigEntity) -> DeviceConfigEntity>()
        coEvery { repo.updateDevice(address, capture(updates)) } returns Unit

        repo.toggleVolumeLock(address, upgradeRepo)
        repo.toggleVolumeLock(address, upgradeRepo)

        updates.fold(on) { config, update -> update(config) }.volumeLock shouldBe true
    }

    @Test
    fun `two quick taps by a free user only turn it off`() = runTest {
        val on = DeviceConfigEntity(address = address, volumeLock = true)
        val repo = deviceRepo(on)
        val upgradeRepo = mockUpgradeRepo(fakeUpgradeInfos(FakeUpgradeInfo(isPro = false, isSettled = true)))
        val updates = mutableListOf<(DeviceConfigEntity) -> DeviceConfigEntity>()
        coEvery { repo.updateDevice(address, capture(updates)) } returns Unit

        repo.toggleVolumeLock(address, upgradeRepo)
        repo.toggleVolumeLock(address, upgradeRepo)

        updates.fold(on) { config, update -> update(config) }.volumeLock shouldBe false
    }

    @Test
    fun `a pro user is not denied while billing is still settling`() = runTest {
        val repo = deviceRepo()
        val infos = fakeUpgradeInfos(FakeUpgradeInfo(isPro = false, isSettled = false))

        val result = async { repo.toggleVolumeLock(address, mockUpgradeRepo(infos)) }
        // Suspend inside the gate's wait window without burning its timeout.
        runCurrent()
        infos.value = FakeUpgradeInfo(isPro = true, isSettled = true)

        result.await() shouldBe ToggleResult.SUCCESS
        coVerify { repo.updateDevice(address, any()) }
    }

    @Test
    fun `an unmanaged device is reported as such for a pro user`() = runTest {
        val repo = deviceRepo(managed = false)
        val upgradeRepo = mockUpgradeRepo(fakeUpgradeInfos(FakeUpgradeInfo(isPro = true, isSettled = true)))

        repo.toggleVolumeLock(address, upgradeRepo) shouldBe ToggleResult.NOT_MANAGED
    }
}
