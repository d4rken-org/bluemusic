package eu.darken.bluemusic.devices.ui.appselection

import eu.darken.bluemusic.bluetooth.core.SourceDevice
import eu.darken.bluemusic.bluetooth.core.SourceDeviceWrapper
import eu.darken.bluemusic.common.apps.AppRepo
import eu.darken.bluemusic.devices.core.DeviceRepo
import eu.darken.bluemusic.devices.core.ManagedDevice
import eu.darken.bluemusic.devices.core.database.DeviceConfigEntity
import eu.darken.bluemusic.devices.core.withoutProFeatures
import io.kotest.matchers.shouldBe
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Test
import testhelpers.BaseTest
import testhelpers.coroutine.TestDispatcherProvider

@OptIn(ExperimentalCoroutinesApi::class)
class AppSelectionViewModelTest : BaseTest() {

    private val address = "AA:BB:CC:DD:EE:FF"
    private val stored = DeviceConfigEntity(address = address, launchPkgs = listOf("a.player", "b.player"))

    // Without Pro the device list reads no launch apps while the stored config still has them.
    @Test
    fun `editing without pro starts from the stored launch apps, not the empty gated ones`() = runTest {
        val updates = mutableListOf<(DeviceConfigEntity) -> DeviceConfigEntity>()
        val deviceRepo = mockk<DeviceRepo>(relaxed = true).apply {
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
                        config = stored.withoutProFeatures(),
                    )
                )
            )
            coEvery { getConfig(address) } returns stored
            coEvery { updateDevice(address, capture(updates)) } returns Unit
        }
        val vm = AppSelectionViewModel(
            deviceAddress = address,
            context = mockk(relaxed = true),
            deviceRepo = deviceRepo,
            appRepo = mockk<AppRepo>().apply { every { apps } returns MutableStateFlow(emptySet()) },
            dispatcherProvider = TestDispatcherProvider(UnconfinedTestDispatcher(testScheduler)),
            navCtrl = mockk(relaxed = true),
        )
        backgroundScope.launch { vm.state.collect {} }
        advanceUntilIdle()

        vm.state.first { it != null }!!.selectedPackages shouldBe setOf("a.player", "b.player")

        vm.onAppToggled("c.player")
        advanceUntilIdle()

        updates.single()(stored).launchPkgs.toSet() shouldBe setOf("a.player", "b.player", "c.player")
    }
}
