package com.spincyclecast.hub.storage

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import java.io.File

/**
 * The safety net under every schema upgrade: before Room migrates a database
 * file that is older than [RideHubDatabase.VERSION], a copy of it as it is
 * goes beside it as `<name>.v<old version>.bak`. Migrations run in place and
 * the destructive fallback is never used, so the copy is what the rider's
 * history can be recovered from if a migration is wrong.
 *
 * A later upgrade from the same version (after restoring an older backup, say)
 * replaces the copy.
 */
internal object UpgradeCopy {

    /** The copy made for [file] before upgrading from [oldVersion]. */
    fun fileFor(context: Context, file: String, oldVersion: Int): File =
        context.getDatabasePath("$file.v$oldVersion.bak")

    /**
     * Copies [file] if it exists and is older than the current schema; does
     * nothing for a new, current or newer database. Throws if the copy cannot
     * be made, so the upgrade does not go ahead without it.
     */
    fun keepIfUpgrading(context: Context, file: String) {
        val path = context.getDatabasePath(file)
        if (!path.exists()) return
        SQLiteDatabase.openDatabase(path.path, null, SQLiteDatabase.OPEN_READWRITE).use { database ->
            val oldVersion = database.version
            if (oldVersion < 1 || oldVersion >= RideHubDatabase.VERSION) return
            val copy = fileFor(context, file, oldVersion)
            copy.delete()
            // VACUUM INTO is consistent with whatever is still in the write-ahead log.
            database.execSQL("VACUUM INTO '${copy.absolutePath.replace("'", "''")}'")
        }
    }
}
