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
     * A ride has started: the TV Companion shows the Telemetry Overlay and
     * opens [playlistId], the YouTube playlist holding the ride's Ride Queue,
     * unless it is already playing it. Sent again to a TV Companion that
     * joins late.
     */
    @Serializable
    @SerialName("rideStarted")
    data class RideStarted(
        /** Null while the playlist is still being written, or when no Ride Queue was built. */
        val playlistId: String? = null,
    ) : HubMessage

    /**
     * The ride's playlist, written after the ride started: the TV Companion
     * opens it unless it is already playing it.
     */
    @Serializable
    @SerialName("openPlaylist")
    data class OpenPlaylist(val playlistId: String) : HubMessage

    /**
     * Exactly what the Telemetry Overlay shows this second, computed on the
     * Ride Hub, sent once a second during the ride. The TV Companion runs no
     * ride logic of its own, so it never disagrees with the Ride Screen.
     */
    @Serializable
    @SerialName("overlayFrame")
    data class OverlayFrame(
        /** Live watts; null when the bike has no fresh value. */
        val watts: Int?,
    ) : HubMessage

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
    data class Status(val playlist: PlaylistStatus) : TvMessage
}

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
