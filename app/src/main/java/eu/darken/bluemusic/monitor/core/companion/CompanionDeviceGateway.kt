package eu.darken.bluemusic.monitor.core.companion

import android.annotation.SuppressLint
import android.companion.AssociationInfo
import android.companion.AssociationRequest
import android.companion.BluetoothDeviceFilter
import android.companion.CompanionDeviceManager
import android.companion.ObservingDevicePresenceRequest
import android.content.Context
import android.content.IntentSender
import android.content.pm.PackageManager
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import eu.darken.bluemusic.common.hasApiLevel
import javax.inject.Inject
import javax.inject.Singleton

interface CompanionDeviceGateway {

    val isSupported: Boolean

    fun associations(): List<CompanionAssociation>

    fun startObserving(association: CompanionAssociation)

    fun stopObserving(association: CompanionAssociation)

    fun disassociate(associationId: Int)

    fun associate(address: String, callback: Callback)

    interface Callback {
        fun onPending(intentSender: IntentSender)
        fun onCreated(associationId: Int)
        fun onFailure(cancelled: Boolean, reason: String?)
    }
}

data class CompanionAssociation(
    val id: Int,
    val address: String?,
)

@Singleton
class AndroidCompanionDeviceGateway @Inject constructor(
    @param:ApplicationContext private val context: Context,
) : CompanionDeviceGateway {

    // API 31-32 associate() needs an Activity context.
    override val isSupported: Boolean = hasApiLevel(COMPANION_LINK_API) &&
            context.packageManager.hasSystemFeature(PackageManager.FEATURE_COMPANION_DEVICE_SETUP)

    private val cdm: CompanionDeviceManager by lazy {
        context.getSystemService(CompanionDeviceManager::class.java)
    }

    @SuppressLint("NewApi")
    override fun associations(): List<CompanionAssociation> = cdm.myAssociations.map { it.toAssociation() }

    @SuppressLint("NewApi", "MissingPermission")
    override fun startObserving(association: CompanionAssociation) {
        if (hasApiLevel(36)) {
            cdm.startObservingDevicePresence(presenceRequest(association.id))
        } else {
            @Suppress("DEPRECATION")
            cdm.startObservingDevicePresence(association.requireAddress())
        }
    }

    @SuppressLint("NewApi", "MissingPermission")
    override fun stopObserving(association: CompanionAssociation) {
        if (hasApiLevel(36)) {
            cdm.stopObservingDevicePresence(presenceRequest(association.id))
        } else {
            @Suppress("DEPRECATION")
            cdm.stopObservingDevicePresence(association.requireAddress())
        }
    }

    @SuppressLint("NewApi")
    override fun disassociate(associationId: Int) {
        cdm.disassociate(associationId)
    }

    @SuppressLint("NewApi")
    override fun associate(address: String, callback: CompanionDeviceGateway.Callback) {
        val request = AssociationRequest.Builder()
            .addDeviceFilter(BluetoothDeviceFilter.Builder().setAddress(address).build())
            .setSingleDevice(true)
            .build()
        val failures = ConsentFailureForwarder(callback)
        cdm.associate(request, context.mainExecutor, object : CompanionDeviceManager.Callback() {
            override fun onAssociationPending(intentSender: IntentSender) = callback.onPending(intentSender)
            override fun onAssociationCreated(associationInfo: AssociationInfo) = callback.onCreated(associationInfo.id)
            override fun onFailure(errorCode: Int, error: CharSequence?) = failures.onFailure(errorCode, error?.toString())
            override fun onFailure(error: CharSequence?) = failures.onFailure(error?.toString())
        })
    }

    @SuppressLint("NewApi")
    private fun presenceRequest(associationId: Int) = ObservingDevicePresenceRequest.Builder()
        .setAssociationId(associationId)
        .build()

    private fun CompanionAssociation.requireAddress(): String =
        requireNotNull(address) { "Association without address: $this" }

    @SuppressLint("NewApi")
    private fun AssociationInfo.toAssociation() = CompanionAssociation(
        id = id,
        address = deviceMacAddress?.toString(),
    )
}

/**
 * Forwards the first failure of one association request. AOSP android16-release AssociationRequestCallbackProxy
 * delivers each failure through onFailure(errorCode, error) and then onFailure(error).
 */
internal class ConsentFailureForwarder(private val callback: CompanionDeviceGateway.Callback) {

    private var reported = false

    @SuppressLint("InlinedApi")
    fun onFailure(errorCode: Int, reason: String?) = report(
        cancelled = errorCode == CompanionDeviceManager.RESULT_USER_REJECTED ||
                errorCode == CompanionDeviceManager.RESULT_CANCELED,
        reason = reason,
    )

    // AOSP CompanionDeviceManager REASON_USER_REJECTED / REASON_CANCELED (@hide; android14-release, android16-release)
    fun onFailure(reason: String?) = report(cancelled = reason == "user_rejected" || reason == "canceled", reason = reason)

    private fun report(cancelled: Boolean, reason: String?) {
        if (reported) return
        reported = true
        callback.onFailure(cancelled = cancelled, reason = reason)
    }
}

/** Android 17: volume and ringer writes from a background service need audio control (BLUEMUSIC-7). */
const val AUDIO_HARDENING_API = 37

const val COMPANION_LINK_API = 33

@InstallIn(SingletonComponent::class)
@Module
abstract class CompanionModule {

    @Binds
    abstract fun companionDeviceGateway(gateway: AndroidCompanionDeviceGateway): CompanionDeviceGateway
}
