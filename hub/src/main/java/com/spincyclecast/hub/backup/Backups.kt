package com.spincyclecast.hub.backup

import com.spincyclecast.hub.settings.RiderSettings
import com.spincyclecast.hub.settings.RiderSettingsSnapshot
import com.spincyclecast.hub.storage.RideDatabases
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

/** A backup that could not be written, or a file that is not one the Ride Hub can restore. */
class BackupException(message: String, cause: Throwable? = null) : Exception(message, cause)

/**
 * The rider's manual backup: one `.zip` holding the real database file
 * ([DATABASE_ENTRY]) and a JSON dump of the rider's settings ([SETTINGS_ENTRY]).
 * The Sandbox is never in it (ADR 0003). Restoring replaces the real history
 * and every setting with what the zip holds.
 *
 * The caller owns the streams (the system file picker hands them out) and must
 * not run a ride while restoring.
 */
class Backups(
    private val databases: RideDatabases,
    private val settings: RiderSettings,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
) {

    /** Writes the backup zip to [out]; does not close it. */
    suspend fun export(out: OutputStream) {
        val snapshot = settings.snapshot()
        withContext(ioDispatcher) {
            val copy = File.createTempFile("backup", ".db", databases.incomingFile().parentFile)
            try {
                databases.exportReal(copy)
                val zip = ZipOutputStream(out)
                zip.putNextEntry(ZipEntry(DATABASE_ENTRY))
                copy.inputStream().use { it.copyTo(zip) }
                zip.closeEntry()
                zip.putNextEntry(ZipEntry(SETTINGS_ENTRY))
                zip.write(SettingsJson.write(snapshot).toByteArray(Charsets.UTF_8))
                zip.closeEntry()
                zip.finish()
            } finally {
                copy.delete()
            }
        }
    }

    /**
     * Replaces the real history and the settings with the backup read from
     * [input]. The backup is checked in full first (both files present, the
     * database one this app can open, migrated to the current schema if it is
     * older, the settings readable), so a bad zip changes nothing and throws
     * [BackupException]. [beforeReplacing] runs after that check and before
     * anything is replaced, for what must be done while the old history is
     * still there. The history replaced is kept beside the database for one
     * restore.
     */
    suspend fun restore(input: InputStream, beforeReplacing: suspend () -> Unit = {}) {
        val incoming = databases.incomingFile()
        val snapshot = withContext(ioDispatcher) {
            databases.discardIncoming()
            try {
                val snapshot = stage(input, incoming)
                try {
                    databases.verifyIncoming()
                } catch (error: Exception) {
                    throw BackupException("The backup's database cannot be used by this version of the app", error)
                }
                snapshot
            } catch (error: Throwable) {
                databases.discardIncoming()
                throw error
            }
        }
        try {
            beforeReplacing()
            withContext(ioDispatcher) { databases.replaceRealWithIncoming() }
        } finally {
            withContext(ioDispatcher) { databases.discardIncoming() }
        }
        settings.restore(snapshot)
    }

    /** Copies the zip's database to [incoming] and returns its settings; throws if either is missing or unreadable. */
    private fun stage(input: InputStream, incoming: File): RiderSettingsSnapshot {
        var haveDatabase = false
        var snapshot: RiderSettingsSnapshot? = null
        try {
            ZipInputStream(input).use { zip ->
                while (true) {
                    val entry = zip.nextEntry ?: break
                    when (entry.name) {
                        DATABASE_ENTRY -> {
                            incoming.parentFile?.mkdirs()
                            incoming.outputStream().use { zip.copyTo(it) }
                            haveDatabase = true
                        }
                        SETTINGS_ENTRY -> snapshot = SettingsJson.read(zip.readBytes().toString(Charsets.UTF_8))
                    }
                }
            }
        } catch (error: BackupException) {
            throw error
        } catch (error: IOException) {
            throw BackupException("That file is not a backup zip", error)
        }
        if (!haveDatabase) throw BackupException("The backup has no $DATABASE_ENTRY")
        return snapshot ?: throw BackupException("The backup has no $SETTINGS_ENTRY")
    }

    companion object {
        const val DATABASE_ENTRY = "ride-hub.db"
        const val SETTINGS_ENTRY = "settings.json"
    }
}
