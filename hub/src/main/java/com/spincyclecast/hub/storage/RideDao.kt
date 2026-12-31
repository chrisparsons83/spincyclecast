package com.spincyclecast.hub.storage

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Update
import com.spincyclecast.hub.queue.QueuedVideo
import com.spincyclecast.hub.workout.WorkoutShape
import com.spincyclecast.hub.workout.WorkoutStep

@Dao
interface RideDao {
    /** Returns the new ride's id. */
    @Insert
    suspend fun insert(ride: Ride): Long

    @Update
    suspend fun update(ride: Ride)

    @Query("SELECT * FROM ride WHERE id = :id")
    suspend fun ride(id: Long): Ride?

    /** Every ride, oldest first, for debug settings' list of rides to replay. */
    @Query("SELECT * FROM ride ORDER BY startedAt")
    suspend fun allRides(): List<Ride>

    /** Rides with [status], most recently started first. */
    @Query("SELECT * FROM ride WHERE status = :status ORDER BY startedAt DESC")
    suspend fun ridesWithStatus(status: RideStatus): List<Ride>

    /**
     * The shape of the last saved Workout in [family], however it ended; null
     * when the family has never been ridden.
     */
    @Query(
        "SELECT workoutShape FROM ride WHERE workoutFamily = :family AND status = :status " +
            "AND workoutShape IS NOT NULL ORDER BY startedAt DESC LIMIT 1",
    )
    suspend fun lastShape(family: WorkoutFamily, status: RideStatus = RideStatus.Complete): WorkoutShape?

    /** Deletes a ride along with its Samples, pauses, steps and Ride Queue. */
    @Query("DELETE FROM ride WHERE id = :id")
    suspend fun delete(id: Long)

    @Insert
    suspend fun insert(sample: Sample)

    @Query("SELECT * FROM sample WHERE rideId = :rideId ORDER BY secondOffset")
    suspend fun samples(rideId: Long): List<Sample>

    /**
     * The most recent Samples that carry watts, cadence and resistance, newest first,
     * for learning the knob hint table. Bounded so a long history never slows
     * the start of a ride.
     */
    @Query(
        "SELECT * FROM sample WHERE watts IS NOT NULL AND cadenceRpm IS NOT NULL AND resistance IS NOT NULL " +
            "ORDER BY rideId DESC, secondOffset DESC LIMIT :limit",
    )
    suspend fun recentSamples(limit: Int): List<Sample>

    /**
     * The most recent Samples that carry cadence from rides of [family], or
     * from Free Rides when it is null, newest first, for learning the cadence
     * curves. A limit of its own for each kind of ride means no amount of later
     * riding of one kind pushes out another's, and the ride ids are looked up
     * first so a long history never slows the start of a ride.
     */
    @Query(
        "SELECT * FROM sample WHERE cadenceRpm IS NOT NULL AND rideId IN (SELECT id FROM ride WHERE workoutFamily IS :family) " +
            "ORDER BY rideId DESC, secondOffset DESC LIMIT :limit",
    )
    suspend fun recentSamplesOf(family: WorkoutFamily?, limit: Int): List<Sample>

    /** The number of seconds a ride has recorded, without loading its Samples. */
    @Query("SELECT COUNT(*) FROM sample WHERE rideId = :rideId")
    suspend fun sampleCount(rideId: Long): Int

    /** Returns the new pause's id. */
    @Insert
    suspend fun insert(pause: Pause): Long

    @Update
    suspend fun update(pause: Pause)

    @Query("SELECT * FROM pause WHERE rideId = :rideId ORDER BY startedAt")
    suspend fun pauses(rideId: Long): List<Pause>

    @Insert
    suspend fun insert(steps: List<RideStep>)

    @Insert
    suspend fun insertQueue(entries: List<RideQueueEntry>)

    /**
     * Writes a ride with its Workout steps (none for a Free Ride) and its Ride
     * Queue in one transaction, so a ride is never stored without them;
     * returns the new ride's id.
     */
    @Transaction
    suspend fun insertRide(ride: Ride, steps: List<WorkoutStep>, queue: List<QueuedVideo>): Long {
        val rideId = insert(ride)
        insert(steps.mapIndexed { position, step -> step.toRideStep(rideId, position) })
        insertQueue(queue.mapIndexed { position, video -> video.toRideQueueEntry(rideId, position) })
        return rideId
    }

    @Query("DELETE FROM ride_queue_entry WHERE rideId = :rideId")
    suspend fun deleteQueue(rideId: Long)

    /**
     * Replaces the ride [rideId]'s Ride Queue with [queue], as when videos gone
     * from YouTube are dropped; a no-op for a ride since deleted.
     */
    @Transaction
    suspend fun replaceQueue(rideId: Long, queue: List<QueuedVideo>) {
        if (ride(rideId) == null) return
        deleteQueue(rideId)
        insertQueue(queue.mapIndexed { position, video -> video.toRideQueueEntry(rideId, position) })
    }

    /** Keeps [playlistId] as the ride [rideId]'s YouTube playlist; null once it is deleted. */
    @Query("UPDATE ride SET playlistId = :playlistId WHERE id = :rideId")
    suspend fun setPlaylistId(rideId: Long, playlistId: String?)

    /** Rides whose YouTube playlist hasn't been deleted yet. */
    @Query("SELECT * FROM ride WHERE playlistId IS NOT NULL")
    suspend fun ridesWithPlaylists(): List<Ride>

    /** Rides other than [rideId] whose YouTube playlist hasn't been deleted yet. */
    @Query("SELECT * FROM ride WHERE playlistId IS NOT NULL AND id != :rideId")
    suspend fun ridesWithPlaylistsBesides(rideId: Long): List<Ride>

    /** A ride's Ride Queue entries in play order. */
    @Query("SELECT * FROM ride_queue_entry WHERE rideId = :rideId ORDER BY position")
    suspend fun queueEntries(rideId: Long): List<RideQueueEntry>

    /** A Workout ride's frozen steps in order; none for a Free Ride. */
    @Query("SELECT * FROM ride_step WHERE rideId = :rideId ORDER BY position")
    suspend fun steps(rideId: Long): List<RideStep>
}
