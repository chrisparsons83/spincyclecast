package com.spincyclecast.shared

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json

/** What the Ride Hub sends the TV Companion. */
@Serializable
sealed interface HubMessage {
    /**
     * The first message on every connection; the TV Companion answers with its
     * own. Its shape never changes, so apps on different versions can still
     * tell each other theirs.
     */
    @Serializable
    @SerialName("hello")
    data class Hello(val protocolVersion: Int) : HubMessage

    /**
     * The whole state of the ride, sent as the first message of every
     * connection, so a TV Companion that is found mid-ride, or that the link
     * to dropped and came back, picks up exactly where the ride is: the
     * Telemetry Overlay shows where [overlay] says, from [frame], and
     * [playlistId], the YouTube playlist holding the ride's Ride Queue, is
     * opened unless it is already playing. The seconds missed in between are
     * not replayed.
     */
    @Serializable
    @SerialName("stateSync")
    data class StateSync(
        /** Null while the playlist is still being written, or when no Ride Queue was built. */
        val playlistId: String? = null,
        /** The Workout's steps, for the Watts Guide; none for a Free Ride. */
        val steps: List<OverlayStep> = emptyList(),
        val overlay: OverlayPlacement = OverlayPlacement(),
        /** What the overlay shows at this moment, paused state included. */
        val frame: OverlayFrame = OverlayFrame(),
    ) : HubMessage

    /** The rider moved, showed or hid the Telemetry Overlay from the Ride Screen. */
    @Serializable
    @SerialName("placeOverlay")
    data class PlaceOverlay(val overlay: OverlayPlacement) : HubMessage

    /**
     * The ride's playlist, written after the ride started: the TV Companion
     * opens it unless it is already playing it.
     */
    @Serializable
    @SerialName("openPlaylist")
    data class OpenPlaylist(val playlistId: String) : HubMessage

    /**
     * Exactly what the Telemetry Overlay shows at one moment of a ride,
     * computed on the Ride Hub and sent on every second of the ride clock and
     * at once when the ride pauses or resumes or a Signal Lost changes. While
     * paused it is still sent about once a second. The TV Companion runs no
     * ride logic of its own, so it never disagrees with the Ride Screen.
     */
    @Serializable
    @SerialName("overlayFrame")
    data class OverlayFrame(
        /** Watts averaged over the last 3 s; null when the bike has no fresh value. */
        val watts: Int? = null,
        /**
         * [watts] against the step's band; null without a band or watts, and
         * where it would be under or over in a step's first 10 seconds.
         */
        val wattsFit: Fit? = null,
        /**
         * What [watts] was at each of the last 30 seconds of the ride clock,
         * oldest first and ending in [watts] itself: fewer at the start of a
         * ride, and null for a second without a value.
         */
        val recentWatts: List<Int?> = emptyList(),
        /** The step being ridden; null for a Free Ride and once the Workout's steps are done. */
        val step: CurrentStep? = null,
        /** The step after it; null in the last step and when [step] is. */
        val nextStep: NextStep? = null,
        /** The knob (resistance) the bike reports. */
        val knob: Int? = null,
        /** The knob that holds this step's band, once the rider's Samples support one; never in a matched step. */
        val knobHint: Int? = null,
        /** Whether the knob needs turning: under or over when the watts are out of band on the knob's side of the hint. */
        val knobFit: Fit? = null,
        val cadenceRpm: Int? = null,
        /**
         * The step's Cadence Band: a matched step's at the knob now, null when
         * there is none, and any other step's fixed one. Null with no [step].
         */
        val cadenceBand: RpmBand? = null,
        /**
         * [cadenceRpm] against [cadenceBand]. A matched step says under or over
         * only where the cadence would be cued, and a warm-up or cool-down is in
         * band whenever the watts are. Null without a band or cadence, and where
         * it would be under or over in a step's first 10 seconds.
         */
        val cadenceFit: Fit? = null,
        val heartRateBpm: Int? = null,
        /** [heartRateBpm] against the Endurance HR band, on Endurance rides only. */
        val heartRateFit: Fit? = null,
        /**
         * The heart rate at each of the last 30 seconds of the ride clock,
         * oldest first: fewer at the start of a ride, and null for a second
         * without a value.
         */
        val recentHeartRates: List<Int?> = emptyList(),
        /** The Endurance HR band of an Endurance ride; null on any other ride. */
        val enduranceHrBand: BpmBand? = null,
        /** Kilocalories so far, as the summary works them out. */
        val kcal: Int = 0,
        val elapsedSeconds: Int = 0,
        /** Seconds left in the Workout; null for a Free Ride, which has no planned length. */
        val remainingSeconds: Int? = null,
        /** The ride clock is stopped, by the rider or by the bike's Signal Lost. */
        val paused: Boolean = false,
        /** The bike is Signal Lost: its watts, knob and cadence show no value, the watts and cadence with a red mark. */
        val bikeLost: Boolean = false,
        /** The HR Strap is Signal Lost: its heart rate shows no value with a red mark. */
        val heartRateLost: Boolean = false,
        /**
         * What the Ride Screen's Signal Lost bar says, worded on the Ride Hub; the TV shows it
         * as a banner even with the overlay hidden. Null when every signal is fine.
         */
        val banner: String? = null,
    ) : HubMessage

