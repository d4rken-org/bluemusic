package eu.darken.bluemusic.monitor.core.service

import android.media.AudioManager
import eu.darken.bluemusic.bluetooth.core.SourceDevice
import eu.darken.bluemusic.bluetooth.core.SourceDeviceWrapper
import eu.darken.bluemusic.devices.core.DeviceRepo
import eu.darken.bluemusic.devices.core.ManagedDevice
import eu.darken.bluemusic.devices.core.database.DeviceConfigEntity
import eu.darken.bluemusic.monitor.core.audio.AudioStream
import eu.darken.bluemusic.monitor.core.audio.RingerMode
import eu.darken.bluemusic.monitor.core.audio.RingerModeEvent
import eu.darken.bluemusic.monitor.core.audio.VolumeBand
import eu.darken.bluemusic.monitor.core.audio.VolumeLimitEnforcer
import eu.darken.bluemusic.monitor.core.audio.VolumeMode
import eu.darken.bluemusic.monitor.core.audio.VolumeTool
import eu.darken.bluemusic.monitor.core.modules.volume.VolumeObservationGate
import io.kotest.matchers.shouldBe
import io.mockk.Runs
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.just
import io.mockk.mockk
import io.mockk.slot
import io.mockk.verify
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import testhelpers.BaseTest
import testhelpers.audio.normalRingerTool

class RingerModeTransitionHandlerTest : BaseTest() {

    private val address = "AA:BB:CC:DD:EE:FF"
    private val device = SourceDeviceWrapper(
        address = address,
        alias = "Test Headphones",
        name = "Test Headphones",
        deviceType = SourceDevice.Type.HEADPHONES,
        isConnected = true,
    )

    private val devicesFlow = MutableStateFlow(emptyList<ManagedDevice>())
    private val deviceRepo = mockk<DeviceRepo>(relaxed = true)
    private val volumeTool = mockk<VolumeTool>(relaxed = true)
    private val observationGate = VolumeObservationGate()
    private val ownerRegistry = eu.darken.bluemusic.monitor.core.ownership.AudioStreamOwnerRegistry()

    // The enforcer only needs the stream bounds, so it runs on its own AudioManager while the
    // handler's VolumeTool stays a mock for call verification.
    private val boundsAudioManager = mockk<AudioManager>(relaxed = true).also {
        every { it.getStreamMaxVolume(any()) } returns 15
    }
    private val limitEnforcer = VolumeLimitEnforcer(VolumeTool(boundsAudioManager), normalRingerTool())

    private val handler = RingerModeTransitionHandler(
        deviceRepo = deviceRepo,
        volumeTool = volumeTool,
        limitEnforcer = limitEnforcer,
        observationGate = observationGate,
        ownerRegistry = ownerRegistry,
    )

    @BeforeEach
    fun setup() {
        every { deviceRepo.devices } returns devicesFlow
    }

    @Test
    fun `transition to NORMAL suppresses notification and re-applies stored volume`() = runTest {
        setActiveDevice(notificationVolume = 0.6f)
        every {
            volumeTool.resolveBoundedLevel(AudioStream.Id.STREAM_NOTIFICATION, 0.6f, null, null)
        } returns 4

        handler.handle(RingerModeEvent(oldMode = RingerMode.SILENT, newMode = RingerMode.NORMAL))

        coVerify(exactly = 1) {
            volumeTool.changeVolume(
                streamId = AudioStream.Id.STREAM_NOTIFICATION,
                targetLevel = 4,
                visible = false,
            )
        }
    }

    @Test
    fun `transition to NORMAL re-applies the level the band allows`() = runTest {
        setActiveDevice(notificationVolume = 0.6f, volumeLimit = true, notificationVolumeMax = 0.3f)
        every {
            volumeTool.resolveBoundedLevel(
                AudioStream.Id.STREAM_NOTIFICATION,
                0.6f,
                VolumeBand(min = null, max = 0.3f),
                // 0.3 of a 0..15 stream floors to level 4
                0..4,
            )
        } returns 2

        handler.handle(RingerModeEvent(oldMode = RingerMode.SILENT, newMode = RingerMode.NORMAL))

        coVerify(exactly = 1) {
            volumeTool.changeVolume(
                streamId = AudioStream.Id.STREAM_NOTIFICATION,
                targetLevel = 2,
                visible = false,
            )
        }
    }

    @Test
    fun `notification is unsuppressed after transition to NORMAL completes`() = runTest {
        setActiveDevice(notificationVolume = 0.6f)

        handler.handle(RingerModeEvent(oldMode = RingerMode.SILENT, newMode = RingerMode.NORMAL))

        observationGate.isSuppressed(AudioStream.Id.STREAM_NOTIFICATION) shouldBe false
    }

