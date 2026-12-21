package com.umuieme.videowebbrowser.update

import com.umuieme.videowebbrowser.data.SettingsRepository
import java.io.IOException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first

/** What the app knows about updates right now. */
sealed interface UpdateStatus {

    /** Not checked since the app started. */
    data object Unknown : UpdateStatus
    data object Checking : UpdateStatus
    data object UpToDate : UpdateStatus
    data object CheckFailed : UpdateStatus

    /** A newer release exists. The subtypes say how far getting it has come. */
    sealed interface Found : UpdateStatus {
        val update: AppUpdate
    }

    data class Available(override val update: AppUpdate) : Found
    data class Downloading(override val update: AppUpdate, val percent: Int) : Found

    /** The download failed, or the file could not be installed. */
    data class Failed(override val update: AppUpdate) : Found
}

/**
 * Checks for a newer release and gets it installed. Only one thing happens at a time: a check or
 * an install asked for while another runs is ignored. Call it from the main thread; the blocking
 * work moves to the IO dispatcher inside [source] and [installer].
 *
 * @param currentVersion the installed version.
 */
class AppUpdater(
    private val source: UpdateSource,
    private val installer: UpdateInstaller,
    private val settings: SettingsRepository,
    private val currentVersion: AppVersion,
    private val now: () -> Long = System::currentTimeMillis,
) {
    private val _status = MutableStateFlow<UpdateStatus>(UpdateStatus.Unknown)
    val status: StateFlow<UpdateStatus> = _status.asStateFlow()

    /**
     * The check at app start: only if the user left it on and the last successful check is at least
     * [CHECK_INTERVAL_MS] ago. A failure stays quiet and is tried again at the next start.
     *
     * @return true if an update was found and the user should be asked.
     */
    suspend fun checkAutomatically(): Boolean {
        if (!settings.browserSettings.first().autoUpdateCheck) return false
        val elapsed = now() - settings.lastUpdateCheck.first()
        // A negative value means the TV's clock was set back; check rather than wait for it to catch up.
        if (elapsed in 0 until CHECK_INTERVAL_MS) return false
        check()
        if (_status.value == UpdateStatus.CheckFailed) _status.value = UpdateStatus.Unknown
        return _status.value is UpdateStatus.Available
    }

    /** Asks for the latest release now. The result is in [status]. */
    suspend fun check() {
        if (busy) return
        val before = _status.value
        _status.value = UpdateStatus.Checking
        try {
            val update = source.latest()?.takeIf { it.version > currentVersion }
            if (update == null) source.clear()
            settings.setLastUpdateCheck(now())
            _status.value = if (update == null) UpdateStatus.UpToDate else UpdateStatus.Available(update)
        } catch (e: CancellationException) {
            _status.value = before
            throw e
        } catch (_: IOException) {
            _status.value = UpdateStatus.CheckFailed
        }
    }

    /** Downloads the found update and opens the installer. Cancelling the caller stops the download. */
    suspend fun downloadAndInstall() {
        if (busy) return
        val update = (_status.value as? UpdateStatus.Found)?.update ?: return
        _status.value = UpdateStatus.Downloading(update, 0)
        try {
            val apk = source.download(update) { _status.value = UpdateStatus.Downloading(update, it) }
            val opened = installer.install(apk)
            // Android's screen is on top now. If the user cancels there, they are back at "available".
            _status.value = if (opened) UpdateStatus.Available(update) else UpdateStatus.Failed(update)
        } catch (e: CancellationException) {
            _status.value = UpdateStatus.Available(update)
            throw e
        } catch (_: IOException) {
            _status.value = UpdateStatus.Failed(update)
        }
    }

    private val busy get() = _status.value.let { it == UpdateStatus.Checking || it is UpdateStatus.Downloading }

    companion object {
        const val CHECK_INTERVAL_MS = 24 * 60 * 60 * 1000L
    }
}