    /** The rider pressed Skip video: YouTube's TV app moves on to the next video in the playlist. */
    @Serializable
    @SerialName("skipVideo")
    data object SkipVideo : HubMessage

    /** The ride paused: the video pauses with it. */
    @Serializable
    @SerialName("pauseVideo")
    data object PauseVideo : HubMessage

    /** The ride resumed: the video plays on from where it paused. */
    @Serializable
    @SerialName("resumeVideo")
    data object ResumeVideo : HubMessage

    /** The ride has ended: the TV Companion hides the Telemetry Overlay. */
    @Serializable
    @SerialName("rideEnded")
    data object RideEnded : HubMessage
}

/** What the TV Companion sends the Ride Hub. */
@Serializable
sealed interface TvMessage {
    /** The answer to the Ride Hub's Hello. */
    @Serializable
    @SerialName("hello")
    data class Hello(val protocolVersion: Int) : TvMessage

    /**
     * What the TV shows, sent on every change. The Ride Hub treats it as the
     * truth about the TV.
     */
    @Serializable
    @SerialName("status")
    data class Status(val playlist: PlaylistStatus, val overlay: OverlayStatus) : TvMessage

    /**
     * What YouTube's TV app is playing during a ride, sent on every video
     * change and every ~10 s, for Watch Progress. YouTube's media session
     * carries no video ID, so the Ride Hub matches [title] and [channel] to
     * the Ride Queue. A live stream reports its DVR window as [durationSeconds].
     */
    @Serializable
    @SerialName("nowPlaying")
    data class NowPlaying(val title: String, val channel: String, val positionSeconds: Int, val durationSeconds: Int) : TvMessage
}

/** Where the Ride Hub wants the Telemetry Overlay: docked to [side], and shown or hidden. */
@Serializable
data class OverlayPlacement(val side: OverlaySide = OverlaySide.Right, val visible: Boolean = true)

/**
 * What the TV shows of the Telemetry Overlay: docked to [side], and [visible]
 * only while a ride asks for it and the overlay permission is granted.
 */
@Serializable
data class OverlayStatus(val permissionGranted: Boolean, val side: OverlaySide, val visible: Boolean)

/** A target, in whole watts. */
@Serializable
data class WattRange(val low: Int, val high: Int)

/** A Cadence Band, in whole rpm. */
@Serializable
data class RpmBand(val low: Int, val high: Int)

/** How many of the ride clock's last seconds an Overlay Frame carries and the Telemetry Overlay's charts show. */
const val RECENT_SECONDS: Int = 30

/** An Endurance HR band, in whole beats per minute. */
@Serializable
data class BpmBand(val low: Int, val high: Int)

/** Where a number sits against its target. */
enum class Fit { Under, In, Over }

/**
 * One of the Workout's steps on the Watts Guide: a block from [startSecond] to
 * [endSecond] (exclusive) of the ride clock, across its watt band.
 */
@Serializable
data class OverlayStep(val startSecond: Int, val endSecond: Int, val watts: WattRange)

/** The step being ridden: [name] as the rider reads it, numbered ("Interval 3/6"). */
@Serializable
data class CurrentStep(val name: String, val secondsLeft: Int)

/** The step after the one being ridden, its [name] without a number ("Recovery"). */
@Serializable
data class NextStep(val name: String, val watts: WattRange, val lengthSeconds: Int)

/** Whether the ride's playlist is playing in YouTube's TV app. */
enum class PlaylistStatus {
    /** No playlist to open: no Ride Queue was built, or it isn't written yet. */
    None,

    /** YouTube's TV app was asked to play it. */
    Opened,

    /** YouTube's TV app couldn't be opened on it. */
    Failed,
}

/** The JSON both ends write and read. */
internal object LinkJson {
    private val json = Json {
        classDiscriminator = "type"
        ignoreUnknownKeys = true
    }

    fun encode(message: HubMessage): String = json.encodeToString(HubMessage.serializer(), message)

    fun encode(message: TvMessage): String = json.encodeToString(TvMessage.serializer(), message)

    /** Null for text that is not a message this version knows. */
    fun decodeHub(text: String): HubMessage? = decodeOrNull { json.decodeFromString(HubMessage.serializer(), text) }

    /** Null for text that is not a message this version knows. */
    fun decodeTv(text: String): TvMessage? = decodeOrNull { json.decodeFromString(TvMessage.serializer(), text) }

    private inline fun <T> decodeOrNull(decode: () -> T): T? = try {
        decode()
    } catch (_: SerializationException) {
        null
    } catch (_: IllegalArgumentException) {
        null
    }
}
