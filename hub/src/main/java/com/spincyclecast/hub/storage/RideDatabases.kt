package com.spincyclecast.hub.storage

import android.content.Context
import android.database.DatabaseErrorHandler
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteException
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

    fun real(): RideHubDatabase =
        real ?: RideHubDatabase.open(context, realFile, queryCoroutineContext, copyBeforeUpgrade = true).also { real = it }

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
        exportReal(target)
        // The real rides' YouTube playlists belong to real history: a Sandbox
        // ride deleting "earlier" playlists must never reach them.
        sandbox().openHelper.writableDatabase.execSQL("UPDATE ride SET playlistId = NULL")
    }

    /**
     * Writes a consistent copy of the real history to [target], a new file in
     * the database's own format at its schema version. `VACUUM INTO` is safe
     * while the database is open and being written, and refuses an existing
     * target, so any file already there is removed first.
     */
    fun exportReal(target: File) {
        target.parentFile?.mkdirs()
        target.delete()
        real().openHelper.writableDatabase.execSQL("VACUUM INTO '${target.absolutePath.replace("'", "''")}'")
    }

    /** Where a restore puts the database it is about to install, beside the others so that moving it into place is a rename. */
    fun incomingFile(): File = databaseFile(INCOMING_FILE)

    /**
     * Opens the file at [incomingFile] as a Ride Hub database, migrating it to
     * the current schema as any upgrade would; throws if it is not one, or comes
     * from a newer app. Nothing else is touched.
     */
    fun verifyIncoming() {
        // Android's default corruption handler deletes a database it cannot read
        // and opens a fresh empty one, which would pass for a restored history:
        // so look at the file first, and never let Room be the one to find out.
        val incoming = incomingFile()
        val header = ByteArray(SQLITE_HEADER.length)
        val read = incoming.inputStream().use { it.read(header) }
        require(read == header.size && header.toString(Charsets.ISO_8859_1) == SQLITE_HEADER) { "not an SQLite database" }
        SQLiteDatabase.openDatabase(incoming.path, null, SQLiteDatabase.OPEN_READONLY, DatabaseErrorHandler { throw SQLiteException("corrupt database") })
            .use { database ->
                database.rawQuery("PRAGMA quick_check", null).use {
                    check(it.moveToFirst() && it.getString(0) == "ok") { "database failed its integrity check" }
                }
            }
        val database = RideHubDatabase.open(context, INCOMING_FILE, queryCoroutineContext)
        try {
            database.openHelper.writableDatabase.query("PRAGMA wal_checkpoint(TRUNCATE)").use { it.moveToFirst() }
        } finally {
            database.close()
        }
    }

    /** Removes the incoming database and its journals. */
    fun discardIncoming() {
        context.deleteDatabase(INCOMING_FILE)
    }

    /**
     * Makes the verified [incomingFile] the real history, and throws the
     * Sandbox away: it was seeded from the history this replaces, and re-seeds
     * from the new one when next needed. The history it replaces is first kept
     * in a copy beside it (`<name>.before-restore.bak`), in case the rider
     * restored the wrong backup. Both databases are closed and reopen on use.
     */
    fun replaceRealWithIncoming() {
        val replaced = databaseFile("$realFile$BEFORE_RESTORE_SUFFIX")
        exportReal(replaced)
        close()
        context.deleteDatabase(realFile)
        context.deleteDatabase(sandboxFile)
        val incoming = incomingFile()
        val real = databaseFile(realFile)
        if (!incoming.renameTo(real)) {
            incoming.copyTo(real, overwrite = true)
            incoming.delete()
        }
        context.deleteDatabase(INCOMING_FILE)
    }

    /** Closes both databases; they reopen on the next use. */
    fun close() {
        real?.close()
        real = null
        sandbox?.close()
        sandbox = null
    }

    private fun databaseFile(name: String): File = context.getDatabasePath(name)

    private companion object {
        const val SQLITE_HEADER = "SQLite format 3\u0000"
        const val INCOMING_FILE = "ride-hub-incoming.db"
        const val BEFORE_RESTORE_SUFFIX = ".before-restore.bak"
    }
}
