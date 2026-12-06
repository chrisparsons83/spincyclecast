package com.spincyclecast.hub.telemetry

/**
 * What the Ride Hub uses from one FTMS Indoor Bike Data (`0x2AD2`) frame: the
 * watts exactly as reported, the cadence at its 0.5 rpm resolution, and the
 * resistance level, which is the console's number 1:1. A field the frame
 * doesn't carry is empty.
 */
data class IndoorBikeData(
    val watts: Int?,
    val cadenceRpm: Double?,
    val resistance: Int?,
)

/**
 * Reads an Indoor Bike Data frame field by field as its flags say (FTMS
 * v1.0.1, 4.9.1). Speed, distance, energy, heart rate, time and every average
 * field are skipped. A frame cut short keeps the fields that arrived whole;
 * one too short to hold its flags is not a reading.
 */
fun parseIndoorBikeData(frame: ByteArray): IndoorBikeData? {
    if (frame.size < FLAGS_SIZE) return null
    val flags = uint16(frame, 0)
    var offset = FLAGS_SIZE
    var cadenceRpm: Double? = null
    var resistance: Int? = null
    var watts: Int? = null

    for (field in Field.entries) {
        if (!field.presentIn(flags)) continue
        if (offset + field.size > frame.size) break
        when (field) {
            Field.InstantaneousCadence -> cadenceRpm = uint16(frame, offset) * CADENCE_RESOLUTION_RPM
            Field.ResistanceLevel -> resistance = sint16(frame, offset)
            Field.InstantaneousPower -> watts = sint16(frame, offset)
            else -> Unit
        }
        offset += field.size
    }
    return IndoorBikeData(watts = watts, cadenceRpm = cadenceRpm, resistance = resistance)
}

/** The frame's optional fields in the order they appear, each with its flag bit and size in bytes. */
private enum class Field(private val bit: Int, val size: Int) {
    /** Present when bit 0 ("More Data") is clear: the one field whose flag is inverted. */
    InstantaneousSpeed(0, 2),
    AverageSpeed(1, 2),
    InstantaneousCadence(2, 2),
    AverageCadence(3, 2),
    TotalDistance(4, 3),
    ResistanceLevel(5, 2),
    InstantaneousPower(6, 2),
    AveragePower(7, 2),

    /** Total energy, energy per hour and energy per minute. */
    ExpendedEnergy(8, 5),
    HeartRate(9, 1),
    MetabolicEquivalent(10, 1),
    ElapsedTime(11, 2),
    RemainingTime(12, 2),
    ;

    fun presentIn(flags: Int): Boolean {
        val set = flags and (1 shl bit) != 0
        return if (this == InstantaneousSpeed) !set else set
    }
}

private const val FLAGS_SIZE = 2
private const val CADENCE_RESOLUTION_RPM = 0.5

private fun uint16(bytes: ByteArray, offset: Int): Int =
    (bytes[offset].toInt() and 0xFF) or ((bytes[offset + 1].toInt() and 0xFF) shl 8)

private fun sint16(bytes: ByteArray, offset: Int): Int = uint16(bytes, offset).toShort().toInt()
