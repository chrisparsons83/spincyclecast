package com.spincyclecast.hub.telemetry

import com.spincyclecast.hub.settings.RememberedStrap
import com.spincyclecast.hub.settings.RiderSettings
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.transformLatest
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.time.Duration.Companion.seconds

/** Where the HR Strap's connection stands, for the wizard, settings and the ride. */
sealed interface StrapStatus {
    /** Whether heart rate can arrive now. */
    val isConnected: Boolean get() = this is Connected

    /** Nobody needs the strap right now, so the Ride Hub isn't connected to it. */
    data object Idle : StrapStatus

    /** The rider hasn't allowed the Ride Hub to use Bluetooth. */
    data object PermissionNeeded : StrapStatus

    data object BluetoothOff : StrapStatus

    /** First use, or after "forget device": scanning for a device with the Heart Rate service. */
    data object Searching : StrapStatus

    /** Connecting to the remembered strap, or reconnecting after the link drops. */
    data class Connecting(val strap: RememberedStrap) : StrapStatus

    /** A listen didn't hear the remembered strap and the try after it failed; the retries carry on. */
    data class NotFound(val strap: RememberedStrap) : StrapStatus

    /** Connected with Heart Rate Measurement notifications on; [batteryPercent] is null until the strap reports it. */
    data class Connected(val strap: RememberedStrap, val batteryPercent: Int?) : StrapStatus
}

/**
 * The Ride Hub's one connection to the HR Strap, kept up while anything needs
 * it and dropped a few seconds after nothing does, as [BikeConnection] is.
 * The first time, it scans for a device with the Heart Rate service and
 * remembers it; from then on it listens for the remembered strap and connects
 * to it, and reconnects on its own whenever the link drops. The strap is
 * optional: a strap that is never found or never connects holds nothing up,
 * and the search simply carries on.
 */
class StrapConnection(
    private val radio: StrapRadio,
    private val settings: RiderSettings,
    private val clock: MonotonicClock,
    scope: CoroutineScope,
) {
    private val _status = MutableStateFlow<StrapStatus>(StrapStatus.Idle)

    /** Where the connection stands; [StrapStatus.Idle] unless something is keeping it up. */
    val status: StateFlow<StrapStatus> = _status.asStateFlow()

    private val _readings = MutableSharedFlow<HrReading>(
        extraBufferCapacity = READING_BUFFER,
        onBufferOverflow = BufferOverflow.DROP_OLDEST,
    )

    /**
     * Each heart rate as a reading, stamped when it arrived. A notification
     * with no heart rate in it (the strap isn't being worn) is no reading.
     */
    val readings: SharedFlow<HrReading> = _readings.asSharedFlow()

    private val holdCount = MutableStateFlow(0)

    init {
        scope.launch { runWhileKept() }
    }

    /** Keeps the strap connected until cancelled. */
    suspend fun keepConnected(): Nothing {
        holdCount.update { it + 1 }
        try {
            awaitCancellation()
        } finally {
            holdCount.update { it - 1 }
        }
    }

    /** The connection's status, keeping the strap connected while collected. */
    fun watch(): Flow<StrapStatus> = channelFlow {
        launch { keepConnected() }
        status.collect { send(it) }
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    private suspend fun runWhileKept() {
        holdCount
            .map { it > 0 }
            .distinctUntilChanged()
            // Linger, so moving from the wizard to the ride doesn't drop the link.
            .transformLatest { kept ->
                if (!kept) delay(LINGER)
                emit(kept)
            }
            .distinctUntilChanged()
            .collectLatest { kept ->
                if (kept) {
                    settings.rememberedStrap.distinctUntilChanged().collectLatest { strap ->
                        if (strap == null) findStrap() else stayConnected(strap)
                    }
                } else {
                    _status.value = StrapStatus.Idle
                }
            }
    }

    /**
     * Scans until a device with the Heart Rate service is heard, and remembers
     * it. A scan that fails or ends without hearing one is tried again after a
     * pause.
     */
    private suspend fun findStrap() {
        while (true) {
            awaitRadio()
            _status.value = StrapStatus.Searching
            val found = radio.scan().catch { }.firstOrNull()
            if (found != null) {
                settings.setRememberedStrap(RememberedStrap(found.address, found.name))
                return
            }
            delay(RECONNECT_AFTER)
        }
    }

    /**
     * Scans until [strap] is heard, for up to [LISTEN_FOR], and says whether it
     * was. The strap's address is a random one, which the platform connects to
     * only once a scan has taught it so (ADR 0004).
     */
    private suspend fun listenFor(strap: RememberedStrap): Boolean = withTimeoutOrNull(LISTEN_FOR) {
        radio.scan().catch { }.firstOrNull { it.address == strap.address }
    } != null

    /** Connects to [strap] and reconnects whenever the link drops, until cancelled. */
    private suspend fun stayConnected(strap: RememberedStrap): Nothing {
        // Set when a listen and the try after it have both failed; only connecting clears it,
        // so the status doesn't flicker back to Connecting on each retry.
        var missing = false
        fun notConnected() = if (missing) StrapStatus.NotFound(strap) else StrapStatus.Connecting(strap)
        while (true) {
            awaitRadio()
            _status.value = notConnected()
            // Heard or not, it is tried: a strap connected to another app may not advertise.
            val listenedAt = clock.now()
            val heard = listenFor(strap)
            // Bluetooth can be turned off during a listen; wait for it and listen afresh.
            if (radio.readiness() != RadioReadiness.Ready) continue
            var connected = false
            // A link that fails, as one that drops, is tried again after a pause.
            radio.connect(strap.address).catch { }.collect { event ->
                when (event) {
                    StrapLinkEvent.Connected -> {
                        connected = true
                        missing = false
                        _status.value = StrapStatus.Connected(strap, batteryPercent = null)
                    }
                    is StrapLinkEvent.BatteryLevel ->
                        _status.update { if (it is StrapStatus.Connected) it.copy(batteryPercent = event.percent) else it }
                    is StrapLinkEvent.HeartRateMeasurementFrame ->
                        parseHeartRateMeasurement(event.frame)?.let { _readings.emit(HrReading(clock.now(), it)) }
                }
            }
            if (!heard && !connected) missing = true
            _status.value = notConnected()
            delay(maxOf(RECONNECT_AFTER, listenedAt + LISTEN_EVERY - clock.now()))
        }
    }

    /** Waits until the rider has allowed Bluetooth and it is on, saying which is missing. */
    private suspend fun awaitRadio() {
        while (true) {
            _status.value = when (radio.readiness()) {
                RadioReadiness.Ready -> return
                RadioReadiness.PermissionNeeded -> StrapStatus.PermissionNeeded
                RadioReadiness.BluetoothOff -> StrapStatus.BluetoothOff
            }
            delay(RADIO_CHECK_INTERVAL)
        }
    }

    private companion object {
        val LINGER = 5.seconds
        val RECONNECT_AFTER = 2.seconds
        val LISTEN_FOR = 10.seconds

        // Android ignores an app that starts more than five scans in thirty seconds.
        val LISTEN_EVERY = 7.seconds
        val RADIO_CHECK_INTERVAL = 1.seconds
        const val READING_BUFFER = 16
    }
}
