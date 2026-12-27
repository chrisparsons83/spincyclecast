package com.spincyclecast.hub.tv

import com.spincyclecast.shared.HubMessage
import com.spincyclecast.shared.TvMessage
import com.spincyclecast.shared.link.Handshake
import com.spincyclecast.shared.link.LinkClient
import com.spincyclecast.shared.link.LinkSession
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow

/** One open link to the TV Companion, as [TvLink] uses it. */
internal interface TvLinkConnection {
    /** The TV Companion's latest status; null until it has sent one on this link. */
    val status: StateFlow<TvMessage.Status?>

    /** What YouTube's TV app is playing on this link. */
    val nowPlaying: SharedFlow<TvMessage.NowPlaying>

    suspend fun send(message: HubMessage)

    suspend fun awaitClosed()

    suspend fun close()
}

/** How a connection attempt to the TV Companion went. */
internal sealed interface TvLinkHandshake {
    class Connected(val connection: TvLinkConnection) : TvLinkHandshake

    data class Mismatch(val tvProtocolVersion: Int) : TvLinkHandshake
}

/** Opens a link to a TV Companion; the real one is [linkClientConnector]. */
internal fun interface TvLinkConnector {
    suspend fun connect(host: String, port: Int): TvLinkHandshake
}

/** Connects to the TV Companion over the real link. */
internal fun linkClientConnector(client: LinkClient): TvLinkConnector = TvLinkConnector { host, port ->
    when (val handshake = client.connect(host, port)) {
        is Handshake.Mismatch -> TvLinkHandshake.Mismatch(handshake.tvProtocolVersion)
        is Handshake.Connected -> TvLinkHandshake.Connected(LinkSessionConnection(handshake.session))
    }
}

private class LinkSessionConnection(private val session: LinkSession) : TvLinkConnection {
    override val status: StateFlow<TvMessage.Status?> get() = session.status

    override val nowPlaying: SharedFlow<TvMessage.NowPlaying> get() = session.nowPlaying

    override suspend fun send(message: HubMessage) = session.send(message)

    override suspend fun awaitClosed() = session.awaitClosed()

    override suspend fun close() = session.close()
}
