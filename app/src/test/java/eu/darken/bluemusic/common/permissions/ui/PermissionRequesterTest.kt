package eu.darken.bluemusic.common.permissions.ui

import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import androidx.activity.compose.LocalActivityResultRegistryOwner
import androidx.activity.result.ActivityResultRegistry
import androidx.activity.result.ActivityResultRegistryOwner
import androidx.activity.result.contract.ActivityResultContract
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.CompositionLocalProvider
import androidx.core.app.ActivityOptionsCompat
import eu.darken.bluemusic.common.permissions.RuntimePermission
import io.kotest.assertions.assertSoftly
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.collections.shouldHaveSize
import io.kotest.matchers.shouldBe
import org.junit.Test
import testhelpers.compose.BaseComposeRobolectricTest

class PermissionRequesterTest : BaseComposeRobolectricTest() {

    /** Every launch is answered with RESULT_CANCELED and no data, like a request interrupted by Home. */
    private class CancellingRegistry : ActivityResultRegistry() {
        val launches = mutableListOf<Any?>()

        override fun <I, O> onLaunch(
            requestCode: Int,
            contract: ActivityResultContract<I, O>,
            input: I,
            options: ActivityOptionsCompat?,
        ) {
            launches += input
            dispatchResult(requestCode, Activity.RESULT_CANCELED, null)
        }
    }

    /** Every launch is answered with RESULT_OK and a denial of BLUETOOTH_CONNECT. */
    private class DenyingRegistry : ActivityResultRegistry() {
        val launches = mutableListOf<Any?>()

        override fun <I, O> onLaunch(
            requestCode: Int,
            contract: ActivityResultContract<I, O>,
            input: I,
            options: ActivityOptionsCompat?,
        ) {
            launches += input
            val data = Intent()
                .putExtra(
                    ActivityResultContracts.RequestMultiplePermissions.EXTRA_PERMISSIONS,
                    arrayOf("android.permission.BLUETOOTH_CONNECT"),
                )
                .putExtra(
                    ActivityResultContracts.RequestMultiplePermissions.EXTRA_PERMISSION_GRANT_RESULTS,
                    intArrayOf(PackageManager.PERMISSION_DENIED),
                )
            dispatchResult(requestCode, Activity.RESULT_OK, data)
        }
    }

    @Test
    fun `cancelled request reports no result and can be launched again`() {
        val registry = CancellingRegistry()
        val owner = object : ActivityResultRegistryOwner {
            override val activityResultRegistry: ActivityResultRegistry = registry
        }
        val results = mutableListOf<Triple<RuntimePermission, Boolean, Boolean>>()
        lateinit var requester: PermissionRequester

        composeRule.setContent {
            CompositionLocalProvider(LocalActivityResultRegistryOwner provides owner) {
                requester = rememberPermissionRequester(
                    permissions = setOf(RuntimePermission.BLUETOOTH),
                    manifestPermission = { "android.permission.BLUETOOTH_CONNECT" },
                    onRationale = { _, _ -> },
                    onResult = { p, g, r -> results += Triple(p, g, r) },
                )
            }
        }

        composeRule.runOnIdle { requester.request(RuntimePermission.BLUETOOTH) }
        composeRule.waitForIdle()
        composeRule.runOnIdle { requester.request(RuntimePermission.BLUETOOTH) }
        composeRule.waitForIdle()

        assertSoftly {
            results.shouldBeEmpty()
            registry.launches.size shouldBe 2
        }
    }

    @Test
    fun `denied request reports the denial`() {
        val registry = DenyingRegistry()
        val owner = object : ActivityResultRegistryOwner {
            override val activityResultRegistry: ActivityResultRegistry = registry
        }
        val results = mutableListOf<Triple<RuntimePermission, Boolean, Boolean>>()
        lateinit var requester: PermissionRequester

        composeRule.setContent {
            CompositionLocalProvider(LocalActivityResultRegistryOwner provides owner) {
                requester = rememberPermissionRequester(
                    permissions = setOf(RuntimePermission.BLUETOOTH),
                    manifestPermission = { "android.permission.BLUETOOTH_CONNECT" },
                    onRationale = { _, _ -> },
                    onResult = { p, g, r -> results += Triple(p, g, r) },
                )
            }
        }

        composeRule.runOnIdle { requester.request(RuntimePermission.BLUETOOTH) }
        composeRule.waitForIdle()

        assertSoftly {
            registry.launches shouldHaveSize 1
            results shouldHaveSize 1
            results.single().first shouldBe RuntimePermission.BLUETOOTH
            results.single().second shouldBe false
        }
    }
}
