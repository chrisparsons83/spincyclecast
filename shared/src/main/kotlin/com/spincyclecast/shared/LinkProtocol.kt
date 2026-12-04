package com.spincyclecast.shared

/**
 * The messages the Ride Hub and the TV Companion exchange live in this module.
 * The link itself arrives with the TV Companion milestone; for now only the
 * protocol version both apps compare in their Hello is fixed here.
 */
object LinkProtocol {
    const val VERSION: Int = 1
}
