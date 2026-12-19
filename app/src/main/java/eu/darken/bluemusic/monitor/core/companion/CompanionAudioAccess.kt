package eu.darken.bluemusic.monitor.core.companion

import android.content.IntentSender
import eu.darken.bluemusic.bluetooth.core.speaker.FakeSpeakerDevice
import eu.darken.bluemusic.common.coroutine.AppScope
import eu.darken.bluemusic.common.coroutine.DispatcherProvider
import eu.darken.bluemusic.common.datastore.value
import eu.darken.bluemusic.common.debug.logging.Logging.Priority.ERROR
import eu.darken.bluemusic.common.debug.logging.Logging.Priority.INFO
import eu.darken.bluemusic.common.debug.logging.Logging.Priority.WARN
import eu.darken.bluemusic.common.debug.logging.asLog
import eu.darken.bluemusic.common.debug.logging.log
import eu.darken.bluemusic.common.debug.logging.logTag
import eu.darken.bluemusic.common.flow.setupCommonEventHandlers
import eu.darken.bluemusic.common.hasApiLevel
import eu.darken.bluemusic.devices.core.DeviceAddr
import eu.darken.bluemusic.devices.core.DevicesSettings
import eu.darken.bluemusic.devices.core.database.DeviceDatabase
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.retryWhen
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.util.concurrent.atomic.AtomicLong
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds

/**
 * Keeps one presence-observed companion association per managed Bluetooth device. While an associated
 * device is present the system binds [BlueMusicCompanionService], which may start the monitor from the
 * background and, on Android 17, lets its volume writes apply (see [AUDIO_HARDENING_API]).
 */
