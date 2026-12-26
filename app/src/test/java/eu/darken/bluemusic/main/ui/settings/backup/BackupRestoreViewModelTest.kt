package eu.darken.bluemusic.main.ui.settings.backup

import android.net.Uri
import eu.darken.bluemusic.common.navigation.NavigationController
import eu.darken.bluemusic.main.backup.core.AppBackup
import eu.darken.bluemusic.main.backup.core.BackupRestoreManager
import eu.darken.bluemusic.main.backup.core.DeviceConfigBackup
import io.kotest.matchers.collections.shouldContain
import io.kotest.matchers.nulls.shouldNotBeNull
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldEndWith
import io.kotest.matchers.string.shouldStartWith
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.take
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import testhelpers.BaseTest
import testhelpers.coroutine.TestDispatcherProvider
import java.io.IOException

@OptIn(ExperimentalCoroutinesApi::class)
class BackupRestoreViewModelTest : BaseTest() {

    private lateinit var navCtrl: NavigationController
    private lateinit var backupRestoreManager: BackupRestoreManager

    private val sampleBackup = AppBackup(
        formatVersion = 1,
        appVersion = "1.0.0",
        createdAt = "2026-01-01T00:00:00Z",
        deviceConfigs = listOf(
            DeviceConfigBackup(address = "AA:AA:AA:AA:AA:AA"),
            DeviceConfigBackup(address = "BB:BB:BB:BB:BB:BB"),
        ),
    )

    @BeforeEach
    fun setup() {
        navCtrl = mockk(relaxed = true)
        backupRestoreManager = mockk(relaxed = true)
        coEvery { backupRestoreManager.previewRestore(any()) } returns BackupRestoreManager.RestorePreview(
            deviceCount = 2,
            existingCount = 0,
            limitedCount = 0,
        )
    }

    private fun viewModel(): BackupRestoreViewModel = BackupRestoreViewModel(
        dispatcherProvider = TestDispatcherProvider(UnconfinedTestDispatcher()),
        navCtrl = navCtrl,
        backupRestoreManager = backupRestoreManager,
    )

    @Test
    fun `onBackupClicked emits OpenBackupPicker with dated filename`() = runTest {
        val vm = viewModel()

        val received = mutableListOf<BackupRestoreEvent>()
        val job = launch { vm.events.take(1).toList(received) }

        vm.onBackupClicked()
        advanceUntilIdle()
        job.join()

        val event = received.single() as BackupRestoreEvent.OpenBackupPicker
        event.suggestedName shouldStartWith "bluemusic-backup-"
        event.suggestedName shouldEndWith ".zip"
    }

    @Test
    fun `onRestoreClicked emits OpenRestorePicker`() = runTest {
        val vm = viewModel()

        val received = mutableListOf<BackupRestoreEvent>()
        val job = launch { vm.events.take(1).toList(received) }

        vm.onRestoreClicked()
        advanceUntilIdle()
        job.join()

        received.single() shouldBe BackupRestoreEvent.OpenRestorePicker
    }

    @Test
    fun `onBackupUriSelected populates lastResult and clears isWorking`() = runTest {
        val uri = mockk<Uri>(relaxed = true)
        coEvery { backupRestoreManager.createBackup(uri) } returns BackupRestoreManager.BackupResult(deviceConfigCount = 3)
        every { backupRestoreManager.resolveFileName(uri) } returns "export.zip"
        val vm = viewModel()

        vm.onBackupUriSelected(uri)
        advanceUntilIdle()

        val state = vm.state.filterNotNull().first()
        state.isWorking shouldBe false
        state.lastResult?.type shouldBe BackupRestoreViewModel.OperationType.BACKUP
        state.lastResult?.deviceCount shouldBe 3
        state.lastResult?.fileName shouldBe "export.zip"
    }

