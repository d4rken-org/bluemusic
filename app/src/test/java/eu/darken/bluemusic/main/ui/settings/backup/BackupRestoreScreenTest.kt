package eu.darken.bluemusic.main.ui.settings.backup

import android.content.Context
import android.net.Uri
import androidx.annotation.PluralsRes
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.onNodeWithText
import androidx.test.core.app.ApplicationProvider
import eu.darken.bluemusic.R
import eu.darken.bluemusic.common.compose.PreviewWrapper
import eu.darken.bluemusic.devices.core.DeviceLimits
import eu.darken.bluemusic.main.backup.core.AppBackup
import io.kotest.matchers.shouldNotBe
import io.kotest.matchers.string.shouldContain
import io.kotest.matchers.string.shouldNotContain
import org.junit.Test
import org.robolectric.annotation.Config
import testhelpers.compose.BaseComposeRobolectricTest

// Tall enough that the LazyColumn composes the preview and result items without scrolling.
@Config(qualifiers = "w411dp-h2000dp")
class BackupRestoreScreenTest : BaseComposeRobolectricTest() {

    private val context: Context
        get() = ApplicationProvider.getApplicationContext()

    private fun limitText(@PluralsRes id: Int, count: Int): String =
        context.resources.getQuantityString(id, count, count, DeviceLimits.FREE_DEVICE_LIMIT)

    private fun preview(limitedCount: Int) = BackupRestoreViewModel.RestorePreview(
        fileUri = Uri.EMPTY,
        fileName = "backup.zip",
        backup = AppBackup(
            formatVersion = 1,
            appVersion = "3.2.0",
            appVersionCode = 32000L,
            createdAt = "2026-04-15T10:30:00Z",
        ),
        versionMismatch = false,
        deviceCount = 5,
        existingDeviceCount = 0,
        limitedCount = limitedCount,
        warnings = emptyList(),
    )

    private fun result(type: BackupRestoreViewModel.OperationType, limitedCount: Int) =
        BackupRestoreViewModel.OperationResult(
            type = type,
            deviceCount = 2,
            skippedCount = 0,
            limitedCount = limitedCount,
            fileName = "backup.zip",
        )

    private fun render(state: BackupRestoreViewModel.State) {
        composeRule.setContent {
            PreviewWrapper {
                BackupRestoreScreen(
                    state = state,
                    onNavigateUp = {},
                    onBackupClicked = {},
                    onRestoreClicked = {},
                    onToggleSkipExisting = {},
                    onConfirmRestore = {},
                    onCancelRestore = {},
                )
            }
        }
        composeRule.waitForIdle()
    }

    private fun assertShown(text: String) {
        composeRule.onNodeWithText(text, useUnmergedTree = true).assertIsDisplayed()
    }

    private fun assertNoLimitLine(@PluralsRes id: Int) {
        (0..10).forEach { count ->
            composeRule.onNodeWithText(limitText(id, count), useUnmergedTree = true).assertDoesNotExist()
        }
    }

    @Test
    fun `preview with one limited device shows the singular warning`() {
        val expected = limitText(R.plurals.backup_restore_preview_device_limit, 1)
        expected shouldContain DeviceLimits.FREE_DEVICE_LIMIT.toString()
        expected shouldNotContain "%"

        render(BackupRestoreViewModel.State(pendingRestore = preview(limitedCount = 1)))

        assertShown(expected)
    }

    @Test
    fun `preview with three limited devices shows the plural warning`() {
        val expected = limitText(R.plurals.backup_restore_preview_device_limit, 3)
        expected shouldNotBe limitText(R.plurals.backup_restore_preview_device_limit, 1)
        expected shouldContain DeviceLimits.FREE_DEVICE_LIMIT.toString()
        expected shouldNotContain "%"

        render(BackupRestoreViewModel.State(pendingRestore = preview(limitedCount = 3)))

        assertShown(expected)
    }

    @Test
    fun `preview without limited devices shows no limit line`() {
        render(BackupRestoreViewModel.State(pendingRestore = preview(limitedCount = 0)))

        assertShown(context.getString(R.string.backup_restore_preview_devices, 5))
        assertNoLimitLine(R.plurals.backup_restore_preview_device_limit)
        assertNoLimitLine(R.plurals.backup_restore_result_device_limit)
    }

    @Test
    fun `restore result with limited devices shows the limit line`() {
        val expected = limitText(R.plurals.backup_restore_result_device_limit, 3)
        expected shouldContain DeviceLimits.FREE_DEVICE_LIMIT.toString()
        expected shouldNotContain "%"

        render(
            BackupRestoreViewModel.State(
                lastResult = result(BackupRestoreViewModel.OperationType.RESTORE, limitedCount = 3),
            )
        )

        assertShown(context.getString(R.string.backup_restore_success_restore, 2, 0))
        assertShown(expected)
    }

    @Test
    fun `backup result shows no limit line`() {
        render(
            BackupRestoreViewModel.State(
                lastResult = result(BackupRestoreViewModel.OperationType.BACKUP, limitedCount = 3),
            )
        )

        assertShown(context.getString(R.string.backup_restore_success_backup, 2))
        assertNoLimitLine(R.plurals.backup_restore_result_device_limit)
    }
}