    @Test
    fun `transition to NORMAL without stored notification volume skips suppression`() = runTest {
        setActiveDevice(notificationVolume = null)

        handler.handle(RingerModeEvent(oldMode = RingerMode.SILENT, newMode = RingerMode.NORMAL))

        coVerify(exactly = 0) { volumeTool.changeVolume(any<AudioStream.Id>(), any<Float>(), any<Boolean>()) }
        observationGate.isSuppressed(AudioStream.Id.STREAM_NOTIFICATION) shouldBe false
    }

    @Test
    fun `transition to SILENT does not suppress notification`() = runTest {
        setActiveDevice(notificationVolume = 0.6f)

        handler.handle(RingerModeEvent(oldMode = RingerMode.NORMAL, newMode = RingerMode.SILENT))

        coVerify(exactly = 0) { volumeTool.changeVolume(any<AudioStream.Id>(), any<Float>(), any<Boolean>()) }
        observationGate.isSuppressed(AudioStream.Id.STREAM_NOTIFICATION) shouldBe false
    }

    @Test
    fun `transition to VIBRATE does not suppress notification`() = runTest {
        setActiveDevice(notificationVolume = 0.6f)

        handler.handle(RingerModeEvent(oldMode = RingerMode.NORMAL, newMode = RingerMode.VIBRATE))

        coVerify(exactly = 0) { volumeTool.changeVolume(any<AudioStream.Id>(), any<Float>(), any<Boolean>()) }
        observationGate.isSuppressed(AudioStream.Id.STREAM_NOTIFICATION) shouldBe false
    }

    @Test
    fun `no active device is a no-op`() = runTest {
        devicesFlow.value = emptyList()

        handler.handle(RingerModeEvent(oldMode = RingerMode.SILENT, newMode = RingerMode.NORMAL))

        coVerify(exactly = 0) { deviceRepo.updateDevice(any(), any()) }
    }

    @Test
    fun `device without ringtone volume configured is a no-op`() = runTest {
        setActiveDevice(ringVolume = null, notificationVolume = 0.6f)

        handler.handle(RingerModeEvent(oldMode = RingerMode.SILENT, newMode = RingerMode.NORMAL))

        coVerify(exactly = 0) { deviceRepo.updateDevice(any(), any()) }
    }

    @Test
    fun `notification suppression is released even when updateDevice throws`() = runTest {
        setActiveDevice(notificationVolume = 0.6f, volumeObserving = true)
        coEvery { deviceRepo.updateDevice(any(), any()) } throws RuntimeException("DB error")

        try {
            handler.handle(RingerModeEvent(oldMode = RingerMode.SILENT, newMode = RingerMode.NORMAL))
        } catch (_: RuntimeException) {
            // expected
        }

        observationGate.isSuppressed(AudioStream.Id.STREAM_NOTIFICATION) shouldBe false
    }

    @Test
    fun `two active devices different names - only owner gets ringer write`() = runTest {
        val ownerAddr = "AA:BB:CC:DD:EE:FF"
        val nonOwnerAddr = "11:22:33:44:55:66"

        val ownerDevice = SourceDeviceWrapper(
            address = ownerAddr,
            alias = "AirPods",
            name = "AirPods",
            deviceType = SourceDevice.Type.HEADPHONES,
            isConnected = true,
        )
        val nonOwnerDevice = SourceDeviceWrapper(
            address = nonOwnerAddr,
            alias = "Speaker",
            name = "Speaker",
            deviceType = SourceDevice.Type.PORTABLE_SPEAKER,
            isConnected = true,
        )

        devicesFlow.value = listOf(
            ManagedDevice(
                isConnected = true,
                device = nonOwnerDevice,
                config = DeviceConfigEntity(
                    address = nonOwnerAddr,
                    ringVolume = 0.5f,
                    notificationVolume = 0.6f,
                    volumeObserving = true,
                    isEnabled = true,
                ),
            ),
            ManagedDevice(
                isConnected = true,
                device = ownerDevice,
                config = DeviceConfigEntity(
                    address = ownerAddr,
                    ringVolume = 0.5f,
                    notificationVolume = 0.6f,
                    volumeObserving = true,
                    isEnabled = true,
                ),
            ),
        )
        // Non-owner connected first, owner connected later → owner wins
        ownerRegistry.onDeviceConnected(nonOwnerAddr, "Speaker", SourceDevice.Type.PORTABLE_SPEAKER, 1000L, 0L)
        ownerRegistry.onDeviceConnected(ownerAddr, "AirPods", SourceDevice.Type.HEADPHONES, 2000L, 1L)

        handler.handle(RingerModeEvent(oldMode = RingerMode.SILENT, newMode = RingerMode.NORMAL))

        coVerify(exactly = 1) { deviceRepo.updateDevice(ownerAddr, any()) }
        coVerify(exactly = 0) { deviceRepo.updateDevice(nonOwnerAddr, any()) }
    }