    @Test
    fun `onRestoreUriSelected takes preview counts from previewRestore`() = runTest {
        val uri = mockk<Uri>(relaxed = true)
        coEvery { backupRestoreManager.parseBackup(uri) } returns BackupRestoreManager.ParseResult(
            backup = sampleBackup,
            versionMismatch = false,
            enumWarnings = listOf("warn"),
        )
        every { backupRestoreManager.resolveFileName(uri) } returns "incoming.zip"
        // Deliberately not derivable from sampleBackup's two configs, so the counts can only come from previewRestore
        coEvery { backupRestoreManager.previewRestore(sampleBackup) } returns BackupRestoreManager.RestorePreview(
            deviceCount = 7,
            existingCount = 4,
            limitedCount = 3,
        )
        val vm = viewModel()

        vm.onRestoreUriSelected(uri)
        advanceUntilIdle()

        coVerify(exactly = 1) { backupRestoreManager.previewRestore(sampleBackup) }
        val preview = vm.state.filterNotNull().first().pendingRestore
        preview.shouldNotBeNull()
        preview.deviceCount shouldBe 7
        preview.existingDeviceCount shouldBe 4
        preview.limitedCount shouldBe 3
        preview.warnings shouldContain "warn"
        preview.fileName shouldBe "incoming.zip"
    }

    @Test
    fun `onConfirmRestore result uses the limited count from applyRestore, not the preview`() = runTest {
        val uri = mockk<Uri>(relaxed = true)
        coEvery { backupRestoreManager.parseBackup(uri) } returns BackupRestoreManager.ParseResult(
            backup = sampleBackup,
            versionMismatch = false,
            enumWarnings = emptyList(),
        )
        every { backupRestoreManager.resolveFileName(uri) } returns "r.zip"
        coEvery { backupRestoreManager.previewRestore(sampleBackup) } returns BackupRestoreManager.RestorePreview(
            deviceCount = 5,
            existingCount = 0,
            limitedCount = 3,
        )
        coEvery { backupRestoreManager.applyRestore(sampleBackup, any()) } returns BackupRestoreManager.RestoreResult(
            deviceCount = 1,
            skippedCount = 0,
            limitedCount = 4,
        )
        val vm = viewModel()

        vm.onRestoreUriSelected(uri)
        advanceUntilIdle()
        vm.state.filterNotNull().first().pendingRestore?.limitedCount shouldBe 3

        vm.onConfirmRestore()
        advanceUntilIdle()

        val result = vm.state.filterNotNull().first().lastResult
        result.shouldNotBeNull()
        result.type shouldBe BackupRestoreViewModel.OperationType.RESTORE
        result.deviceCount shouldBe 1
        result.limitedCount shouldBe 4
    }

    @Test
    fun `second onConfirmRestore while a restore runs does not apply again`() = runTest {
        val uri = mockk<Uri>(relaxed = true)
        coEvery { backupRestoreManager.parseBackup(uri) } returns BackupRestoreManager.ParseResult(
            backup = sampleBackup,
            versionMismatch = false,
            enumWarnings = emptyList(),
        )
        every { backupRestoreManager.resolveFileName(uri) } returns "r.zip"
        val gate = CompletableDeferred<Unit>()
        coEvery { backupRestoreManager.applyRestore(any(), any()) } coAnswers {
            gate.await()
            BackupRestoreManager.RestoreResult(deviceCount = 2, skippedCount = 0, limitedCount = 0)
        }
        val vm = viewModel()

        vm.onRestoreUriSelected(uri)
        advanceUntilIdle()

        vm.onConfirmRestore()
        advanceUntilIdle()
        vm.state.filterNotNull().first().isWorking shouldBe true

        vm.onConfirmRestore()
        advanceUntilIdle()

        coVerify(exactly = 1) { backupRestoreManager.applyRestore(any(), any()) }

        gate.complete(Unit)
        advanceUntilIdle()

        coVerify(exactly = 1) { backupRestoreManager.applyRestore(any(), any()) }
        val state = vm.state.filterNotNull().first()
        state.isWorking shouldBe false
        state.pendingRestore shouldBe null
        state.lastResult?.deviceCount shouldBe 2
    }