@Singleton
class CompanionAudioAccess @Inject constructor(
    @param:AppScope private val appScope: CoroutineScope,
    private val dispatcherProvider: DispatcherProvider,
    private val deviceDatabase: DeviceDatabase,
    private val devicesSettings: DevicesSettings,
    private val gateway: CompanionDeviceGateway,
) {

    /** Android 17 hardening applies to this process, whether or not a link can be offered. */
    val isAudioHardeningApplicable: Boolean get() = hasApiLevel(AUDIO_HARDENING_API)

    val isSupported: Boolean get() = gateway.isSupported

    private val syncLock = Mutex()

    /** Null until the first successful read. */
    private val associationsState = MutableStateFlow<List<CompanionAssociation>?>(null)

    /** Associations whose presence observation threw on the last attempt. */
    private val observeFailed = MutableStateFlow<Set<Int>>(emptySet())

    /** Presence observation as requested by this process; absent means unknown. */
    private val observing = mutableMapOf<Int, Boolean>()

    /** Candidates of the last successful sync; null before the first one. Guarded by [syncLock]. */
    private var lastCandidates: List<CompanionCandidate>? = null

    private val refreshRequests = MutableSharedFlow<Unit>(
        extraBufferCapacity = 1,
        onBufferOverflow = BufferOverflow.DROP_OLDEST,
    )

    private val _linkFailures = MutableSharedFlow<LinkFailure>(extraBufferCapacity = 4)

    /** Association failures reported after the consent screen was handed out. */
    val linkFailures: Flow<LinkFailure> = _linkFailures

    private val _linkStates = MutableStateFlow<Map<DeviceAddr, CompanionLinkState>>(emptyMap())

    /** Link state of each managed Bluetooth device. Empty while unknown or unsupported. */
    val linkStates: StateFlow<Map<DeviceAddr, CompanionLinkState>> = _linkStates.asStateFlow()

    private val _isSynced = MutableStateFlow(false)

    /** True once [linkStates] reflects a successful read of the associations. */
    val isSynced: StateFlow<Boolean> = _isSynced.asStateFlow()

    private val _presenceChanges = MutableStateFlow(0L)

    /** Counts presence events of associated devices, plus a delayed repeat of each. */
    val presenceChanges: StateFlow<Long> = _presenceChanges.asStateFlow()

    /**
     * An associated device appeared or disappeared. With REQUEST_COMPANION_RUN_IN_BACKGROUND the system adds or
     * removes its own battery exemption around these events, so a repeat follows once that has settled.
     */
    fun onPresenceChanged() {
        _presenceChanges.update { it + 1 }
        appScope.launch {
            delay(PRESENCE_SETTLE_DELAY)
            _presenceChanges.update { it + 1 }
        }
    }

    /** There is no association change listener, so associations removed in system settings need a re-read. */
    fun refresh() {
        refreshRequests.tryEmit(Unit)
    }

    fun start() {
        if (!isSupported) {
            log(TAG) { "start(): CDM not supported or not needed on this API level" }
            return
        }
        log(TAG) { "start()" }
        val candidateFlow = combine(
            flow { emitAll(deviceDatabase.devices.getAllDevices()) },
            devicesSettings.isEnabled.flow,
        ) { configs, monitoringEnabled ->
            configs
                .filter { it.address != FakeSpeakerDevice.ADDRESS }
                .map { CompanionCandidate(address = it.address, observe = monitoringEnabled && it.isEnabled) }
        }.distinctUntilChanged()

        combine(candidateFlow, refreshRequests.onStart { emit(Unit) }) { current, _ -> current }
            .onEach { sync(it) }
            .flowOn(dispatcherProvider.IO)
            .retryWhen { cause, attempt ->
                if (cause !is Exception) return@retryWhen false
                log(TAG, ERROR) { "companionSync failed (attempt $attempt): ${cause.asLog()}" }
                delay(1000L * (1L shl attempt.coerceAtMost(5).toInt()))
                true
            }
            .setupCommonEventHandlers(TAG) { "companionSync" }
            .launchIn(appScope)
    }

    private suspend fun sync(current: List<CompanionCandidate>) = syncLock.withLock {
        val read = try {
            gateway.associations()
        } catch (e: Exception) {
            log(TAG, ERROR) { "Reading associations failed: ${e.asLog()}" }
            null
        }
        if (read == null) {
            // Without a fresh read nothing can be judged: no removals, states stay as they are. Before the
            // first good read there is no state at all, so the pipeline's retry takes over.
            if (!_isSynced.value) throw IllegalStateException("Initial association read failed")
            return@withLock
        }
        associationsState.value = read

        val plan = planCompanionSync(current, read)
        val removed = apply(plan, read)
        val remaining = if (removed.isEmpty()) read else read.filterNot { it.id in removed }
        associationsState.value = remaining
        _linkStates.value = linkStatesFor(current, remaining, observeFailed.value)
        lastCandidates = current
        _isSynced.value = true
        pruneDismissals(current, _linkStates.value)
    }

    /** Hides the optional link prompt of [address] on the dashboard until it gets linked or its device is removed. */
    suspend fun dismissLinkPrompt(address: DeviceAddr) {
        log(TAG) { "dismissLinkPrompt($address)" }
        devicesSettings.companionLinkDismissed.update { it + address }
    }

    private suspend fun pruneDismissals(
        candidates: List<CompanionCandidate>,
        states: Map<DeviceAddr, CompanionLinkState>,
    ) {
        try {
            val dismissed = devicesSettings.companionLinkDismissed.value()
            val stale = staleDismissals(dismissed, candidates, states)
            if (stale.isEmpty()) return
            log(TAG) { "Clearing link prompt dismissals of $stale" }
            devicesSettings.companionLinkDismissed.update { it - stale }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            log(TAG, WARN) { "Clearing link prompt dismissals failed: ${e.asLog()}" }
        }
    }

    /** Returns the ids that were disassociated. */
    private fun apply(plan: CompanionSyncPlan, associations: List<CompanionAssociation>): Set<Int> {
        val byId = associations.associateBy { it.id }
        val removed = mutableSetOf<Int>()
        val failed = observeFailed.value.toMutableSet()
        plan.remove.forEach { id ->
            log(TAG, INFO) { "Removing association $id, no managed device uses its address anymore" }
            try {
                gateway.stopObserving(byId.getValue(id))
                observing[id] = false
            } catch (e: Exception) {
                log(TAG, WARN) { "stopObserving($id) failed: ${e.asLog()}" }
            }
            try {
                gateway.disassociate(id)
                observing.remove(id)
                failed.remove(id)
                removed.add(id)
            } catch (e: Exception) {
                log(TAG, ERROR) { "disassociate($id) failed: ${e.asLog()}" }
            }
        }
        plan.observe.filter { observing[it] != true || it in failed }.forEach { id ->
            try {
                gateway.startObserving(byId.getValue(id))
                observing[id] = true
                failed.remove(id)
                log(TAG, INFO) { "Observing presence of association $id" }
            } catch (e: Exception) {
                observing.remove(id)
                failed.add(id)
                log(TAG, ERROR) { "startObserving($id) failed: ${e.asLog()}" }
            }
        }
        plan.unobserve.filter { observing[it] != false }.forEach { id ->
            try {
                gateway.stopObserving(byId.getValue(id))
                observing[id] = false
                failed.remove(id)
                log(TAG, INFO) { "Stopped observing association $id, its device is not monitored" }
            } catch (e: Exception) {
                log(TAG, WARN) { "stopObserving($id) failed: ${e.asLog()}" }
            }
        }
        observeFailed.value = failed
        return removed
    }

    /** Removes every association of [address]; false if one of them couldn't be read or removed. */
    suspend fun unlink(address: DeviceAddr): Boolean {
        if (!isSupported) return false
        log(TAG, INFO) { "unlink($address)" }
        val removedAll = withContext(dispatcherProvider.IO) {
            syncLock.withLock {
                val fresh = try {
                    gateway.associations()
                } catch (e: Exception) {
                    log(TAG, ERROR) { "unlink($address): reading associations failed: ${e.asLog()}" }
                    return@withLock false
                }
                val matching = fresh.filter { it.address.equals(address, ignoreCase = true) }
                val candidates = lastCandidates
                val isMonitored = candidates
                    ?.firstOrNull { it.address.equals(address, ignoreCase = true) }
                    ?.observe == true
                var removedAll = true
                val removed = mutableSetOf<Int>()
                val failed = observeFailed.value.toMutableSet()
                matching.forEach { association ->
                    try {
                        gateway.stopObserving(association)
                        observing[association.id] = false
                    } catch (e: Exception) {
                        log(TAG, WARN) { "stopObserving(${association.id}) failed: ${e.asLog()}" }
                    }
                    try {
                        gateway.disassociate(association.id)
                        observing.remove(association.id)
                        failed.remove(association.id)
                        removed.add(association.id)
                        log(TAG, INFO) { "Unlinked association ${association.id}" }
                    } catch (e: Exception) {
                        removedAll = false
                        log(TAG, ERROR) { "disassociate(${association.id}) failed: ${e.asLog()}" }
                        if (isMonitored) reobserve(association, failed)
                    }
                }
                observeFailed.value = failed
                // The follow-up refresh can fail to read, which would leave the removed link on screen.
                if (candidates != null) {
                    val remaining = fresh.filterNot { it.id in removed }
                    associationsState.value = remaining
                    _linkStates.value = linkStatesFor(candidates, remaining, failed)
                }
                removedAll
            }
        }
        refresh()
        return removedAll
    }

    /** An association that stays after a failed unlink goes back to being observed. */
    private fun reobserve(association: CompanionAssociation, failed: MutableSet<Int>) {
        try {
            gateway.startObserving(association)
            observing[association.id] = true
            failed.remove(association.id)
            log(TAG, INFO) { "Observing presence of association ${association.id} again" }
        } catch (e: Exception) {
            failed.add(association.id)
            log(TAG, ERROR) { "startObserving(${association.id}) failed: ${e.asLog()}" }
        }
    }

    private val requestIds = AtomicLong()

    /** The request holding the consent flow, from asking CDM until the user answered; 0 when none. */
    private val activeLink = AtomicLong(0)

    /**
     * Asks the system for an association with the device at [address]. One request at a time across all
     * screens, until [finishLink] or a terminal CDM callback; later failures arrive through [linkFailures].
     */
    suspend fun link(address: DeviceAddr): LinkRequest {
        val requestId = requestIds.incrementAndGet()
        if (!activeLink.compareAndSet(0, requestId)) {
            log(TAG) { "link($address): a request is already pending" }
            return LinkRequest.Busy
        }
        var handedOut = false
        return try {
            val sender = withTimeoutOrNull(LINK_TIMEOUT) { requestAssociation(address, requestId) }
            if (sender != null) {
                handedOut = true
                appScope.launch {
                    delay(LINK_COMPLETION_TIMEOUT)
                    if (activeLink.compareAndSet(requestId, 0)) {
                        log(TAG, WARN) { "link($address): no answer within $LINK_COMPLETION_TIMEOUT, releasing" }
                    }
                }
                LinkRequest.Consent(requestId, sender)
            } else {
                log(TAG, WARN) { "link($address): no consent screen within $LINK_TIMEOUT" }
                LinkRequest.Failed
            }
        } catch (e: CompanionAssociationException) {
            if (e.cancelled) LinkRequest.Cancelled else LinkRequest.Failed
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            log(TAG, ERROR) { "link($address) failed: ${e.asLog()}" }
            LinkRequest.Failed
        } finally {
            if (!handedOut) activeLink.compareAndSet(requestId, 0)
        }
    }

    /** The consent screen of [requestId] returned. */
    fun finishLink(requestId: Long) {
        activeLink.compareAndSet(requestId, 0)
        refresh()
    }

    private suspend fun requestAssociation(address: DeviceAddr, requestId: Long): IntentSender {
        check(isSupported) { "CompanionDeviceManager not supported" }
        log(TAG) { "requestAssociation($address, request=$requestId)" }
        return suspendCancellableCoroutine { cont ->
            var delivered = false
            gateway.associate(address, object : CompanionDeviceGateway.Callback {
                override fun onPending(intentSender: IntentSender) {
                    if (!cont.isActive) return
                    delivered = true
                    cont.resume(intentSender)
                }

                override fun onCreated(associationId: Int) {
                    log(TAG, INFO) { "Association created: id=$associationId" }
                    finishLink(requestId)
                }

                override fun onFailure(cancelled: Boolean, reason: String?) {
                    log(TAG, WARN) { "Association request failed (cancelled=$cancelled): $reason" }
                    when {
                        cont.isActive -> cont.resumeWithException(CompanionAssociationException(reason, cancelled))
                        // Late callbacks of a request that timed out or was abandoned have no audience.
                        delivered -> {
                            finishLink(requestId)
                            if (!cancelled) _linkFailures.tryEmit(LinkFailure(requestId, reason))
                        }
                    }
                }
            })
        }
    }

    companion object {
        private val TAG = logTag("Monitor", "Companion", "AudioAccess")

        /** The consent screen waits for CDM to find the device, which can take a while. */
        private val LINK_TIMEOUT = 60.seconds

        /** Releases a request whose consent screen never reported back, e.g. after the host went away. */
        private val LINK_COMPLETION_TIMEOUT = 5.minutes

        private val PRESENCE_SETTLE_DELAY = 5.seconds
    }
}

