package com.spincyclecast.hub.telemetry

import com.spincyclecast.hub.settings.RememberedBike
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
import kotlin.time.Duration.Companion.seconds

/** Where the bike's connection stands, for the wizard, settings and the ride. */
sealed interface BikeStatus {
    /** Whether a ride on the real source can start: only with the bike connected. */
    val readyToRide: Boolean get() = this is Connected

    /** Whether the rider must act before the bike can connect. */
    val needsRider: Boolean get() = this is PermissionNeeded || this is BluetoothOff || this is ProprietaryOnly

    /** Nobody needs the bike right now, so the Ride Hub isn't connected to it. */
    data object Idle : BikeStatus

    /** The rider hasn't allowed the Ride Hub to use Bluetooth. */
    data object PermissionNeeded : BikeStatus

    data object BluetoothOff : BikeStatus

    /** First use, or after "forget device": scanning for a bike named `ICSE`. */
    data object Searching : BikeStatus

    /** Connecting to the remembered bike, or reconnecting after the link drops. */
    data class Connecting(val bike: RememberedBike) : BikeStatus

    /** Connected with FTMS, Indoor Bike Data arriving. */
    data class Connected(val bike: RememberedBike) : BikeStatus

    /**
     * Connected to `ICSE`, but the bike offers no FTMS: the rider must
     * power-cycle it and check the console's Auto Connect HR is off.
     */
    data class ProprietaryOnly(val bike: RememberedBike) : BikeStatus
}

/**
 * The Ride Hub's one connection to the bike, kept up while anything needs it
 * (the wizard on screen, a ride recording) and dropped a few seconds after
 * nothing does. The first time, it scans for `ICSE` and remembers the bike;
 * from then on it connects to the remembered bike, and reconnects on its own
 * whenever the link drops. Forgetting the bike in the rider's settings starts
 * a fresh scan.
 */
class BikeConnection(
    private val radio: BikeRadio,
    private val settings: RiderSettings,
    private val clock: MonotonicClock,
    scope: CoroutineScope,
) {
    private val _status = MutableStateFlow<BikeStatus>(BikeStatus.Idle)

    /** Where the connection stands; [BikeStatus.Idle] unless something is keeping it up. */
    val status: StateFlow<BikeStatus> = _status.asStateFlow()

    private val _readings = MutableSharedFlow<BikeReading>(
        extraBufferCapacity = READING_BUFFER,
        onBufferOverflow = BufferOverflow.DROP_OLDEST,
    )

    /** Each Indoor Bike Data frame as a reading, stamped when it arrived. */
    val readings: SharedFlow<BikeReading> = _readings.asSharedFlow()

    private val holdCount = MutableStateFlow(0)

    init {
        scope.launch { runWhileKept() }
    }

    /** Keeps the bike connected until cancelled. */
    suspend fun keepConnected(): Nothing {
        holdCount.update { it + 1 }
        try {
            awaitCancellation()
        } finally {
            holdCount.update { it - 1 }
        }
    }

    /** The connection's status, keeping the bike connected while collected. */
    fun watch(): Flow<BikeStatus> = channelFlow {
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
                    settings.rememberedBike.distinctUntilChanged().collectLatest { bike ->
                        if (bike == null) findBike() else stayConnected(bike)
                    }
                } else {
                    _status.value = BikeStatus.Idle
                }
            }
    }

    /**
     * Scans until a bike named `ICSE` is heard, and remembers it. A scan that
     * fails or ends without hearing it (Bluetooth switched off mid-scan) is
     * tried again after a pause, as a dropped link is.
     */
    private suspend fun findBike() {
        while (true) {
            awaitRadio()
            _status.value = BikeStatus.Searching
            val found = radio.scan(BIKE_ADVERTISED_NAME)
                .catch { }
                .firstOrNull { it.name == BIKE_ADVERTISED_NAME }
            if (found != null) {
                settings.setRememberedBike(RememberedBike(found.address, found.name))
                return
            }
            delay(RECONNECT_AFTER)
        }
    }

    /** Connects to [bike] and reconnects whenever the link drops, until cancelled. */
    private suspend fun stayConnected(bike: RememberedBike): Nothing {
        while (true) {
            awaitRadio()
            _status.value = BikeStatus.Connecting(bike)
            // A link that fails, as one that drops, is tried again after a pause.
            radio.connect(bike.address).catch { }.collect { event ->
                when (event) {
                    is BikeLinkEvent.Connected ->
                        _status.value =
                            if (event.servesFtms) BikeStatus.Connected(bike) else BikeStatus.ProprietaryOnly(bike)
                    is BikeLinkEvent.IndoorBikeDataFrame -> parseIndoorBikeData(event.frame)?.let { data ->
                        _readings.emit(BikeReading(clock.now(), data.watts, data.cadenceRpm, data.resistance))
                    }
                }
            }
            _status.value = BikeStatus.Connecting(bike)
            delay(RECONNECT_AFTER)
        }
    }

    /** Waits until the rider has allowed Bluetooth and it is on, saying which is missing. */
    private suspend fun awaitRadio() {
        while (true) {
            _status.value = when (radio.readiness()) {
                RadioReadiness.Ready -> return
                RadioReadiness.PermissionNeeded -> BikeStatus.PermissionNeeded
                RadioReadiness.BluetoothOff -> BikeStatus.BluetoothOff
            }
            delay(RADIO_CHECK_INTERVAL)
        }
    }

    private companion object {
        val LINGER = 5.seconds
        val RECONNECT_AFTER = 2.seconds
        val RADIO_CHECK_INTERVAL = 1.seconds
        const val READING_BUFFER = 16
    }
}
