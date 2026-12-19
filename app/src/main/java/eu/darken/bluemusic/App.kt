package eu.darken.bluemusic

import android.app.Application
import androidx.hilt.work.HiltWorkerFactory
import androidx.work.Configuration
import dagger.hilt.android.HiltAndroidApp
import eu.darken.bluemusic.bluetooth.core.BluetoothRepo
import eu.darken.bluemusic.common.BuildConfigWrap
import eu.darken.bluemusic.common.coroutine.AppScope
import eu.darken.bluemusic.common.coroutine.DispatcherProvider
import eu.darken.bluemusic.common.debug.DebugSettings
import eu.darken.bluemusic.common.debug.logging.LogCatLogger
import eu.darken.bluemusic.common.debug.logging.Logging
import eu.darken.bluemusic.common.debug.logging.Logging.Priority.ERROR
import eu.darken.bluemusic.common.debug.logging.asLog
import eu.darken.bluemusic.common.debug.logging.log
import eu.darken.bluemusic.common.debug.logging.logTag
import eu.darken.bluemusic.bluetooth.core.SourceDevice
import eu.darken.bluemusic.common.upgrade.UpgradeRepo
import eu.darken.bluemusic.common.upgrade.allowsProFeatures
import eu.darken.bluemusic.devices.core.DeviceRepo
import eu.darken.bluemusic.main.core.CurriculumVitae
import eu.darken.bluemusic.main.core.GeneralSettings
import eu.darken.bluemusic.main.ui.widget.WidgetManager
import eu.darken.bluemusic.monitor.core.audio.VolumeTool
import eu.darken.bluemusic.monitor.core.companion.AudioAccessGuard
import eu.darken.bluemusic.monitor.core.companion.CompanionAudioAccess
import eu.darken.bluemusic.monitor.core.service.MonitorControl
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import javax.inject.Inject
import kotlin.system.exitProcess

@HiltAndroidApp
class App : Application(), Configuration.Provider {

    @Inject @AppScope lateinit var appScope: CoroutineScope
    @Inject lateinit var dispatcherProvider: DispatcherProvider
    @Inject lateinit var workerFactory: HiltWorkerFactory
    @Inject lateinit var generalSettings: GeneralSettings
    @Inject lateinit var debugSettings: DebugSettings
    @Inject lateinit var curriculumVitae: CurriculumVitae
    @Inject lateinit var monitorControl: MonitorControl
    @Inject lateinit var volumeTool: VolumeTool
    @Inject lateinit var widgetManager: WidgetManager
    @Inject lateinit var deviceRepo: DeviceRepo
    @Inject lateinit var upgradeRepo: UpgradeRepo
    @Inject lateinit var bluetoothRepo: BluetoothRepo
    @Inject lateinit var companionAudioAccess: CompanionAudioAccess
    @Inject lateinit var audioAccessGuard: AudioAccessGuard

    override fun onCreate() {
        super.onCreate()
        if (BuildConfig.DEBUG) Logging.install(LogCatLogger())

        companionAudioAccess.start()
        audioAccessGuard.start()

        appScope.launch {
            curriculumVitae.updateAppLaunch()
        }

        widgetManager.syncWidgetPresence()

        appScope.launch {
            widgetManager.hasWidgets
                .drop(1)
                .collect { hasWidgets ->
                    if (!hasWidgets) return@collect
                    widgetManager.refreshWidgets()
                }
        }

        appScope.launch {
            widgetManager.hasWidgets
                .flatMapLatest { hasWidgets ->
                    if (!hasWidgets) return@flatMapLatest emptyFlow()
                    deviceRepo.devices
                        .map { devices ->
                            devices
                                .filter { it.type != SourceDevice.Type.PHONE_SPEAKER }
                                .firstOrNull { it.isActive }
                                ?.let { Triple(it.address, it.label, it.volumeLock) }
                        }
                        .distinctUntilChanged()
                        .drop(1)
                }
                .collect { widgetManager.refreshWidgets() }
        }

        appScope.launch {
            widgetManager.hasWidgets
                .flatMapLatest { hasWidgets ->
                    if (!hasWidgets) return@flatMapLatest emptyFlow()
                    // Settling counts as a change: unknown and Pro both render unlocked, but a widget
                    // left locked by an earlier process needs the settled answer to redraw.
                    upgradeRepo.upgradeInfo
                        .map { it.isSettled to it.allowsProFeatures }
                        .distinctUntilChanged()
                }
                .collect { widgetManager.refreshWidgets() }
        }

        appScope.launch {
            widgetManager.hasWidgets
                .flatMapLatest { hasWidgets ->
                    if (!hasWidgets) return@flatMapLatest emptyFlow()
                    bluetoothRepo.state
                        .map { it.isEnabled }
                        .distinctUntilChanged()
                        .drop(1)
                }
                .collect { widgetManager.refreshWidgets() }
        }

        val oldHandler = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, throwable ->
            log(TAG, ERROR) { "UNCAUGHT EXCEPTION: ${throwable.asLog()}" }
            if (oldHandler != null) oldHandler.uncaughtException(thread, throwable) else exitProcess(1)
            Thread.sleep(100)
        }

        log(TAG) { "onCreate() done! ${Exception().asLog()}" }
    }

    override fun getWorkManagerConfiguration(): Configuration =
        Configuration.Builder()
            .setMinimumLoggingLevel(
                when {
                    BuildConfigWrap.DEBUG -> android.util.Log.VERBOSE
                    BuildConfigWrap.BUILD_TYPE == BuildConfigWrap.BuildType.DEV -> android.util.Log.DEBUG
                    BuildConfigWrap.BUILD_TYPE == BuildConfigWrap.BuildType.BETA -> android.util.Log.INFO
                    BuildConfigWrap.BUILD_TYPE == BuildConfigWrap.BuildType.RELEASE -> android.util.Log.WARN
                    else -> android.util.Log.VERBOSE
                }
            )
            .setWorkerFactory(workerFactory)
            .build()

    companion object {
        private val TAG = logTag("App")
    }
}