    @Test
    fun `dual earbuds in owner group - both get ringer write`() = runTest {
        val budL = "AA:BB:CC:DD:EE:01"
        val budR = "AA:BB:CC:DD:EE:02"

        val deviceL = SourceDeviceWrapper(
            address = budL,
            alias = "Buds3 Pro",
            name = "Buds3 Pro",
            deviceType = SourceDevice.Type.HEADPHONES,
            isConnected = true,
        )
        val deviceR = SourceDeviceWrapper(
            address = budR,
            alias = "Buds3 Pro",
            name = "Buds3 Pro",
            deviceType = SourceDevice.Type.HEADPHONES,
            isConnected = true,
        )

        devicesFlow.value = listOf(
            ManagedDevice(
                isConnected = true,
                device = deviceL,
                config = DeviceConfigEntity(
                    address = budL,
                    ringVolume = 0.5f,
                    notificationVolume = 0.6f,
                    volumeObserving = true,
                    isEnabled = true,
                ),
            ),
            ManagedDevice(
                isConnected = true,
                device = deviceR,
                config = DeviceConfigEntity(
                    address = budR,
                    ringVolume = 0.5f,
                    notificationVolume = 0.6f,
                    volumeObserving = true,
                    isEnabled = true,
                ),
            ),
        )
        // Same name + type + within 10s → grouped
        ownerRegistry.onDeviceConnected(budL, "Buds3 Pro", SourceDevice.Type.HEADPHONES, 1000L, 0L)
        ownerRegistry.onDeviceConnected(budR, "Buds3 Pro", SourceDevice.Type.HEADPHONES, 1002L, 1L)

        handler.handle(RingerModeEvent(oldMode = RingerMode.SILENT, newMode = RingerMode.NORMAL))

        coVerify(exactly = 1) { deviceRepo.updateDevice(budL, any()) }
        coVerify(exactly = 1) { deviceRepo.updateDevice(budR, any()) }
    }

    private suspend fun setActiveDevice(
        ringVolume: Float? = 0.5f,
        notificationVolume: Float? = null,
        volumeLimit: Boolean = false,
        notificationVolumeMax: Float? = null,
        volumeObserving: Boolean = false,
        volumeLock: Boolean = false,
    ) {
        devicesFlow.value = listOf(
            ManagedDevice(
                isConnected = true,
                device = device,
                config = DeviceConfigEntity(
                    address = address,
                    lastConnected = 0L,
                    ringVolume = ringVolume,
                    notificationVolume = notificationVolume,
                    volumeLimit = volumeLimit,
                    notificationVolumeMax = notificationVolumeMax,
                    volumeObserving = volumeObserving,
                    volumeLock = volumeLock,
                    isEnabled = true,
                ),
            )
        )
        ownerRegistry.onDeviceConnected(
            address = address,
            label = "Test Headphones",
            deviceType = eu.darken.bluemusic.bluetooth.core.SourceDevice.Type.HEADPHONES,
            receivedAtElapsedMs = 1000L,
            sequence = 0L,
        )
    }

    @Test
    fun `grouped earbuds - the strictest notification ceiling reaches the write`() = runTest {
        val budL = "AA:BB:CC:DD:EE:01"
        val budR = "AA:BB:CC:DD:EE:02"

        fun bud(addr: String, notificationVolumeMax: Float) = ManagedDevice(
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
                ringVolume = 0.5f,
                notificationVolume = 0.6f,
                volumeLimit = true,
                notificationVolumeMax = notificationVolumeMax,
                isEnabled = true,
            ),
        )

        // The looser member is first, so an iteration-order bug would pick level 12, not 3.
        devicesFlow.value = listOf(bud(budL, 0.8f), bud(budR, 0.2f))
        ownerRegistry.onDeviceConnected(budL, "Buds3 Pro", SourceDevice.Type.HEADPHONES, 1000L, 0L)
        ownerRegistry.onDeviceConnected(budR, "Buds3 Pro", SourceDevice.Type.HEADPHONES, 1002L, 1L)

        every {
            volumeTool.resolveBoundedLevel(AudioStream.Id.STREAM_NOTIFICATION, 0.6f, any(), 0..3)
        } returns 3

        handler.handle(RingerModeEvent(oldMode = RingerMode.SILENT, newMode = RingerMode.NORMAL))