    @Test
    fun `onConfirmRestore without pending preview is a no-op`() = runTest {
        val vm = viewModel()

        vm.onConfirmRestore()
        advanceUntilIdle()

        coVerify(exactly = 0) { backupRestoreManager.applyRestore(any(), any()) }
        vm.state.filterNotNull().first().isWorking shouldBe false
    }

    @Test
    fun `onConfirmRestore applies backup with current skipExisting flag`() = runTest {
        val uri = mockk<Uri>(relaxed = true)
        coEvery { backupRestoreManager.parseBackup(uri) } returns BackupRestoreManager.ParseResult(
            backup = sampleBackup,
            versionMismatch = false,
            enumWarnings = emptyList(),
        )
        every { backupRestoreManager.resolveFileName(uri) } returns "r.zip"
        coEvery { backupRestoreManager.applyRestore(any(), any()) } returns BackupRestoreManager.RestoreResult(
            deviceCount = 2,
            skippedCount = 0,
            limitedCount = 0,
        )
        val vm = viewModel()

        vm.onRestoreUriSelected(uri)
        advanceUntilIdle()
        vm.onToggleSkipExisting(true)
        advanceUntilIdle()
        vm.onConfirmRestore()
        advanceUntilIdle()

        coVerify { backupRestoreManager.applyRestore(sampleBackup, skipExisting = true) }
        val state = vm.state.filterNotNull().first()
        state.pendingRestore shouldBe null
        state.lastResult?.type shouldBe BackupRestoreViewModel.OperationType.RESTORE
        state.lastResult?.deviceCount shouldBe 2
    }

    @Test
    fun `onConfirmRestore preserves pendingRestore when applyRestore throws`() = runTest {
        val uri = mockk<Uri>(relaxed = true)
        coEvery { backupRestoreManager.parseBackup(uri) } returns BackupRestoreManager.ParseResult(
            backup = sampleBackup,
            versionMismatch = false,
            enumWarnings = emptyList(),
        )
        every { backupRestoreManager.resolveFileName(uri) } returns "r.zip"
        coEvery { backupRestoreManager.applyRestore(any(), any()) } throws IOException("boom")
        val vm = viewModel()

        vm.onRestoreUriSelected(uri)
        advanceUntilIdle()
        // Swallow the expected error so it doesn't fail the test through errorEvents
        val errorJob = launch { vm.errorEvents.take(1).toList() }

        vm.onConfirmRestore()
        advanceUntilIdle()
        errorJob.join()

        val state = vm.state.filterNotNull().first()
        state.pendingRestore.shouldNotBeNull()
        state.lastResult shouldBe null
        state.isWorking shouldBe false
    }

    @Test
    fun `onCancelRestore clears pendingRestore`() = runTest {
        val uri = mockk<Uri>(relaxed = true)
        coEvery { backupRestoreManager.parseBackup(uri) } returns BackupRestoreManager.ParseResult(
            backup = sampleBackup,
            versionMismatch = false,
            enumWarnings = emptyList(),
        )
        every { backupRestoreManager.resolveFileName(uri) } returns "r.zip"
        val vm = viewModel()

        vm.onRestoreUriSelected(uri)
        advanceUntilIdle()
        vm.onCancelRestore()
        advanceUntilIdle()

        vm.state.filterNotNull().first().pendingRestore shouldBe null
    }

    @Test
    fun `onToggleSkipExisting updates state`() = runTest {
        val vm = viewModel()

        vm.onToggleSkipExisting(true)
        advanceUntilIdle()

        vm.state.filterNotNull().first().skipExisting shouldBe true
    }

    @Test
    fun `createBackup exception propagates via errorEvents and clears isWorking`() = runTest {
        val uri = mockk<Uri>(relaxed = true)
        coEvery { backupRestoreManager.createBackup(uri) } throws IOException("disk full")
        val vm = viewModel()

        val errors = mutableListOf<Throwable>()
        val job = launch { vm.errorEvents.take(1).toList(errors) }

        vm.onBackupUriSelected(uri)
        advanceUntilIdle()
        job.join()

        errors.single().message shouldBe "disk full"
        val state = vm.state.filterNotNull().first()
        state.isWorking shouldBe false
        state.lastResult shouldBe null
    }
}
