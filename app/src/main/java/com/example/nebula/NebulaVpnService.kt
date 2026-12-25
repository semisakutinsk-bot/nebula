
package com.example.nebula

import android.widget.Toast
import android.net.IpPrefix
import android.content.pm.PackageManager
import android.content.Context
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Intent
import android.net.VpnService
import android.os.Build
import android.os.ParcelFileDescriptor
import android.util.Log
import io.throneproj.mobile.Mobile
import io.throneproj.mobile.TestRequest
import io.throneproj.mobile.URLTestHandler
import java.net.InetAddress

class NebulaVpnService : VpnService() {

    private var vpnInterface: ParcelFileDescriptor? = null

    companion object {
        const val ACTION_START = "com.example.nebula.action.START_VPN"
        const val ACTION_STOP = "com.example.nebula.action.STOP_VPN"
        const val ACTION_URL_TEST = "com.example.nebula.action.URL_TEST"
        const val ACTION_URL_TEST_RESULT = "com.example.nebula.action.URL_TEST_RESULT"
        const val EXTRA_URL_TEST_PROFILE = "url_test_profile"
        const val EXTRA_URL_TEST_TOKEN = "url_test_token"
        const val EXTRA_CONFIG = "vpn_config"
        const val EXTRA_IPV6_ENABLED = "ipv6_enabled_extra"

        private const val CHANNEL_ID = "nebula_vpn_channel"
        private const val NOTIFICATION_ID = 1001

        private const val TAG = "NEBULA"
    }

    override fun onCreate() {
        super.onCreate()
        createNotificationChannel()
    }

    override fun onStartCommand(
        intent: Intent?,
        flags: Int,
        startId: Int
    ): Int {

        

        if (intent?.action == ACTION_STOP) {
            stopVpn()
            VpnConnectionState.publishDisconnected(this)
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
            return START_NOT_STICKY
        }

        if (intent?.action == ACTION_URL_TEST) {
            val profileLink = intent.getStringExtra(EXTRA_URL_TEST_PROFILE)
            val token = intent.getStringExtra(EXTRA_URL_TEST_TOKEN).orEmpty()

            if (profileLink.isNullOrBlank() || token.isBlank()) {
                publishUrlTestResult(token, "", -1, "Missing profile or test token", false, true)
                return START_NOT_STICKY
            }

            startForeground(NOTIFICATION_ID, createNotification())
            startUrlTest(profileLink, token)
            return START_NOT_STICKY
        }
        var startSucceeded = false

        try {
            if (CommandServerManager.isRunning() || vpnInterface != null) {
                Log.i(TAG, "Switching VPN profile: stopping previous connection")
                stopVpn()
            }
            Log.i(TAG, "STEP 2: START COMMAND RECEIVED")

            startForeground(
                NOTIFICATION_ID,
                createNotification()
            )

            Log.i(TAG, "STEP 3: FOREGROUND STARTED")

            val requestedProfileLink = intent
                ?.getStringExtra(EXTRA_CONFIG)
                ?.takeIf { it.isNotBlank() }

            val savedProfileLink = getSharedPreferences(
                "nebula_settings",
                Context.MODE_PRIVATE
            ).getString("selected_profile", null)
                ?.takeIf { it.isNotBlank() }

            val profileLink = requestedProfileLink ?: savedProfileLink
                ?: throw IllegalStateException("No saved VPN profile is available")

            if (requestedProfileLink == null) {
                Log.i(TAG, "Restoring last selected profile after system start")
            }

            val profile = requireNotNull(parseProfile(profileLink)) {
                "NEBULA: could not parse VPN profile"
            }

            Log.i(TAG, "STEP 4: PROFILE RECEIVED: ${profile.protocol}")

            val fallbackIpv6Enabled = getSharedPreferences(
                "nebula_settings",
                Context.MODE_PRIVATE
            ).getBoolean("ipv6_enabled", true)

            val ipv6Enabled = intent?.getBooleanExtra(
                EXTRA_IPV6_ENABLED,
                fallbackIpv6Enabled
            ) ?: fallbackIpv6Enabled

            Log.i(TAG, "IPv6 routing enabled: $ipv6Enabled")

            val throneConfig = ThroneConfigBuilder.build(
                profile,
                ipv6Enabled
            )

            Log.i(TAG, "PROFILE DIAG: protocol=${profile.protocol}, network=${profile.network}, security=${profile.security}, flow=${profile.flow}, hasSni=${profile.sni.isNotBlank()}, hasRealityKey=${profile.publicKey.isNotBlank()}, hasShortId=${profile.shortId.isNotBlank()}, hasSpiderX=${profile.spiderX.isNotBlank()}, hasPqv=${profile.pqv.isNotBlank()}, fingerprint=${profile.fingerprint.ifBlank { "default" }}")
            Log.i(TAG, "STEP 5: THRONE CONFIG BUILT")
            Log.i(TAG, "Xray required: ${throneConfig.needXray}")

            CommandServerManager.start(
                this,
                this,
                throneConfig
            )

            Log.i(TAG, "STEP 6: THRONECORE STARTED")

            VpnConnectionState.publishConnected(this)
            startSucceeded = true
        } catch (e: Exception) {
            Log.e(TAG, "VPN startup failed: ${e.message}", e)

            stopVpn()

            VpnConnectionState.publishError(
                this,
                e.message ?: "Unknown VPN startup error"
            )

            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
        }

        return if (startSucceeded) START_STICKY else START_NOT_STICKY
    }


