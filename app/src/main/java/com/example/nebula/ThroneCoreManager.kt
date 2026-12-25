
package com.example.nebula

import android.content.Context
import android.util.Log
import io.throneproj.mobile.Mobile
import io.throneproj.mobile.SetupOptions
import java.io.File

object ThroneCoreManager {

    @Volatile
    private var initialized = false

    @Synchronized
    fun initialize(context: Context) {
        if (initialized) return

        val appContext = context.applicationContext

        val baseDirectory = File(
            appContext.filesDir,
            "throne"
        )

        val workingDirectory = File(
            baseDirectory,
            "working"
        )

        val temporaryDirectory = File(
            appContext.cacheDir,
            "throne"
        )

        createDirectory(baseDirectory)
        createDirectory(workingDirectory)
        createDirectory(temporaryDirectory)

        val options = SetupOptions().apply {
            setBasePath(baseDirectory.absolutePath)
            setWorkingPath(workingDirectory.absolutePath)
            setTempPath(temporaryDirectory.absolutePath)
            setLogMaxLines(1000)
            setDebug(true)
        }

        try {
            Mobile.setup(options)

            initialized = true

            Log.i(
                "NEBULA-THRONE",
                "ThroneCore initialized: ${Mobile.version()}"
            )

        } catch (e: Exception) {
            throw IllegalStateException(
                "NEBULA: ThroneCore initialization failed: ${e.message}",
                e
            )
        }
    }

    private fun createDirectory(directory: File) {
        if (!directory.exists() && !directory.mkdirs()) {
            throw IllegalStateException(
                "NEBULA: cannot create directory: ${directory.absolutePath}"
            )
        }
    }

    fun isInitialized(): Boolean = initialized

    fun getVersion(): String {
        check(initialized) {
            "NEBULA: ThroneCore is not initialized"
        }

        return Mobile.version()
    }
}