enum class CompanionLinkState {
    UNLINKED,
    LINKED,

    /** Associated, but the system refused to observe its presence, so no binding and no audio control. */
    OBSERVE_FAILED,
}

val CompanionLinkState?.needsLink: Boolean
    get() = this == CompanionLinkState.UNLINKED || this == CompanionLinkState.OBSERVE_FAILED

data class LinkFailure(
    val requestId: Long,
    val reason: String?,
)

sealed interface LinkRequest {
    data class Consent(val requestId: Long, val intentSender: IntentSender) : LinkRequest
    data object Busy : LinkRequest
    data object Cancelled : LinkRequest
    data object Failed : LinkRequest
}

class CompanionAssociationException(
    reason: String?,
    val cancelled: Boolean = false,
) : Exception("Companion association failed: $reason")

/** A managed Bluetooth device; [observe] while monitoring and the device itself are enabled. */
data class CompanionCandidate(
    val address: DeviceAddr,
    val observe: Boolean,
)

data class CompanionSyncPlan(
    val observe: Set<Int>,
    val unobserve: Set<Int>,
    val remove: Set<Int>,
)

/**
 * An association is kept while its address is a managed device and observed only while that device
 * is monitored. An address that is no longer managed loses its association; the device table has no
 * fallback default, so an empty table means the user removed every device.
 */
