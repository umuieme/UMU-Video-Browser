package com.umuieme.videowebbrowser.update

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.util.Log
import androidx.core.content.FileProvider
import androidx.core.content.pm.PackageInfoCompat
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Hands a downloaded APK to Android. An interface so tests need no device. */
interface UpdateInstaller {

    /** Opens the install screen for [apk]. False if the APK isn't an update of this app, or no installer exists. */
    suspend fun install(apk: File): Boolean
}

/**
 * Opens Android's own installer. An app can't replace itself: it can only ask, and the installer
 * then asks the user (and, the first time, to allow this app as a source of apps). It also
 * refuses an APK signed with a different key.
 *
 * The APK is in this app's private cache, which the installer can't read. A FileProvider gives it
 * a content:// address, and the intent grants read access to that one file.
 */
class SystemUpdateInstaller(private val context: Context) : UpdateInstaller {

    override suspend fun install(apk: File): Boolean {
        if (!withContext(Dispatchers.IO) { isUpdate(apk) }) {
            Log.e(TAG, "The downloaded APK is not an update of ${context.packageName}")
            return false
        }
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.updates", apk)
        val intent = Intent(Intent.ACTION_VIEW)
            .setDataAndType(uri, "application/vnd.android.package-archive")
            // NEW_TASK: started from the application context, not from an Activity.
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_GRANT_READ_URI_PERMISSION)
        return try {
            context.startActivity(intent)
            true
        } catch (e: ActivityNotFoundException) {
            Log.e(TAG, "No package installer", e)
            false
        }
    }

    /** Same app id and a higher versionCode; anything else would install a second app or be refused. */
    private fun isUpdate(apk: File): Boolean {
        val packages: PackageManager = context.packageManager
        val downloaded = packages.getPackageArchiveInfo(apk.path, 0) ?: return false
        val installed = packages.getPackageInfo(context.packageName, 0)
        return downloaded.packageName == context.packageName &&
            PackageInfoCompat.getLongVersionCode(downloaded) > PackageInfoCompat.getLongVersionCode(installed)
    }

    private companion object {
        const val TAG = "VWB-Update"
    }
}
