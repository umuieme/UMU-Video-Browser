package com.umuieme.videowebbrowser.update

import java.io.File
import java.io.IOException
import kotlinx.coroutines.CompletableDeferred

val testUpdate = AppUpdate(AppVersion(1, 2, 0), "Notes", "https://example.test/a.apk", 10, null)

/** [UpdateSource] whose answers the test sets. */
class FakeUpdateSource(var release: AppUpdate? = testUpdate) : UpdateSource {
    var offline = false
    var checks = 0
    var cleared = 0

    /** While set, [download] reports 50 % and then waits for it. */
    var downloadGate: CompletableDeferred<Unit>? = null

    override suspend fun latest(): AppUpdate? {
        checks++
        if (offline) throw IOException("offline")
        return release
    }

    override suspend fun download(update: AppUpdate, onProgress: (Int) -> Unit): File {
        onProgress(50)
        downloadGate?.await()
        if (offline) throw IOException("offline")
        return File("update.apk")
    }

    override suspend fun clear() {
        cleared++
    }
}

class FakeUpdateInstaller(var accepts: Boolean = true) : UpdateInstaller {
    var installs = 0

    override suspend fun install(apk: File): Boolean {
        installs++
        return accepts
    }
}
