package com.spincyclecast.hub.tv

import com.spincyclecast.hub.ride.RideInProgress
import com.spincyclecast.shared.HubMessage

/** What the Telemetry Overlay shows for [ride] this second, worked out here so the TV never disagrees with the Ride Screen. */
fun overlayFrame(ride: RideInProgress): HubMessage.OverlayFrame =
    HubMessage.OverlayFrame(watts = ride.recorder.live.value.watts)
