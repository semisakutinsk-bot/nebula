package com.example.nebula

import android.content.Context
import android.content.Intent
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

object VpnConnectionState {

    const val ACTION_STATE_CHANGED =
        "com.example.nebula.VPN_STATE_CHANGED"

    const val EXTRA_CONNECTED = "connected"
    const val EXTRA_ERROR = "error"
    const val EXTRA_DOWNLOAD_RATE = "download_rate"
    const val EXTRA_UPLOAD_RATE = "upload_rate"

    var connected by mutableStateOf(false)
        private set

    var errorMessage by mutableStateOf<String?>(null)
        private set

    var downloadBytesPerSecond by mutableStateOf(0L)
        private set

    var uploadBytesPerSecond by mutableStateOf(0L)
        private set

    fun setConnected() {
        connected = true
        errorMessage = null
        setTraffic(0L, 0L)
    }

    fun setDisconnected() {
        connected = false
        errorMessage = null
        setTraffic(0L, 0L)
    }

    fun setError(message: String) {
        connected = false
        errorMessage = message
        setTraffic(0L, 0L)
    }

    fun clearError() {
        errorMessage = null
    }

    fun setTraffic(download: Long, upload: Long) {
        downloadBytesPerSecond = download.coerceAtLeast(0L)
        uploadBytesPerSecond = upload.coerceAtLeast(0L)
    }

    fun publishConnected(context: Context) {
        setConnected()
        publish(context, true, null)
    }

    fun publishDisconnected(context: Context) {
        setDisconnected()
        publish(context, false, null)
    }

    fun publishError(context: Context, message: String) {
        setError(message)
        publish(context, false, message)
    }

    fun publishTraffic(
        context: Context,
        download: Long,
        upload: Long
    ) {
        setTraffic(download, upload)

        val intent = Intent(ACTION_STATE_CHANGED).apply {
            setPackage(context.packageName)
            putExtra(EXTRA_DOWNLOAD_RATE, downloadBytesPerSecond)
            putExtra(EXTRA_UPLOAD_RATE, uploadBytesPerSecond)
        }

        context.sendBroadcast(intent)
    }

    private fun publish(
        context: Context,
        isConnected: Boolean,
        error: String?
    ) {
        val intent = Intent(ACTION_STATE_CHANGED).apply {
            setPackage(context.packageName)
            putExtra(EXTRA_CONNECTED, isConnected)
            putExtra(EXTRA_DOWNLOAD_RATE, downloadBytesPerSecond)
            putExtra(EXTRA_UPLOAD_RATE, uploadBytesPerSecond)

            if (error != null) {
                putExtra(EXTRA_ERROR, error)
            }
        }

        context.sendBroadcast(intent)
    }
}