    private fun startUrlTest(profileLink: String, token: String) {
        try {
            val profile = requireNotNull(parseProfile(profileLink)) {
                "Invalid VPN profile"
            }

            ThroneCoreManager.initialize(this)

            val ipv6Enabled = getSharedPreferences(
                "nebula_settings",
                Context.MODE_PRIVATE
            ).getBoolean("ipv6_enabled", true)

            val config = ThroneConfigBuilder.buildForUrlTest(profile, ipv6Enabled)
            val testPlatform = ThronePlatform(this, allowTun = false)

            val request = TestRequest().apply {
                setCoreConfig(config.coreConfig)
                setNeedXray(config.needXray)
                setXrayConfig(config.xrayConfig ?: "")
                setURL("http://cp.cloudflare.com/")
                setMaxConcurrency(1)
                setTimeoutMs(5000)
                setUseDefaultOutbound(false)
                addOutboundTag("proxy")
            }

            Log.i(TAG, "Starting ThroneCore URL test: ${profile.protocol}")

            Mobile.startURLTest(
                null,
                testPlatform,
                request,
                object : URLTestHandler {
                    override fun onResult(
                        tag: String,
                        latencyMs: Int,
                        error: String,
                        inconclusive: Boolean
                    ) {
                        publishUrlTestResult(
                            token, tag, latencyMs, error, inconclusive, false
                        )
                    }

                    override fun onVPNStatus(
                        status: String,
                        connected: Boolean,
                        message: String,
                        error: String
                    ) {
                        Log.d(TAG, "URL test status: $status, connected=$connected")
                    }

                    override fun onDone() {
                        Log.i(TAG, "ThroneCore URL test completed")
                        publishUrlTestResult(token, "", -1, "", false, true)

                        if (!CommandServerManager.isRunning()) {
                            stopForeground(STOP_FOREGROUND_REMOVE)
                            stopSelf()
                        }
                    }
                }
            )
        } catch (e: Exception) {
            Log.e(TAG, "URL test failed to start", e)
            publishUrlTestResult(
                token, "", -1, e.message ?: "URL test failed", false, true
            )

            if (!CommandServerManager.isRunning()) {
                stopForeground(STOP_FOREGROUND_REMOVE)
                stopSelf()
            }
        }
    }

