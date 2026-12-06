package com.spincyclecast.shared.link

import com.spincyclecast.shared.HubMessage
import com.spincyclecast.shared.LinkJson
import com.spincyclecast.shared.TvMessage
import io.ktor.websocket.Frame
import io.ktor.websocket.WebSocketSession
import io.ktor.websocket.readText

/** Sends [message] as one JSON text frame. */
internal suspend fun WebSocketSession.sendMessage(message: HubMessage) = send(Frame.Text(LinkJson.encode(message)))

/** Sends [message] as one JSON text frame. */
internal suspend fun WebSocketSession.sendMessage(message: TvMessage) = send(Frame.Text(LinkJson.encode(message)))

/** The Ride Hub's message in this frame; null for anything this version doesn't know. */
internal fun Frame.hubMessage(): HubMessage? = (this as? Frame.Text)?.let { LinkJson.decodeHub(it.readText()) }

/** The TV Companion's message in this frame; null for anything this version doesn't know. */
internal fun Frame.tvMessage(): TvMessage? = (this as? Frame.Text)?.let { LinkJson.decodeTv(it.readText()) }
