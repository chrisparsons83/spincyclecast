package com.spincyclecast.shared

/**
 * The version of the Ride Hub ↔ TV Companion messages. Both apps send it in
 * their Hello; when they differ, the Ride Hub says "Update the TV Companion"
 * and the ride runs on the Ride Screen only. Bump it whenever a message
 * changes shape.
 */
object LinkProtocol {
    const val VERSION: Int = 1

    /** The DNS-SD service type the TV Companion advertises its link under, over NSD. */
    const val NSD_SERVICE_TYPE: String = "_spincyclecast._tcp"
}