    private fun publishUrlTestResult(
        token: String,
        tag: String,
        latencyMs: Int,
        error: String,
        inconclusive: Boolean,
        done: Boolean
    ) {
        sendBroadcast(
            Intent(ACTION_URL_TEST_RESULT).apply {
                setPackage(packageName)
                putExtra(EXTRA_URL_TEST_TOKEN, token)
                putExtra("tag", tag)
                putExtra("latency_ms", latencyMs)
                putExtra("error", error)
                putExtra("inconclusive", inconclusive)
                putExtra("done", done)
            }
        )
    }
    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                "NEBULA VPN",
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = "NEBULA VPN connection status"
                setShowBadge(false)
            }

            val manager = getSystemService(
                Context.NOTIFICATION_SERVICE
            ) as NotificationManager

            manager.createNotificationChannel(channel)
        }
    }

    private fun createNotification(): Notification {
        val builder = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            Notification.Builder(this, CHANNEL_ID)
        } else {
            Notification.Builder(this)
        }

        return builder
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle("NEBULA")
            .setContentText("VPN connection is active")
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .build()
    }


    internal fun establishThroneTun(
        options: io.throneproj.mobile.TunOptions
    ): Int {
        Log.i("NEBULA-TUN", "THRONE TUN: establishing interface")

        check(VpnService.prepare(this) == null) {
            "VPN permission is missing"
        }

        val builder = Builder()
            .setSession("NEBULA")
            .setMtu(options.mtu)

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            builder.setMetered(false)
        }

        fun readPrefixes(
            iterator: io.throneproj.mobile.RoutePrefixIterator
        ): List<io.throneproj.mobile.RoutePrefix> {
            val result = mutableListOf<io.throneproj.mobile.RoutePrefix>()
            while (iterator.hasNext()) {
                result.add(iterator.next())
            }
            return result
        }

        fun readStrings(
            iterator: io.throneproj.mobile.StringIterator
        ): List<String> {
            val result = mutableListOf<String>()
            while (iterator.hasNext()) {
                result.add(iterator.next())
            }
            return result
        }

        val ipv4Addresses = readPrefixes(options.inet4Address)
        val ipv6Addresses = readPrefixes(options.inet6Address)

        ipv4Addresses.forEach {
            builder.addAddress(it.address(), it.prefix())
        }

        ipv6Addresses.forEach {
            builder.addAddress(it.address(), it.prefix())
        }

        if (options.autoRoute) {
            if (options.dnsMode?.value != io.throneproj.mobile.Mobile.DNSModeDisabled) {
                readStrings(options.dnsServerAddress).forEach {
                    builder.addDnsServer(it)
                }
            }

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                val ipv4Routes = readPrefixes(options.inet4RouteAddress)
                val ipv6Routes = readPrefixes(options.inet6RouteAddress)

                if (ipv4Routes.isNotEmpty()) {
                    ipv4Routes.forEach {
                        builder.addRoute(it.address(), it.prefix())
                    }
                } else if (ipv4Addresses.isNotEmpty()) {
                    builder.addRoute("0.0.0.0", 0)
                }

                if (ipv6Routes.isNotEmpty()) {
                    ipv6Routes.forEach {
                        builder.addRoute(it.address(), it.prefix())
                    }
                } else if (ipv6Addresses.isNotEmpty()) {
                    builder.addRoute("::", 0)
                }

                readPrefixes(options.inet4RouteExcludeAddress).forEach {
                    builder.excludeRoute(
                        IpPrefix(InetAddress.getByName(it.address()), it.prefix())
                    )
                }

                readPrefixes(options.inet6RouteExcludeAddress).forEach {
                    builder.excludeRoute(
                        IpPrefix(InetAddress.getByName(it.address()), it.prefix())
                    )
                }
            } else {
                readPrefixes(options.inet4RouteRange).forEach {
                    builder.addRoute(it.address(), it.prefix())
                }

                readPrefixes(options.inet6RouteRange).forEach {
                    builder.addRoute(it.address(), it.prefix())
                }
            }

            val includedPackages = readStrings(options.includePackage)
            val excludedPackages = readStrings(options.excludePackage)

            if (includedPackages.isNotEmpty()) {
                includedPackages.forEach {
                    try {
                        builder.addAllowedApplication(it)
                    } catch (_: PackageManager.NameNotFoundException) {
                        Log.w("NEBULA-TUN", "Included package not found: $it")
                    }
                }
            } else {
                excludedPackages.forEach {
                    try {
                        builder.addDisallowedApplication(it)
                    } catch (_: PackageManager.NameNotFoundException) {
                        Log.w("NEBULA-TUN", "Excluded package not found: $it")
                    }
                }
            }
        }

        Log.i("NEBULA-TUN", "THRONE TUN: calling establish()")

        val newInterface = builder.establish()
            ?: error("Failed to establish ThroneCore VPN interface")

        vpnInterface?.close()
        vpnInterface = newInterface

        Log.i("NEBULA-TUN", "THRONE TUN established, fd=${newInterface.fd}")

        return newInterface.fd
    }

    private fun stopVpn() {

        Log.w(TAG, "STOP_VPN CALLED", Throwable("stopVpn call site"))
        try {
            CommandServerManager.stop()
        } catch (e: Exception) {
            Log.e(TAG, "Error stopping ThroneCore", e)
        }

        try {
            vpnInterface?.close()
        } catch (e: Exception) {
            Log.e(TAG, "Error closing TUN interface", e)
        }

        vpnInterface = null
    }
    override fun onRevoke() {
        stopVpn()
        VpnConnectionState.publishDisconnected(this)
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
        super.onRevoke()
    }

    override fun onDestroy() {
        stopVpn()
        VpnConnectionState.publishDisconnected(this)

        super.onDestroy()
    }
}






