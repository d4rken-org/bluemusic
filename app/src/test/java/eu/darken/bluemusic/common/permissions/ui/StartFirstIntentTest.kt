package eu.darken.bluemusic.common.permissions.ui

import android.app.Application
import android.content.ActivityNotFoundException
import android.content.ContextWrapper
import android.content.Intent
import androidx.test.core.app.ApplicationProvider
import eu.darken.bluemusic.R
import io.kotest.matchers.shouldBe
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowToast
import testhelpers.BaseTest
import testhelpers.TestApplication

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], application = TestApplication::class)
class StartFirstIntentTest : BaseTest() {

    private val application: Application
        get() = ApplicationProvider.getApplicationContext()

    private val first = Intent("test.FIRST")
    private val second = Intent("test.SECOND")
    private val third = Intent("test.THIRD")

    private class ScriptedContext(
        base: Application,
        private val failures: Map<String, () -> Nothing>,
    ) : ContextWrapper(base) {
        val attempted = mutableListOf<String>()
        val started = mutableListOf<String>()

        override fun startActivity(intent: Intent) {
            attempted += intent.action!!
            failures[intent.action]?.invoke()
            started += intent.action!!
        }
    }

    @Test
    fun `first intent starts`() {
        val context = ScriptedContext(application, emptyMap())

        context.startFirstOrToast(listOf(first, second))

        context.attempted shouldBe listOf("test.FIRST")
        context.started shouldBe listOf("test.FIRST")
        ShadowToast.shownToastCount() shouldBe 0
    }

    @Test
    fun `missing activity falls through to the next intent`() {
        val context = ScriptedContext(
            application,
            mapOf("test.FIRST" to { throw ActivityNotFoundException("none") }),
        )

        context.startFirstOrToast(listOf(first, second))

        context.attempted shouldBe listOf("test.FIRST", "test.SECOND")
        context.started shouldBe listOf("test.SECOND")
        ShadowToast.shownToastCount() shouldBe 0
    }

    @Test
    fun `security exception falls through to the next intent`() {
        val context = ScriptedContext(
            application,
            mapOf("test.FIRST" to { throw SecurityException("denied") }),
        )

        context.startFirstOrToast(listOf(first, second))

        context.attempted shouldBe listOf("test.FIRST", "test.SECOND")
        context.started shouldBe listOf("test.SECOND")
        ShadowToast.shownToastCount() shouldBe 0
    }

    @Test
    fun `nothing starting shows the toast`() {
        val context = ScriptedContext(
            application,
            mapOf(
                "test.FIRST" to { throw ActivityNotFoundException("none") },
                "test.SECOND" to { throw SecurityException("denied") },
                "test.THIRD" to { throw ActivityNotFoundException("none") },
            ),
        )

        context.startFirstOrToast(listOf(first, second, third))

        context.attempted shouldBe listOf("test.FIRST", "test.SECOND", "test.THIRD")
        context.started shouldBe emptyList()
        ShadowToast.shownToastCount() shouldBe 1
        ShadowToast.getTextOfLatestToast() shouldBe application.getString(R.string.general_error_no_compatible_app_found_msg)
    }
}