internal fun planCompanionSync(
    candidates: List<CompanionCandidate>,
    associations: List<CompanionAssociation>,
): CompanionSyncPlan {
    val observe = mutableSetOf<Int>()
    val unobserve = mutableSetOf<Int>()
    val remove = mutableSetOf<Int>()
    associations.forEach { association ->
        val candidate = candidates.firstOrNull { it.address.equals(association.address, ignoreCase = true) }
        when {
            candidate == null -> remove.add(association.id)
            candidate.observe -> observe.add(association.id)
            else -> unobserve.add(association.id)
        }
    }
    return CompanionSyncPlan(observe = observe, unobserve = unobserve, remove = remove)
}

/** A dismissal ends once its device is linked, so a later unlink prompts again, or no longer managed. */
internal fun staleDismissals(
    dismissed: Set<DeviceAddr>,
    candidates: List<CompanionCandidate>,
    states: Map<DeviceAddr, CompanionLinkState>,
): Set<DeviceAddr> {
    val managed = candidates.map { it.address }.toSet()
    return dismissed.filter { it !in managed || states[it] == CompanionLinkState.LINKED }.toSet()
}

internal fun linkStatesFor(
    candidates: List<CompanionCandidate>,
    associations: List<CompanionAssociation>,
    observeFailed: Set<Int>,
): Map<DeviceAddr, CompanionLinkState> = candidates.associate { candidate ->
    val matching = associations.filter { it.address.equals(candidate.address, ignoreCase = true) }
    val state = when {
        matching.isEmpty() -> CompanionLinkState.UNLINKED
        candidate.observe && matching.all { it.id in observeFailed } -> CompanionLinkState.OBSERVE_FAILED
        else -> CompanionLinkState.LINKED
    }
    candidate.address to state
}
