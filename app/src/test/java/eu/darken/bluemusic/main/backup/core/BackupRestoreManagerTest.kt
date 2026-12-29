package eu.darken.bluemusic.main.backup.core

import android.content.ContentResolver
import android.content.Context
import android.net.Uri
import eu.darken.bluemusic.bluetooth.core.SourceDevice
import eu.darken.bluemusic.bluetooth.core.SourceDeviceWrapper
import eu.darken.bluemusic.common.upgrade.UpgradeRepo
import eu.darken.bluemusic.devices.core.DeviceRepo
import eu.darken.bluemusic.devices.core.DevicesSettings
import eu.darken.bluemusic.devices.core.ManagedDevice
import eu.darken.bluemusic.devices.core.database.DeviceConfigDao
import eu.darken.bluemusic.devices.core.database.DeviceConfigEntity
import eu.darken.bluemusic.devices.core.database.DeviceDatabase
import eu.darken.bluemusic.main.core.GeneralSettings
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.types.shouldBeInstanceOf
import io.kotest.matchers.collections.shouldContain
import io.kotest.matchers.collections.shouldContainExactlyInAnyOrder
import io.kotest.matchers.shouldBe
import io.mockk.Runs
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.coVerifyOrder
import io.mockk.every
import io.mockk.just
import io.mockk.mockk
import io.mockk.slot
import io.mockk.verify
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import testhelpers.BaseTest
import testhelpers.coroutine.TestDispatcherProvider
import testhelpers.upgrade.FakeUpgradeInfo
import testhelpers.upgrade.fakeUpgradeInfos
import testhelpers.upgrade.mockUpgradeRepo
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class BackupRestoreManagerTest : BaseTest() {

    @TempDir
    lateinit var tempDir: File

    private lateinit var context: Context
    private lateinit var contentResolver: ContentResolver
    private lateinit var deviceDatabase: DeviceDatabase
    private lateinit var dao: DeviceConfigDao
    private lateinit var devicesSettings: DevicesSettings
    private lateinit var generalSettings: GeneralSettings
    private lateinit var json: Json
    private lateinit var upgradeInfos: MutableStateFlow<UpgradeRepo.Info>
    private lateinit var upgradeRepo: UpgradeRepo
    private lateinit var visibleDevices: MutableStateFlow<List<ManagedDevice>>
    private lateinit var deviceRepo: DeviceRepo
    private lateinit var manager: BackupRestoreManager
    private val writes = mutableListOf<DeviceConfigEntity>()

    private val sampleEntity = DeviceConfigEntity(
        address = "AA:BB:CC:DD:EE:FF",
        customName = "Test Device",
        volumeLock = true,
    )

    private val sampleDeviceBackup = DeviceConfigBackup(
        address = "AA:BB:CC:DD:EE:FF",
        customName = "Backup Device",
    )

    @BeforeEach
    fun setup() {
        context = mockk(relaxed = true)
        contentResolver = mockk(relaxed = true)
        every { context.contentResolver } returns contentResolver

        dao = mockk(relaxed = true)
        deviceDatabase = mockk(relaxed = true)
        every { deviceDatabase.devices } returns dao
        coEvery { deviceDatabase.withTransaction<Any?>(any()) } coAnswers {
            val block = firstArg<suspend () -> Any?>()
            block()
        }
        coEvery { dao.getAllDevicesOnce() } returns emptyList()
        writes.clear()
        coEvery { dao.updateDevice(capture(writes)) } just Runs

        devicesSettings = mockk(relaxed = true)
        generalSettings = mockk(relaxed = true)
        coEvery { devicesSettings.toBackup() } returns DevicesSettingsBackup()
        coEvery { generalSettings.toBackup() } returns GeneralSettingsBackup()
        coEvery { devicesSettings.applyBackup(any()) } just Runs
        coEvery { generalSettings.applyBackup(any()) } just Runs
        every { generalSettings.detectUnknownEnums(any()) } returns emptyList()

        json = Json {
            ignoreUnknownKeys = true
            encodeDefaults = true
            explicitNulls = false
        }

        upgradeInfos = fakeUpgradeInfos(FakeUpgradeInfo(isPro = false))
        upgradeRepo = mockUpgradeRepo(upgradeInfos)
        visibleDevices = MutableStateFlow(emptyList())
        deviceRepo = mockk(relaxed = true)
        every { deviceRepo.devices } returns visibleDevices

        manager = BackupRestoreManager(
            context = context,
            deviceDatabase = deviceDatabase,
            devicesSettings = devicesSettings,
            generalSettings = generalSettings,
            json = json,
            dispatcherProvider = TestDispatcherProvider(),
            upgradeRepo = upgradeRepo,
            deviceRepo = deviceRepo,
        )
    }

    private fun tempUri(name: String): Pair<Uri, File> {
        val file = File(tempDir, name)
        val uri = mockk<Uri>(relaxed = true)
        every { uri.lastPathSegment } returns name
        every { contentResolver.openOutputStream(uri) } answers { FileOutputStream(file) }
        every { contentResolver.openInputStream(uri) } answers {
            if (file.exists()) FileInputStream(file) else null
        }
        return uri to file
    }

    @Test
    fun `createBackup writes zip containing backup json`() = runTest {
        val (uri, file) = tempUri("out.zip")
        coEvery { dao.getAllDevicesOnce() } returns listOf(sampleEntity)

        val result = manager.createBackup(uri)

        result.deviceConfigCount shouldBe 1
        file.exists() shouldBe true
        file.length() shouldBe file.length().also { it > 0 }
    }

    @Test
    fun `createBackup round-trips through parseBackup`() = runTest {
        val (uri, _) = tempUri("round.zip")
        coEvery { dao.getAllDevicesOnce() } returns listOf(sampleEntity)

        manager.createBackup(uri)
        val parsed = manager.parseBackup(uri)

        parsed.backup.deviceConfigs shouldContain sampleEntity.toBackup()
    }

    @Test
    fun `createBackup with empty device list produces valid zip`() = runTest {
        val (uri, _) = tempUri("empty.zip")
        coEvery { dao.getAllDevicesOnce() } returns emptyList()

        val result = manager.createBackup(uri)
        val parsed = manager.parseBackup(uri)

        result.deviceConfigCount shouldBe 0
        parsed.backup.deviceConfigs shouldBe emptyList()
    }

    @Test
    fun `createBackup throws BackupIoError when openOutputStream returns null`() = runTest {
        val uri = mockk<Uri>(relaxed = true)
        every { contentResolver.openOutputStream(uri) } returns null

        shouldThrow<BackupError.BackupIoError> {
            manager.createBackup(uri)
        }
    }

    @Test
    fun `parseBackup throws BackupIoError when openInputStream returns null`() = runTest {
        val uri = mockk<Uri>(relaxed = true)
        every { contentResolver.openInputStream(uri) } returns null

        shouldThrow<BackupError.BackupIoError> {
            manager.parseBackup(uri)
        }
    }

    @Test
    fun `parseBackup throws MissingBackupJson on zip without backup entry`() = runTest {
        val file = File(tempDir, "bogus.zip")
        ZipOutputStream(FileOutputStream(file)).use { zip ->
            zip.putNextEntry(ZipEntry("other.txt"))
            zip.write("hello".toByteArray())
            zip.closeEntry()
        }
        val uri = mockk<Uri>(relaxed = true)
        every { contentResolver.openInputStream(uri) } answers { FileInputStream(file) }

        shouldThrow<BackupError.MissingBackupJson> {
            manager.parseBackup(uri)
        }
    }

    @Test
    fun `parseBackup on non-zip garbage surfaces as BackupError`() = runTest {
        val file = File(tempDir, "garbage.bin").apply { writeBytes(byteArrayOf(1, 2, 3, 4, 5)) }
        val uri = mockk<Uri>(relaxed = true)
        every { contentResolver.openInputStream(uri) } answers { FileInputStream(file) }

        shouldThrow<BackupError> {
            manager.parseBackup(uri)
        }
    }

    @Test
    fun `parseBackup throws MalformedBackup on bad json inside valid zip`() = runTest {
        val file = File(tempDir, "bad.zip")
        ZipOutputStream(FileOutputStream(file)).use { zip ->
            zip.putNextEntry(ZipEntry("backup.json"))
            zip.write("{ this is not json".toByteArray())
            zip.closeEntry()
        }
        val uri = mockk<Uri>(relaxed = true)
        every { contentResolver.openInputStream(uri) } answers { FileInputStream(file) }

        shouldThrow<BackupError.MalformedBackup> {
            manager.parseBackup(uri)
        }
    }

    @Test
    fun `parseBackup throws UnsupportedFormatVersion on mismatched format`() = runTest {
        val file = File(tempDir, "fmt.zip")
        val backupJson = """
            {"formatVersion": 99, "appVersion": "9.9.9", "createdAt": "2026-01-01T00:00:00Z"}
        """.trimIndent()
        ZipOutputStream(FileOutputStream(file)).use { zip ->
            zip.putNextEntry(ZipEntry("backup.json"))
            zip.write(backupJson.toByteArray())
            zip.closeEntry()
        }
        val uri = mockk<Uri>(relaxed = true)
        every { contentResolver.openInputStream(uri) } answers { FileInputStream(file) }

        shouldThrow<BackupError.UnsupportedFormatVersion> {
            manager.parseBackup(uri)
        }
    }

    @Test
    fun `parseBackup accepts a v1 backup without the speaker hint flag`() = runTest {
        val file = File(tempDir, "v1.zip")
        val backupJson = """
            {
                "formatVersion": 1,
                "appVersion": "3.3.1",
                "createdAt": "2026-01-01T00:00:00Z",
                "deviceConfigs": [{"address": "AA:BB:CC:DD:EE:FF"}],
                "generalSettings": {"isDndAccessHintDismissed": true}
            }
        """.trimIndent()
        ZipOutputStream(FileOutputStream(file)).use { zip ->
            zip.putNextEntry(ZipEntry("backup.json"))
            zip.write(backupJson.toByteArray())
            zip.closeEntry()
        }
        val uri = mockk<Uri>(relaxed = true)
        every { contentResolver.openInputStream(uri) } answers { FileInputStream(file) }

        val parsed = manager.parseBackup(uri)

        parsed.backup.formatVersion shouldBe 1
        parsed.backup.generalSettings.isSpeakerHintDismissed shouldBe false

        manager.applyRestore(parsed.backup, skipExisting = false).deviceCount shouldBe 1
        coVerify { generalSettings.applyBackup(parsed.backup.generalSettings) }
    }

    @Test
    fun `parseBackup flags duplicate addresses in warnings`() = runTest {
        val (uri, file) = tempUri("dup.zip")
        val backup = AppBackup(
            formatVersion = 1,
            appVersion = "1.0.0",
            createdAt = "2026-01-01T00:00:00Z",
            deviceConfigs = listOf(
                DeviceConfigBackup(address = "AA:AA:AA:AA:AA:AA"),
                DeviceConfigBackup(address = "AA:AA:AA:AA:AA:AA", customName = "dup"),
                DeviceConfigBackup(address = "BB:BB:BB:BB:BB:BB"),
            ),
        )
        ZipOutputStream(FileOutputStream(file)).use { zip ->
            zip.putNextEntry(ZipEntry("backup.json"))
            zip.write(json.encodeToString(AppBackup.serializer(), backup).toByteArray())
            zip.closeEntry()
        }

        val parsed = manager.parseBackup(uri)

        parsed.enumWarnings.any { it.contains("AA:AA:AA:AA:AA:AA") } shouldBe true
    }

    @Test
    fun `applyRestore calls settings applyBackup after device writes`() = runTest {
        val backup = buildBackup(listOf(sampleDeviceBackup))

        manager.applyRestore(backup, skipExisting = false)

        coVerifyOrder {
            dao.updateDevice(any())
            devicesSettings.applyBackup(any())
            generalSettings.applyBackup(any())
        }
    }

    @Test
    fun `applyRestore skips existing addresses when skipExisting true`() = runTest {
        coEvery { dao.getAllDevicesOnce() } returns listOf(sampleEntity)
        val backup = buildBackup(
            listOf(
                sampleDeviceBackup,
                DeviceConfigBackup(address = "CC:CC:CC:CC:CC:CC"),
            )
        )

        val result = manager.applyRestore(backup, skipExisting = true)

        result.skippedCount shouldBe 1
        result.deviceCount shouldBe 1
        val written = slot<DeviceConfigEntity>()
        coVerify(exactly = 1) { dao.updateDevice(capture(written)) }
        written.captured.address shouldBe "CC:CC:CC:CC:CC:CC"
    }

    @Test
    fun `applyRestore deduplicates by address`() = runTest {
        val backup = buildBackup(
            listOf(
                DeviceConfigBackup(address = "AA:AA:AA:AA:AA:AA", customName = "first"),
                DeviceConfigBackup(address = "AA:AA:AA:AA:AA:AA", customName = "second"),
                DeviceConfigBackup(address = "BB:BB:BB:BB:BB:BB"),
            )
        )

        val result = manager.applyRestore(backup, skipExisting = false)

        result.deviceCount shouldBe 2
        val writes = mutableListOf<DeviceConfigEntity>()
        coVerify(exactly = 2) { dao.updateDevice(capture(writes)) }
        writes.map { it.address } shouldContainExactlyInAnyOrder listOf(
            "AA:AA:AA:AA:AA:AA",
            "BB:BB:BB:BB:BB:BB",
        )
        writes.first { it.address == "AA:AA:AA:AA:AA:AA" }.customName shouldBe "first"
    }

    @Test
    fun `applyRestore propagates device-loop exception and skips settings`() = runTest {
        coEvery { dao.updateDevice(any()) } throws IOException("write failed")
        val backup = buildBackup(listOf(sampleDeviceBackup))

        shouldThrow<IOException> {
            manager.applyRestore(backup, skipExisting = false)
        }
        coVerify(exactly = 0) { devicesSettings.applyBackup(any()) }
        coVerify(exactly = 0) { generalSettings.applyBackup(any()) }
    }

    @Test
    fun `parseBackup rejects an inverted volume limit pair as malformed`() = runTest {
        val (uri, file) = tempUri("inverted.zip")
        val backup = AppBackup(
            formatVersion = 1,
            appVersion = "1.0.0",
            createdAt = "2026-01-01T00:00:00Z",
            deviceConfigs = listOf(
                DeviceConfigBackup(
                    address = "AA:AA:AA:AA:AA:AA",
                    volumeLimit = true,
                    musicVolumeMin = 0.8f,
                    musicVolumeMax = 0.2f,
                ),
            ),
        )
        ZipOutputStream(FileOutputStream(file)).use { zip ->
            zip.putNextEntry(ZipEntry("backup.json"))
            zip.write(json.encodeToString(AppBackup.serializer(), backup).toByteArray())
            zip.closeEntry()
        }

        val error = shouldThrow<BackupError.MalformedBackup> {
            manager.parseBackup(uri)
        }
        error.cause.shouldBeInstanceOf<IllegalArgumentException>()
        error.message!!.contains("AA:AA:AA:AA:AA:AA") shouldBe true
    }

    @Test
    fun `parseBackup rejects an out-of-range volume limit bound`() = runTest {
        val (uri, file) = tempUri("outofrange.zip")
        val backup = AppBackup(
            formatVersion = 1,
            appVersion = "1.0.0",
            createdAt = "2026-01-01T00:00:00Z",
            deviceConfigs = listOf(
                DeviceConfigBackup(
                    address = "AA:AA:AA:AA:AA:AA",
                    volumeLimit = true,
                    alarmVolumeMax = 1.5f,
                ),
            ),
        )
        ZipOutputStream(FileOutputStream(file)).use { zip ->
            zip.putNextEntry(ZipEntry("backup.json"))
            zip.write(json.encodeToString(AppBackup.serializer(), backup).toByteArray())
            zip.closeEntry()
        }

        shouldThrow<BackupError.MalformedBackup> {
            manager.parseBackup(uri)
        }
    }

    @Test
    fun `parseBackup accepts a pinned volume limit where min equals max`() = runTest {
        val (uri, file) = tempUri("pinned.zip")
        val backup = AppBackup(
            formatVersion = 1,
            appVersion = "1.0.0",
            createdAt = "2026-01-01T00:00:00Z",
            deviceConfigs = listOf(
                DeviceConfigBackup(
                    address = "AA:AA:AA:AA:AA:AA",
                    volumeLimit = true,
                    musicVolumeMin = 0.4f,
                    musicVolumeMax = 0.4f,
                ),
            ),
        )
        ZipOutputStream(FileOutputStream(file)).use { zip ->
            zip.putNextEntry(ZipEntry("backup.json"))
            zip.write(json.encodeToString(AppBackup.serializer(), backup).toByteArray())
            zip.closeEntry()
        }

        manager.parseBackup(uri).backup.deviceConfigs.single().musicVolumeMax shouldBe 0.4f
    }

    @Test
    fun `free restore into empty db keeps the two newest of five new devices`() = runTest {
        val result = manager.applyRestore(buildBackup(fiveNewDevices), skipExisting = false)

        result shouldBe BackupRestoreManager.RestoreResult(deviceCount = 2, skippedCount = 0, limitedCount = 3)
        writes.map { it.address } shouldContainExactlyInAnyOrder listOf(ADDR_C, ADDR_E)
    }

    @Test
    fun `free restore of the same file again adds no new device`() = runTest {
        coEvery { dao.getAllDevicesOnce() } returns listOf(
            DeviceConfigEntity(address = ADDR_C),
            DeviceConfigEntity(address = ADDR_E),
        )

        val result = manager.applyRestore(buildBackup(fiveNewDevices), skipExisting = false)

        result shouldBe BackupRestoreManager.RestoreResult(deviceCount = 2, skippedCount = 0, limitedCount = 3)
        writes.map { it.address } shouldContainExactlyInAnyOrder listOf(ADDR_C, ADDR_E)
    }

    @Test
    fun `free restore with one visible device outside the backup writes one new device`() = runTest {
        coEvery { dao.getAllDevicesOnce() } returns listOf(DeviceConfigEntity(address = ADDR_VISIBLE_1))
        visibleDevices.value = listOf(managed(ADDR_VISIBLE_1))
        val backup = buildBackup(
            listOf(
                DeviceConfigBackup(address = ADDR_A, lastConnected = 100),
                DeviceConfigBackup(address = ADDR_B, lastConnected = 300),
                DeviceConfigBackup(address = ADDR_C, lastConnected = 200),
            )
        )

        val result = manager.applyRestore(backup, skipExisting = false)

        result shouldBe BackupRestoreManager.RestoreResult(deviceCount = 1, skippedCount = 0, limitedCount = 2)
        writes.map { it.address } shouldBe listOf(ADDR_B)
    }

    @Test
    fun `free restore of both visible devices plus new ones only updates the visible ones`() = runTest {
        coEvery { dao.getAllDevicesOnce() } returns listOf(
            DeviceConfigEntity(address = ADDR_VISIBLE_1),
            DeviceConfigEntity(address = ADDR_VISIBLE_2),
        )
        visibleDevices.value = listOf(managed(ADDR_VISIBLE_1), managed(ADDR_VISIBLE_2))
        val backup = buildBackup(
            listOf(
                DeviceConfigBackup(address = ADDR_VISIBLE_1),
                DeviceConfigBackup(address = ADDR_VISIBLE_2),
            ) + fiveNewDevices.take(3)
        )

        val result = manager.applyRestore(backup, skipExisting = false)

        result shouldBe BackupRestoreManager.RestoreResult(deviceCount = 2, skippedCount = 0, limitedCount = 3)
        writes.map { it.address } shouldContainExactlyInAnyOrder listOf(ADDR_VISIBLE_1, ADDR_VISIBLE_2)
    }

    @Test
    fun `free restore updates a visible stored device without using a slot`() = runTest {
        coEvery { dao.getAllDevicesOnce() } returns listOf(DeviceConfigEntity(address = ADDR_VISIBLE_1))
        visibleDevices.value = listOf(managed(ADDR_VISIBLE_1))
        val backup = buildBackup(
            listOf(
                DeviceConfigBackup(address = ADDR_VISIBLE_1, customName = "restored"),
                DeviceConfigBackup(address = ADDR_A, lastConnected = 100),
                DeviceConfigBackup(address = ADDR_B, lastConnected = 200),
            )
        )

        val result = manager.applyRestore(backup, skipExisting = false)

        result shouldBe BackupRestoreManager.RestoreResult(deviceCount = 2, skippedCount = 0, limitedCount = 1)
        writes.map { it.address } shouldContainExactlyInAnyOrder listOf(ADDR_VISIBLE_1, ADDR_B)
        writes.first { it.address == ADDR_VISIBLE_1 }.customName shouldBe "restored"
    }

    @Test
    fun `free restore skips a visible stored device with skipExisting without using a slot`() = runTest {
        coEvery { dao.getAllDevicesOnce() } returns listOf(DeviceConfigEntity(address = ADDR_VISIBLE_1))
        visibleDevices.value = listOf(managed(ADDR_VISIBLE_1))
        val backup = buildBackup(
            listOf(
                DeviceConfigBackup(address = ADDR_VISIBLE_1, customName = "restored"),
                DeviceConfigBackup(address = ADDR_A, lastConnected = 100),
                DeviceConfigBackup(address = ADDR_B, lastConnected = 200),
            )
        )

        val result = manager.applyRestore(backup, skipExisting = true)

        result shouldBe BackupRestoreManager.RestoreResult(deviceCount = 1, skippedCount = 1, limitedCount = 1)
        writes.map { it.address } shouldBe listOf(ADDR_B)
    }

    @Test
    fun `free restore keeps backup order on lastConnected ties`() = runTest {
        val backup = buildBackup(
            listOf(
                DeviceConfigBackup(address = ADDR_A, lastConnected = 500),
                DeviceConfigBackup(address = ADDR_B, lastConnected = 500),
                DeviceConfigBackup(address = ADDR_C, lastConnected = 500),
            )
        )

        val result = manager.applyRestore(backup, skipExisting = false)

        result.limitedCount shouldBe 1
        writes.map { it.address } shouldContainExactlyInAnyOrder listOf(ADDR_A, ADDR_B)
    }

    @Test
    fun `free restore deduplicates before ranking`() = runTest {
        val backup = buildBackup(
            listOf(
                DeviceConfigBackup(address = ADDR_A, customName = "first", lastConnected = 100),
                DeviceConfigBackup(address = ADDR_B, lastConnected = 300),
                DeviceConfigBackup(address = ADDR_C, lastConnected = 200),
                DeviceConfigBackup(address = ADDR_A, customName = "second", lastConnected = 900),
            )
        )

        val result = manager.applyRestore(backup, skipExisting = false)

        result shouldBe BackupRestoreManager.RestoreResult(deviceCount = 2, skippedCount = 0, limitedCount = 1)
        writes.map { it.address } shouldContainExactlyInAnyOrder listOf(ADDR_B, ADDR_C)
    }

    @Test
    fun `pro restore writes every device and never reads the device count`() = runTest {
        upgradeInfos.value = FakeUpgradeInfo(isPro = true)

        val result = manager.applyRestore(buildBackup(fiveNewDevices), skipExisting = false)

        result shouldBe BackupRestoreManager.RestoreResult(deviceCount = 5, skippedCount = 0, limitedCount = 0)
        writes.map { it.address } shouldContainExactlyInAnyOrder fiveNewDevices.map { it.address }
        verify(exactly = 0) { deviceRepo.devices }
    }

    @Test
    fun `free restore with every device limited still applies both settings`() = runTest {
        visibleDevices.value = listOf(managed(ADDR_VISIBLE_1), managed(ADDR_VISIBLE_2))
        val backup = buildBackup(fiveNewDevices)

        val result = manager.applyRestore(backup, skipExisting = false)

        result shouldBe BackupRestoreManager.RestoreResult(deviceCount = 0, skippedCount = 0, limitedCount = 5)
        coVerify(exactly = 0) { dao.updateDevice(any()) }
        coVerify(exactly = 1) { devicesSettings.applyBackup(backup.devicesSettings) }
        coVerify(exactly = 1) { generalSettings.applyBackup(backup.generalSettings) }
    }

    @Test
    fun `preview as free then apply as pro restores everything`() = runTest {
        val backup = buildBackup(fiveNewDevices)

        manager.previewRestore(backup).limitedCount shouldBe 3

        upgradeInfos.value = FakeUpgradeInfo(isPro = true)
        val result = manager.applyRestore(backup, skipExisting = false)

        result shouldBe BackupRestoreManager.RestoreResult(deviceCount = 5, skippedCount = 0, limitedCount = 0)
    }

    @Test
    fun `preview as pro then apply as free reports the real omissions`() = runTest {
        upgradeInfos.value = FakeUpgradeInfo(isPro = true)
        val backup = buildBackup(fiveNewDevices)

        manager.previewRestore(backup).limitedCount shouldBe 0

        upgradeInfos.value = FakeUpgradeInfo(isPro = false)
        val result = manager.applyRestore(backup, skipExisting = false)

        result shouldBe BackupRestoreManager.RestoreResult(deviceCount = 2, skippedCount = 0, limitedCount = 3)
        writes.map { it.address } shouldContainExactlyInAnyOrder listOf(ADDR_C, ADDR_E)
    }

    @Test
    fun `apply uses fewer slots when the visible count grew after preview`() = runTest {
        val backup = buildBackup(fiveNewDevices)

        manager.previewRestore(backup).limitedCount shouldBe 3

        visibleDevices.value = listOf(managed(ADDR_VISIBLE_1))
        val result = manager.applyRestore(backup, skipExisting = false)

        result shouldBe BackupRestoreManager.RestoreResult(deviceCount = 1, skippedCount = 0, limitedCount = 4)
        writes.map { it.address } shouldBe listOf(ADDR_E)
    }

    @Test
    fun `previewRestore counts unique, already configured and limited devices`() = runTest {
        coEvery { dao.getAllDevicesOnce() } returns listOf(DeviceConfigEntity(address = ADDR_VISIBLE_1))
        visibleDevices.value = listOf(managed(ADDR_VISIBLE_1))
        val backup = buildBackup(
            listOf(
                DeviceConfigBackup(address = ADDR_VISIBLE_1),
                DeviceConfigBackup(address = ADDR_A, lastConnected = 100),
                DeviceConfigBackup(address = ADDR_VISIBLE_1, customName = "dup"),
                DeviceConfigBackup(address = ADDR_B, lastConnected = 200),
                DeviceConfigBackup(address = ADDR_A, customName = "dup"),
            )
        )

        manager.previewRestore(backup) shouldBe BackupRestoreManager.RestorePreview(
            deviceCount = 3,
            existingCount = 1,
            limitedCount = 1,
        )
        coVerify(exactly = 0) { dao.updateDevice(any()) }
    }

    @Test
    fun `previewRestore as pro limits nothing and never reads the device count`() = runTest {
        upgradeInfos.value = FakeUpgradeInfo(isPro = true)
        coEvery { dao.getAllDevicesOnce() } returns listOf(DeviceConfigEntity(address = ADDR_A))

        manager.previewRestore(buildBackup(fiveNewDevices)) shouldBe BackupRestoreManager.RestorePreview(
            deviceCount = 5,
            existingCount = 1,
            limitedCount = 0,
        )
        verify(exactly = 0) { deviceRepo.devices }
    }

    // Newest first: E, C, D, B, A
    private val fiveNewDevices = listOf(
        DeviceConfigBackup(address = ADDR_A, lastConnected = 100),
        DeviceConfigBackup(address = ADDR_B, lastConnected = 200),
        DeviceConfigBackup(address = ADDR_C, lastConnected = 400),
        DeviceConfigBackup(address = ADDR_D, lastConnected = 300),
        DeviceConfigBackup(address = ADDR_E, lastConnected = 500),
    )

    private fun managed(address: String): ManagedDevice = ManagedDevice(
        isConnected = false,
        device = SourceDeviceWrapper(
            address = address,
            alias = address,
            name = address,
            deviceType = SourceDevice.Type.HEADPHONES,
            isConnected = false,
        ),
        config = DeviceConfigEntity(address = address),
    )

    private fun buildBackup(devices: List<DeviceConfigBackup>): AppBackup = AppBackup(
        formatVersion = 1,
        appVersion = "1.0.0",
        createdAt = "2026-01-01T00:00:00Z",
        deviceConfigs = devices,
    )

    companion object {
        private const val ADDR_A = "0A:00:00:00:00:0A"
        private const val ADDR_B = "0B:00:00:00:00:0B"
        private const val ADDR_C = "0C:00:00:00:00:0C"
        private const val ADDR_D = "0D:00:00:00:00:0D"
        private const val ADDR_E = "0E:00:00:00:00:0E"
        private const val ADDR_VISIBLE_1 = "1A:00:00:00:00:1A"
        private const val ADDR_VISIBLE_2 = "1B:00:00:00:00:1B"
    }
}
