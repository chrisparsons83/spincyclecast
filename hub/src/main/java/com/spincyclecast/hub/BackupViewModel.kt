package com.spincyclecast.hub

import android.app.Application
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.spincyclecast.hub.backup.BackupException
import com.spincyclecast.hub.debug.RideHubEnvironment
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.InputStream
import java.io.OutputStream
import java.time.LocalDate

/** What settings says about the rider's last backup or restore. */
data class BackupUiState(val working: Boolean = false, val message: String? = null)

/**
 * Runs the backup and restore the rider asked for in settings. The streams
 * come from Android's file picker, so they are opened by the caller's
 * lambdas, off the main thread.
 */
class BackupViewModel(
    private val application: Application,
    private val environment: RideHubEnvironment,
) : ViewModel() {

    private val _state = MutableStateFlow(BackupUiState())
    val state: StateFlow<BackupUiState> = _state.asStateFlow()

    /** The file name the picker offers for today's backup. */
    fun suggestedFileName(today: LocalDate = LocalDate.now()): String = "ride-companion-backup-$today.zip"

    fun export(open: () -> OutputStream?) = runBackupTask(R.string.backup_exported) {
        val out = withContext(Dispatchers.IO) { open() } ?: throw BackupException("The file could not be opened")
        out.use { environment.exportBackup(it) }
    }

    fun restore(open: () -> InputStream?) = runBackupTask(R.string.backup_restored) {
        val input = withContext(Dispatchers.IO) { open() } ?: throw BackupException("The file could not be opened")
        input.use { environment.restoreBackup(it) }
    }

    private fun runBackupTask(success: Int, action: suspend () -> Unit) {
        if (_state.value.working) return
        _state.value = BackupUiState(working = true)
        viewModelScope.launch {
            _state.value = BackupUiState(
                message = try {
                    action()
                    application.getString(success)
                } catch (error: CancellationException) {
                    throw error
                } catch (error: Exception) {
                    application.getString(R.string.backup_failed, error.message.orEmpty())
                },
            )
        }
    }
}
