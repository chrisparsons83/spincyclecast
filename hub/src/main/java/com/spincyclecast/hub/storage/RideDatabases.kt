package com.spincyclecast.hub.storage

import android.content.Context
import java.io.File
import kotlin.coroutines.CoroutineContext

/**
 * The rider's real history and the Sandbox (ADR 0003): two database files with
 * the one [RideHubDatabase] schema. Both open through [RideHubDatabase.open],
 * so migrations run on either one.
 *
 * A Telemetry Source of real rides records into [real]; simulated and replayed
 * rides record into [sandbox]. The Sandbox is seeded from a snapshot of the
 * real history, less the real rides' YouTube playlists, and can be reset to
 * one at any time.
 */
class RideDatabases(
    context: Context,
    private val realFile: String = RideHubDatabase.REAL_FILE,
    private val sandboxFile: String = RideHubDatabase.SANDBOX_FILE,
    /** Keeps Room's queries on a test's virtual-time dispatcher; null in the app. */
    private val queryCoroutineContext: CoroutineContext? = null,
) {
    private val context = context.applicationContext

    private var real: RideHubDatabase? = null
    private var sandbox: RideHubDatabase? = null

    fun real(): RideHubDatabase = real ?: RideHubDatabase.open(context, realFile, queryCoroutineContext).also { real = it }

    fun sandbox(): RideHubDatabase =
        sandbox ?: RideHubDatabase.open(context, sandboxFile, queryCoroutineContext).also { sandbox = it }

    /** Whether the Sandbox has ever been seeded (or opened). */
    fun sandboxExists(): Boolean = databaseFile(sandboxFile).exists()

    /**
     * Replaces the Sandbox with a snapshot of the real history. The snapshot is
     * taken with `VACUUM INTO`, which is consistent even while the real
     * database is open and keeps its schema version, so the Sandbox then
     * migrates through exactly the same path as the real database.
     */
    fun resetSandbox() {
        sandbox?.close()
        sandbox = null

        // VACUUM INTO refuses an existing target, and stale journals would
        // otherwise be picked up by the next open; this removes them all.
        context.deleteDatabase(sandboxFile)
        val target = databaseFile(sandboxFile)
        target.parentFile?.mkdirs()

        // Opening the real database first creates it, empty and current, on a
        // fresh install, so the Sandbox starts empty at the current schema.
        real()
        val path = target.absolutePath.replace("'", "''")
        real().openHelper.writableDatabase.execSQL("VACUUM INTO '$path'")
        // The real rides' YouTube playlists belong to real history: a Sandbox
        // ride deleting "earlier" playlists must never reach them.
        sandbox().openHelper.writableDatabase.execSQL("UPDATE ride SET playlistId = NULL")
    }

    /** Closes both databases; they reopen on the next use. */
    fun close() {
        real?.close()
        real = null
        sandbox?.close()
        sandbox = null
    }

    private fun databaseFile(name: String): File = context.getDatabasePath(name)
}