        coVerify(exactly = 1) {
            volumeTool.changeVolume(
                streamId = AudioStream.Id.STREAM_NOTIFICATION,
                targetLevel = 3,
                visible = false,
            )
        }
    }

    @Test
    fun `observing off - VIBRATE is not saved`() = runTest {
        setActiveDevice(notificationVolume = 0.6f)

        handler.handle(RingerModeEvent(oldMode = RingerMode.NORMAL, newMode = RingerMode.VIBRATE))

        coVerify(exactly = 0) { deviceRepo.updateDevice(any(), any()) }
    }

    @Test
    fun `observing off - NORMAL is not saved but notification is re-applied`() = runTest {
        setActiveDevice(notificationVolume = 0.6f)
        every {
            volumeTool.resolveBoundedLevel(AudioStream.Id.STREAM_NOTIFICATION, 0.6f, null, null)
        } returns 4

        handler.handle(RingerModeEvent(oldMode = RingerMode.VIBRATE, newMode = RingerMode.NORMAL))

        coVerify(exactly = 0) { deviceRepo.updateDevice(any(), any()) }
        coVerify(exactly = 1) {
            volumeTool.changeVolume(
                streamId = AudioStream.Id.STREAM_NOTIFICATION,
                targetLevel = 4,
                visible = false,
            )
        }
        observationGate.isSuppressed(AudioStream.Id.STREAM_NOTIFICATION) shouldBe false
    }

    @Test
    fun `observing overridden by volume lock - ringer change is not saved`() = runTest {
        setActiveDevice(volumeObserving = true, volumeLock = true)

        handler.handle(RingerModeEvent(oldMode = RingerMode.NORMAL, newMode = RingerMode.VIBRATE))

        coVerify(exactly = 0) { deviceRepo.updateDevice(any(), any()) }
    }

    @Test
    fun `observing on - VIBRATE is saved as the vibrate sentinel`() = runTest {
        setActiveDevice(volumeObserving = true)
        val update = slot<(DeviceConfigEntity) -> DeviceConfigEntity>()
        coEvery { deviceRepo.updateDevice(address, capture(update)) } just Runs

        handler.handle(RingerModeEvent(oldMode = RingerMode.NORMAL, newMode = RingerMode.VIBRATE))

        coVerify(exactly = 1) { deviceRepo.updateDevice(address, any()) }
        val updated = update.captured(DeviceConfigEntity(address = address, ringVolume = 0.5f))
        updated.ringVolume shouldBe VolumeMode.LEGACY_VIBRATE_VALUE
        coVerify(exactly = 0) { volumeTool.changeVolume(any<AudioStream.Id>(), any<Int>(), any<Boolean>()) }
    }

    @Test
    fun `earbud group - only the observing member is saved, first member stays notification source`() = runTest {
        val budL = "AA:BB:CC:DD:EE:01"
        val budR = "AA:BB:CC:DD:EE:02"

        fun bud(addr: String, notificationVolume: Float, volumeObserving: Boolean) = ManagedDevice(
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
                ringVolume = 0.5f,
                notificationVolume = notificationVolume,
                volumeObserving = volumeObserving,
                isEnabled = true,
            ),
        )

        devicesFlow.value = listOf(
            bud(budL, notificationVolume = 0.6f, volumeObserving = false),
            bud(budR, notificationVolume = 0.2f, volumeObserving = true),
        )
        ownerRegistry.onDeviceConnected(budL, "Buds3 Pro", SourceDevice.Type.HEADPHONES, 1000L, 0L)
        ownerRegistry.onDeviceConnected(budR, "Buds3 Pro", SourceDevice.Type.HEADPHONES, 1002L, 1L)

        every {
            volumeTool.resolveBoundedLevel(AudioStream.Id.STREAM_NOTIFICATION, 0.6f, any(), any())
        } returns 9
        every {
            volumeTool.resolveBoundedLevel(AudioStream.Id.STREAM_NOTIFICATION, 0.2f, any(), any())
        } returns 3

        handler.handle(RingerModeEvent(oldMode = RingerMode.VIBRATE, newMode = RingerMode.NORMAL))

        coVerify(exactly = 0) { deviceRepo.updateDevice(budL, any()) }
        coVerify(exactly = 1) { deviceRepo.updateDevice(budR, any()) }
        coVerify(exactly = 1) {
            volumeTool.changeVolume(
                streamId = AudioStream.Id.STREAM_NOTIFICATION,
                targetLevel = 9,
                visible = false,
            )
        }
        coVerify(exactly = 0) {
            volumeTool.changeVolume(
                streamId = AudioStream.Id.STREAM_NOTIFICATION,
                targetLevel = 3,
                visible = false,
            )
        }
    }
}
