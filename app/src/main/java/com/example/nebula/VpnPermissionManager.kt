package com.example.nebula

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.net.VpnService

object VpnPermissionManager {

    const val REQUEST_VPN_PERMISSION = 2001

    fun hasPermission(context: Context): Boolean {
        return VpnService.prepare(context) == null
    }

    fun createPermissionIntent(
        activity: Activity
    ): Intent? {
        return VpnService.prepare(activity)
    }

    fun startVpnService(
        context: Context,
        config: String
    ) {
        require(config.isNotBlank()) {
            "NEBULA: VPN configuration is empty"
        }

        check(hasPermission(context)) {
            "NEBULA: VPN permission has not been granted"
        }

        val intent = Intent(
            context,
            NebulaVpnService::class.java
        ).apply {
            action = NebulaVpnService.ACTION_START
            putExtra(
                NebulaVpnService.EXTRA_CONFIG,
                config
            )
        }

        if (android.os.Build.VERSION.SDK_INT >=
            android.os.Build.VERSION_CODES.O
        ) {
            context.startForegroundService(intent)
        } else {
            context.startService(intent)
        }
    }

    fun stopVpnService(context: Context) {
        val intent = Intent(
            context,
            NebulaVpnService::class.java
        ).apply {
            action = NebulaVpnService.ACTION_STOP
        }

        context.startService(intent)
    }
}
