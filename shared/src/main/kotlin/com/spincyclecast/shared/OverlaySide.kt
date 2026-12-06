package com.spincyclecast.shared

/**
 * The side of the TV screen the Telemetry Overlay docks to: a full-height
 * strip on the left or right, or a full-width band on the top or bottom.
 */
enum class OverlaySide {
    Left,
    Right,
    Top,
    Bottom,
    ;

    /** Whether the overlay docks here as a full-height strip rather than a full-width band. */
    val isStrip: Boolean get() = this == Left || this == Right
}
