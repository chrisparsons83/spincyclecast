package com.spincyclecast.hub.storage

import java.io.File

/**
 * The statement that writes a consistent copy of a database to [target], which
 * must not exist. `VACUUM INTO` is safe while the database is open and being
 * written, and includes whatever is still in the write-ahead log.
 */
internal fun vacuumIntoSql(target: File): String = "VACUUM INTO '${target.absolutePath.replace("'", "''")}'"
