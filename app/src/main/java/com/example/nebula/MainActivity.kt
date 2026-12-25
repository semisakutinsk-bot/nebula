
package com.example.nebula

import android.content.BroadcastReceiver
import android.content.IntentFilter
import android.widget.Toast
import androidx.compose.ui.platform.LocalContext
import android.app.Activity
import android.content.Intent
import android.net.VpnService
import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Bundle
import android.util.Size
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.animation.core.*
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.text.selection.TextSelectionColors
import androidx.compose.foundation.text.selection.LocalTextSelectionColors
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size as ComposeSize
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.google.zxing.BarcodeFormat
import com.google.zxing.BinaryBitmap
import com.google.zxing.DecodeHintType
import com.google.zxing.MultiFormatReader
import com.google.zxing.PlanarYUVLuminanceSource
import com.google.zxing.common.HybridBinarizer
import com.google.zxing.common.GlobalHistogramBinarizer
import kotlinx.coroutines.launch
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.cos
import kotlin.math.sin


private fun decodeQrCode(
    imageProxy: ImageProxy,
    reader: MultiFormatReader
): String? {
    val width = imageProxy.width
    val height = imageProxy.height
    val plane = imageProxy.planes[0]
    val buffer = plane.buffer
    val rowStride = plane.rowStride
    val pixelStride = plane.pixelStride
    val base = buffer.position()

    val yBytes = ByteArray(width * height)

    for (y in 0 until height) {
        for (x in 0 until width) {
            yBytes[y * width + x] =
                buffer.get(base + y * rowStride + x * pixelStride)
        }
    }

    val rotation = imageProxy.imageInfo.rotationDegrees
    val rotatedWidth = if (rotation == 90 || rotation == 270) height else width
    val rotatedHeight = if (rotation == 90 || rotation == 270) width else height

    val rotated = if (rotation == 0) {
        yBytes
    } else {
        ByteArray(yBytes.size).also { output ->
            for (y in 0 until height) {
                for (x in 0 until width) {
                    val (dx, dy) = when (rotation) {
                        90 -> height - 1 - y to x
                        180 -> width - 1 - x to height - 1 - y
                        270 -> y to width - 1 - x
                        else -> x to y
                    }
                    output[dy * rotatedWidth + dx] = yBytes[y * width + x]
                }
            }
        }
    }

    return try {
        val luminance = PlanarYUVLuminanceSource(
            rotated,
            rotatedWidth,
            rotatedHeight,
            0,
            0,
            rotatedWidth,
            rotatedHeight,
            false
        )

        val sources = listOf(
            luminance,
            com.google.zxing.InvertedLuminanceSource(luminance)
        )

        for (source in sources) {
            try {
                return reader.decodeWithState(
                    BinaryBitmap(HybridBinarizer(source))
                ).text
            } catch (_: Exception) {
                reader.reset()
            }

            try {
                return reader.decodeWithState(
                    BinaryBitmap(
                        com.google.zxing.common.GlobalHistogramBinarizer(source)
                    )
                ).text
            } catch (_: Exception) {
                reader.reset()
            }
        }

        null
    } finally {
        reader.reset()
    }
}
private fun measureTcpLatency(server: String, port: Int): Long? {
    return try {
        java.net.Socket().use { socket ->
            val start = System.nanoTime()
            socket.connect(
                java.net.InetSocketAddress(server, port),
                2500
            )
            ((System.nanoTime() - start) / 1_000_000L).coerceAtLeast(1L)
        }
    } catch (_: Exception) {
        null
    }
}
private object NebulaColors {
    val background = Color(0xFF070B1B)
    val panel = Color(0xFF101A32)
    val panelLight = Color(0xFF152440)
    val cyan = Color(0xFF20D9FF)
    val blue = Color(0xFF258BFF)
    val purple = Color(0xFF9B5CFF)
    val green = Color(0xFF7CFF58)
    val white = Color(0xFFEAF7FF)
    val muted = Color(0xFF8DA8C8)
}

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            MaterialTheme {
                NebulaApp()
            }
        }
    }
}

data class NebulaProfile(
    val pqv: String = "",
    val rawLink: String,
    val name: String,
    val protocol: String,
    val server: String,
    val port: Int,
    val uuid: String = "",
    val password: String = "",
    val obfs: String = "",
    val obfsPassword: String = "",
    val alpn: List<String> = emptyList(),
    val method: String = "",
    val security: String = "",
    val sni: String = "",
    val fingerprint: String = "",
    val allowInsecure: Boolean = false,
    val publicKey: String = "",
    val shortId: String = "",
    val spiderX: String = "",
    val flow: String = "",
    val encryption: String = "none",
    val network: String = "tcp",
    val path: String = "",
    val serviceName: String = "",
    val hostHeader: String = "",
    val remark: String = ""
)

fun parseProfile(link: String): NebulaProfile? {
    return try {
        val cleanLink = link.trim()

        val protocol = when {
            cleanLink.startsWith("vless://", true) -> "VLESS"
            cleanLink.startsWith("hysteria2://", true) -> "HYSTERIA 2"
            cleanLink.startsWith("hy2://", true) -> "HYSTERIA 2"
            else -> return null
        }

        val uri = Uri.parse(cleanLink)
        val host = uri.host ?: return null
        val port = uri.port

        if (port !in 1..65535) return null

        val userInfo = uri.userInfo.orEmpty()

        val name = uri.fragment
            ?.takeIf { it.isNotBlank() }
            ?.let { Uri.decode(it) }
            ?: "$protocol - $host"

        val security = uri.getQueryParameter("security")
            ?: if (protocol == "HYSTERIA 2") "tls" else "none"

        val sni = uri.getQueryParameter("sni")
            ?: uri.getQueryParameter("peer")
            ?: ""

        val allowInsecure = listOf(
            uri.getQueryParameter("insecure"),
            uri.getQueryParameter("allowInsecure")
        ).any {
            it == "1" || it.equals("true", ignoreCase = true)
        }

        val encryption = uri.getQueryParameter("encryption")
            ?.takeIf { it.isNotBlank() } ?: "none"

        NebulaProfile(
            pqv = uri.getQueryParameter("pqv") ?: "",
            rawLink = cleanLink,
            name = name,
            protocol = protocol,
            server = host,
            port = port,
            uuid = if (protocol == "VLESS") userInfo else "",
            password = if (protocol == "HYSTERIA 2") {
                userInfo.substringAfterLast(':')
            } else "",
            obfs = uri.getQueryParameter("obfs") ?: "",
            obfsPassword = uri.getQueryParameter("obfs-password") ?: "",
            alpn = uri.getQueryParameter("alpn")
                ?.split(",")
                ?.map { it.trim() }
                ?.filter { it.isNotEmpty() }
                ?: emptyList(),
            security = security,
            sni = sni,
            fingerprint = uri.getQueryParameter("fp") ?: "",
            allowInsecure = allowInsecure,
            publicKey = uri.getQueryParameter("pbk") ?: "",
            shortId = uri.getQueryParameter("sid") ?: "",
            spiderX = uri.getQueryParameter("spx") ?: "",
            flow = uri.getQueryParameter("flow") ?: "",
            encryption = encryption,
            network = uri.getQueryParameter("type") ?: "tcp",
            path = uri.getQueryParameter("path") ?: "",
            serviceName = uri.getQueryParameter("serviceName") ?: "",
            hostHeader = uri.getQueryParameter("host") ?: "",
            remark = uri.getQueryParameter("remarks") ?: ""
        )
    } catch (_: Exception) {
        null
    }
}

// --------------------------------------------------
// MAIN APP
// --------------------------------------------------

@Composable
fun NebulaApp() {
    var selectedTab by remember { mutableStateOf(NebulaTab.HOME) }


    val context = LocalContext.current


    DisposableEffect(context) {

        val receiver = object : BroadcastReceiver() {
            override fun onReceive(
                context: Context?,
                intent: Intent?
            ) {
                if (intent?.action != VpnConnectionState.ACTION_STATE_CHANGED) {
                    return
                }

                if (intent.hasExtra(VpnConnectionState.EXTRA_CONNECTED)) {
                    val isConnected = intent.getBooleanExtra(
                        VpnConnectionState.EXTRA_CONNECTED,
                        false
                    )

                    val error = intent.getStringExtra(
                        VpnConnectionState.EXTRA_ERROR
                    )

                    when {
                        isConnected -> VpnConnectionState.setConnected()
                        error != null -> VpnConnectionState.setError(error)
                        else -> VpnConnectionState.setDisconnected()
                    }
                }

                if (
                    intent.hasExtra(VpnConnectionState.EXTRA_DOWNLOAD_RATE) ||
                    intent.hasExtra(VpnConnectionState.EXTRA_UPLOAD_RATE)
                ) {
                    VpnConnectionState.setTraffic(
                        intent.getLongExtra(
                            VpnConnectionState.EXTRA_DOWNLOAD_RATE,
                            VpnConnectionState.downloadBytesPerSecond
                        ),
                        intent.getLongExtra(
                            VpnConnectionState.EXTRA_UPLOAD_RATE,
                            VpnConnectionState.uploadBytesPerSecond
                        )
                    )
                }
            }
        }

        ContextCompat.registerReceiver(
            context,
            receiver,
            IntentFilter(VpnConnectionState.ACTION_STATE_CHANGED),
            ContextCompat.RECEIVER_NOT_EXPORTED
        )

        onDispose {
            context.unregisterReceiver(receiver)
        }
    }

    val connected = VpnConnectionState.connected
    val errorMessage = VpnConnectionState.errorMessage
    val downloadBytesPerSecond = VpnConnectionState.downloadBytesPerSecond
    val uploadBytesPerSecond = VpnConnectionState.uploadBytesPerSecond


    val prefs = remember {
        context.getSharedPreferences(
            "nebula_settings",
            Context.MODE_PRIVATE
        )
    }

    var autoConnect by remember {
        mutableStateOf(prefs.getBoolean("auto_connect", true))
    }

    var ipv6Enabled by remember {
        mutableStateOf(prefs.getBoolean("ipv6_enabled", true))
    }

    val autoConnectAtLaunch = remember {
        prefs.getBoolean("auto_connect", true)
    }

    var autoConnectAttempted by remember {
        mutableStateOf(false)
    }


    var favoriteServers: Set<String> by remember {
        mutableStateOf(
            prefs.getStringSet("favorite_servers", emptySet())
                ?.toSet() ?: emptySet()
        )
    }

    var manualProfileLinks: Set<String> by remember {
        mutableStateOf(
            prefs.getStringSet("imported_profiles", emptySet())
                ?.toSet() ?: emptySet()
        )
    }

    var profiles: List<NebulaProfile> by remember {
        mutableStateOf(
            (
                manualProfileLinks.mapNotNull { parseProfile(it) } +
                SubscriptionRepository.getAll(context)
                    .flatMap { it.profileLinks }
                    .mapNotNull { parseProfile(it) }
            ).distinctBy { it.rawLink }
        )
    }

    var subscriptions: List<NebulaSubscription> by remember {
        mutableStateOf(SubscriptionRepository.getAll(context))
    }

    var selectedProfileLink by remember {
        mutableStateOf(
            prefs.getString("selected_profile", null)
        )
    }

    var serverLatencies: Map<String, Long?> by remember {
        mutableStateOf(emptyMap())
    }
    var pendingVpnConfig by remember {
        mutableStateOf<String?>(null)
    }
    var activeUrlTestToken by remember { mutableStateOf<String?>(null) }
    var activeUrlTestProfileLink by remember { mutableStateOf<String?>(null) }
    var completedUrlTestToken by remember { mutableStateOf<String?>(null) }

    DisposableEffect(context) {
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context?, intent: Intent?) {
                if (intent?.action != NebulaVpnService.ACTION_URL_TEST_RESULT) return

                val token = intent.getStringExtra(
                    NebulaVpnService.EXTRA_URL_TEST_TOKEN
                ) ?: return

                if (token != activeUrlTestToken) return

                val link = activeUrlTestProfileLink ?: return
                val latency = intent.getIntExtra("latency_ms", -1)
                val error = intent.getStringExtra("error").orEmpty()
                val inconclusive = intent.getBooleanExtra("inconclusive", false)
                val done = intent.getBooleanExtra("done", false)

                if (latency >= 0 && error.isBlank() && !inconclusive) {
                    serverLatencies = serverLatencies + (link to latency.toLong())
                }

                if (done) {
                    if (!serverLatencies.containsKey(link)) {
                        serverLatencies = serverLatencies + (link to null)
                    }
                    completedUrlTestToken = token
                }
            }
        }

        ContextCompat.registerReceiver(
            context,
            receiver,
            IntentFilter(NebulaVpnService.ACTION_URL_TEST_RESULT),
            ContextCompat.RECEIVER_NOT_EXPORTED
        )

        onDispose {
            context.unregisterReceiver(receiver)
        }
    }


    // Р В Р’В Р Р†Р вЂљРІР‚СњР В Р’В Р вЂ™Р’В°Р В Р’В Р РЋРІР‚вЂќР В Р Р‹Р РЋРІР‚СљР В Р Р‹Р В РЎвЂњР В Р’В Р РЋРІР‚Сњ Android VPN Service.
    fun startVpnService(config: String) {
        try {
            VpnConnectionState.clearError()

            val intent = Intent(context, NebulaVpnService::class.java).apply {
                action = NebulaVpnService.ACTION_START
                putExtra(NebulaVpnService.EXTRA_CONFIG, config)
                putExtra(
                    NebulaVpnService.EXTRA_IPV6_ENABLED,
                    context.getSharedPreferences(
                        "nebula_settings",
                        android.content.Context.MODE_PRIVATE
                    ).getBoolean("ipv6_enabled", true)
                )
            }

            ContextCompat.startForegroundService(context, intent)
        } catch (e: Exception) {
            VpnConnectionState.setError(
                e.message ?: "Could not start VPN service"
            )
        }
    }

    // Android Р В Р’В Р В РІР‚В Р В Р Р‹Р Р†Р вЂљРІвЂћвЂ“Р В Р’В Р вЂ™Р’В·Р В Р Р‹Р Р†Р вЂљРІвЂћвЂ“Р В Р’В Р В РІР‚В Р В Р’В Р вЂ™Р’В°Р В Р’В Р вЂ™Р’ВµР В Р Р‹Р Р†Р вЂљРЎв„ў Р В Р Р‹Р В Р Р‰Р В Р Р‹Р Р†Р вЂљРЎв„ўР В Р’В Р РЋРІР‚СћР В Р Р‹Р Р†Р вЂљРЎв„ў callback Р В Р’В Р РЋРІР‚вЂќР В Р’В Р РЋРІР‚СћР В Р Р‹Р В РЎвЂњР В Р’В Р вЂ™Р’В»Р В Р’В Р вЂ™Р’Вµ Р В Р Р‹Р В РЎвЂњР В Р’В Р РЋРІР‚ВР В Р Р‹Р В РЎвЂњР В Р Р‹Р Р†Р вЂљРЎв„ўР В Р’В Р вЂ™Р’ВµР В Р’В Р РЋР’ВР В Р’В Р В РІР‚В¦Р В Р’В Р РЋРІР‚СћР В Р’В Р РЋРІР‚вЂњР В Р’В Р РЋРІР‚Сћ Р В Р’В Р вЂ™Р’В·Р В Р’В Р вЂ™Р’В°Р В Р’В Р РЋРІР‚вЂќР В Р Р‹Р В РІР‚С™Р В Р’В Р РЋРІР‚СћР В Р Р‹Р В РЎвЂњР В Р’В Р вЂ™Р’В° VPN-Р В Р Р‹Р В РІР‚С™Р В Р’В Р вЂ™Р’В°Р В Р’В Р вЂ™Р’В·Р В Р Р‹Р В РІР‚С™Р В Р’В Р вЂ™Р’ВµР В Р Р‹Р Р†РІР‚С™Р’В¬Р В Р’В Р вЂ™Р’ВµР В Р’В Р В РІР‚В¦Р В Р’В Р РЋРІР‚ВР В Р Р‹Р В Р РЏ.
    val vpnPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) { result ->

        val config = pendingVpnConfig
        pendingVpnConfig = null

        if (
            result.resultCode == Activity.RESULT_OK &&
            config != null
        ) {
            startVpnService(config)
        } else {
            VpnConnectionState.setError(
                "VPN permission was not granted"
            )
        }
    }

    // Р В Р’В Р РЋРІР‚С”Р В Р’В Р вЂ™Р’В±Р В Р Р‹Р В РІР‚С™Р В Р’В Р вЂ™Р’В°Р В Р’В Р вЂ™Р’В±Р В Р’В Р РЋРІР‚СћР В Р Р‹Р Р†Р вЂљРЎв„ўР В Р’В Р РЋРІР‚СњР В Р’В Р вЂ™Р’В° Р В Р’В Р В РІР‚В¦Р В Р’В Р вЂ™Р’В°Р В Р’В Р вЂ™Р’В¶Р В Р’В Р вЂ™Р’В°Р В Р Р‹Р Р†Р вЂљРЎв„ўР В Р’В Р РЋРІР‚ВР В Р Р‹Р В Р РЏ Р В Р Р‹Р Р†Р вЂљР’В Р В Р’В Р вЂ™Р’ВµР В Р’В Р В РІР‚В¦Р В Р Р‹Р Р†Р вЂљРЎв„ўР В Р Р‹Р В РІР‚С™Р В Р’В Р вЂ™Р’В°Р В Р’В Р вЂ™Р’В»Р В Р Р‹Р В Р вЂ°Р В Р’В Р В РІР‚В¦Р В Р’В Р РЋРІР‚СћР В Р’В Р Р†РІР‚С›РІР‚вЂњ Р В Р’В Р РЋРІР‚СњР В Р’В Р В РІР‚В¦Р В Р’В Р РЋРІР‚СћР В Р’В Р РЋРІР‚вЂќР В Р’В Р РЋРІР‚СњР В Р’В Р РЋРІР‚В.
    fun handleVpnButton() {
        

        if (connected) {
            
            try {
                val intent = Intent(
                    context,
                    NebulaVpnService::class.java
                ).apply {
                    action = NebulaVpnService.ACTION_STOP
                }

                VpnPermissionManager.stopVpnService(context)

            } catch (e: Exception) {
                VpnConnectionState.setError(
                    e.message ?: "Could not stop VPN"
                )
            }

            return
        }

        val profile = profiles.firstOrNull {
            it.rawLink == selectedProfileLink
        }

        

        if (profile == null) {
            VpnConnectionState.setError(
                "Import and select a VPN profile first"
            )
            return
        }

        // Р В Р’В Р РЋРІР‚С”Р В Р’В Р РЋРІР‚вЂќР В Р Р‹Р В РІР‚С™Р В Р’В Р вЂ™Р’ВµР В Р’В Р СћРІР‚ВР В Р’В Р вЂ™Р’ВµР В Р’В Р вЂ™Р’В»Р В Р Р‹Р В Р РЏР В Р’В Р вЂ™Р’ВµР В Р’В Р РЋР’В Р В Р’В Р СћРІР‚ВР В Р’В Р В РІР‚В Р В Р’В Р РЋРІР‚ВР В Р’В Р вЂ™Р’В¶Р В Р’В Р РЋРІР‚СћР В Р’В Р РЋРІР‚Сњ.

        val config = profile.rawLink

        VpnConnectionState.clearError()

        val permissionIntent = VpnService.prepare(context)

        if (permissionIntent != null) {
            pendingVpnConfig = config
            vpnPermissionLauncher.launch(permissionIntent)
        } else {
            startVpnService(config)
        }


        VpnConnectionState.clearError()

    }

    val selectedProfile = profiles.firstOrNull { it.rawLink == selectedProfileLink }

    LaunchedEffect(profiles, selectedTab) {
        while (selectedTab == NebulaTab.SERVERS && profiles.isNotEmpty()) {
            for (profile in profiles) {
                val token = java.util.UUID.randomUUID().toString()

                activeUrlTestToken = token
                activeUrlTestProfileLink = profile.rawLink

                try {
                    val testIntent = Intent(
                        context,
                        NebulaVpnService::class.java
                    ).apply {
                        action = NebulaVpnService.ACTION_URL_TEST
                        putExtra(
                            NebulaVpnService.EXTRA_URL_TEST_PROFILE,
                            profile.rawLink
                        )
                        putExtra(
                            NebulaVpnService.EXTRA_URL_TEST_TOKEN,
                            token
                        )
                    }

                    ContextCompat.startForegroundService(context, testIntent)

                    var waitedMs = 0
                    while (completedUrlTestToken != token && waitedMs < 15000) {
                        kotlinx.coroutines.delay(50)
                        waitedMs += 50
                    }

                    if (completedUrlTestToken != token) {
                        serverLatencies = serverLatencies + (profile.rawLink to null)
                    }
                } catch (e: kotlinx.coroutines.CancellationException) {
                    throw e
                } catch (_: Exception) {
                    serverLatencies = serverLatencies + (profile.rawLink to null)
                } finally {
                    activeUrlTestToken = null
                    activeUrlTestProfileLink = null
                }
            }

            kotlinx.coroutines.delay(15000)
        }
    }
    LaunchedEffect(profiles) {
        if (profiles.none { it.rawLink == selectedProfileLink }) {
            selectedProfileLink = profiles.firstOrNull()?.rawLink

            prefs.edit()
                .putString("selected_profile", selectedProfileLink)
                .apply()
        }
    }

    LaunchedEffect(profiles, selectedProfileLink) {
        if (autoConnectAttempted) return@LaunchedEffect

        if (profiles.isEmpty()) {
            autoConnectAttempted = true
            return@LaunchedEffect
        }

        val profile = profiles.firstOrNull {
            it.rawLink == selectedProfileLink
        } ?: return@LaunchedEffect

        autoConnectAttempted = true

        if (autoConnectAtLaunch && !connected) {
            val permissionIntent = VpnService.prepare(context)

            if (permissionIntent != null) {
                pendingVpnConfig = profile.rawLink
                vpnPermissionLauncher.launch(permissionIntent)
            } else {
                startVpnService(profile.rawLink)
            }
        }
    }


    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(NebulaColors.background)
    ) {
        CosmicBackground()

        Column(modifier = Modifier.fillMaxSize()) {
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
            ) {
                when (selectedTab) {

                    NebulaTab.HOME -> HomeScreen(
                        connected = connected,
                        selectedProfile = selectedProfile,
                        errorMessage = errorMessage,
                        downloadBytesPerSecond = downloadBytesPerSecond,
                        uploadBytesPerSecond = uploadBytesPerSecond,
                        onConnect = {
                            handleVpnButton()
                        }
                    )

                    NebulaTab.SERVERS -> ServersScreen(
                        profiles = profiles,
                        serverLatencies = serverLatencies,
                        selectedProfileLink = selectedProfileLink,
                        favoriteServers = favoriteServers,
                        subscriptions = subscriptions,
                        manualProfileLinks = manualProfileLinks,

                        onServerSelected = { profile ->
                            val shouldReconnect =
                                connected && profile.rawLink != selectedProfileLink

                            selectedProfileLink = profile.rawLink

                            prefs.edit()
                                .putString("selected_profile", profile.rawLink)
                                .apply()

                            if (shouldReconnect) {
                                startVpnService(profile.rawLink)
                            }
                        },
                        onFavoriteClick = { profileLink ->
                            val updated = favoriteServers.toMutableSet()

                            if (profileLink in updated) {
                                updated.remove(profileLink)
                            } else {
                                updated.add(profileLink)
                            }

                            favoriteServers = updated

                            prefs.edit()
                                .putStringSet("favorite_servers", updated)
                                .apply()
                        },
                        onProfileRemoved = { profile, subscriptionId ->
                            if (subscriptionId != null) {
                                SubscriptionRepository.removeProfileFromSubscription(
                                    context,
                                    subscriptionId,
                                    profile.rawLink
                                )
                                subscriptions = SubscriptionRepository.getAll(context)
                            } else {
                                manualProfileLinks = manualProfileLinks - profile.rawLink
                            }

                            profiles = (
                                manualProfileLinks.mapNotNull { parseProfile(it) } +
                                subscriptions.flatMap { it.profileLinks }
                                    .mapNotNull { parseProfile(it) }
                            ).distinctBy { it.rawLink }

                            if (selectedProfileLink == profile.rawLink) {
                                selectedProfileLink = profiles.firstOrNull()?.rawLink
                                prefs.edit()
                                    .putString("selected_profile", selectedProfileLink)
                                    .apply()
                            }

                            prefs.edit()
                                .putStringSet("imported_profiles", manualProfileLinks)
                                .apply()
                        },
                        importContent = {
                    ImportScreen(

                        profiles = profiles,
                        manualProfileLinks = manualProfileLinks,

                        onProfilesKept = { links ->
                            val updatedManualLinks = manualProfileLinks + links
                            manualProfileLinks = updatedManualLinks
                            prefs.edit()
                                .putStringSet("imported_profiles", updatedManualLinks)
                                .apply()
                        },

                        selectedProfileLink = selectedProfileLink,
                        subscriptions = subscriptions,
                        onSubscriptionsChanged = { updated ->
                            subscriptions = updated

                            profiles = (
                                manualProfileLinks.mapNotNull { parseProfile(it) } +
                                updated.flatMap { it.profileLinks }
                                    .mapNotNull { parseProfile(it) }
                            ).distinctBy { it.rawLink }

                            if (profiles.none { it.rawLink == selectedProfileLink }) {
                                selectedProfileLink = profiles.firstOrNull()?.rawLink
                                prefs.edit()
                                    .putString("selected_profile", selectedProfileLink)
                                    .apply()
                            }
                        },

                        onProfileSelected = { profile ->
                            selectedProfileLink = profile.rawLink

                            prefs.edit()
                                .putString("selected_profile", profile.rawLink)
                                .apply()

                            VpnConnectionState.clearError()
                        },

                        onProfileAdded = { profile ->
                            val updatedManualLinks = manualProfileLinks + profile.rawLink
                            manualProfileLinks = updatedManualLinks

                            if (profiles.none { it.rawLink == profile.rawLink }) {
                                profiles = profiles + profile
                            }

                            if (selectedProfileLink == null) {
                                selectedProfileLink = profile.rawLink
                                prefs.edit()
                                    .putString("selected_profile", profile.rawLink)
                                    .apply()
                            }

                            prefs.edit()
                                .putStringSet("imported_profiles", updatedManualLinks)
                                .apply()
                        },

                        onProfileRemoved = { profile, _ ->
                            val updatedManualLinks = manualProfileLinks - profile.rawLink
                            manualProfileLinks = updatedManualLinks

                            profiles = (
                                updatedManualLinks.mapNotNull { parseProfile(it) } +
                                subscriptions.flatMap { it.profileLinks }
                                    .mapNotNull { parseProfile(it) }
                            ).distinctBy { it.rawLink }

                            if (selectedProfileLink == profile.rawLink) {
                                selectedProfileLink = profiles.firstOrNull()?.rawLink
                                prefs.edit()
                                    .putString("selected_profile", selectedProfileLink)
                                    .apply()
                            }

                            prefs.edit()
                                .putStringSet("imported_profiles", updatedManualLinks)
                                .apply()
                        }
                    ,
                        embedded = true
                    )
                        })
                    NebulaTab.IMPORT -> ImportScreen(
                        profiles = profiles,
                        manualProfileLinks = manualProfileLinks,

                        onProfilesKept = { links ->
                            val updatedManualLinks = manualProfileLinks + links
                            manualProfileLinks = updatedManualLinks
                            prefs.edit()
                                .putStringSet("imported_profiles", updatedManualLinks)
                                .apply()
                        },

                        selectedProfileLink = selectedProfileLink,
                        subscriptions = subscriptions,
                        onSubscriptionsChanged = { updated ->
                            subscriptions = updated

                            profiles = (
                                manualProfileLinks.mapNotNull { parseProfile(it) } +
                                updated.flatMap { it.profileLinks }
                                    .mapNotNull { parseProfile(it) }
                            ).distinctBy { it.rawLink }

                            if (profiles.none { it.rawLink == selectedProfileLink }) {
                                selectedProfileLink = profiles.firstOrNull()?.rawLink
                                prefs.edit()
                                    .putString("selected_profile", selectedProfileLink)
                                    .apply()
                            }
                        },

                        onProfileSelected = { profile ->
                            selectedProfileLink = profile.rawLink

                            prefs.edit()
                                .putString("selected_profile", profile.rawLink)
                                .apply()

                            VpnConnectionState.clearError()
                        },

                        onProfileAdded = { profile ->
                            val updatedManualLinks = manualProfileLinks + profile.rawLink
                            manualProfileLinks = updatedManualLinks

                            if (profiles.none { it.rawLink == profile.rawLink }) {
                                profiles = profiles + profile
                            }

                            if (selectedProfileLink == null) {
                                selectedProfileLink = profile.rawLink
                                prefs.edit()
                                    .putString("selected_profile", profile.rawLink)
                                    .apply()
                            }

                            prefs.edit()
                                .putStringSet("imported_profiles", updatedManualLinks)
                                .apply()
                        },

                        onProfileRemoved = { profile, _ ->
                            val updatedManualLinks = manualProfileLinks - profile.rawLink
                            manualProfileLinks = updatedManualLinks

                            profiles = (
                                updatedManualLinks.mapNotNull { parseProfile(it) } +
                                subscriptions.flatMap { it.profileLinks }
                                    .mapNotNull { parseProfile(it) }
                            ).distinctBy { it.rawLink }

                            if (selectedProfileLink == profile.rawLink) {
                                selectedProfileLink = profiles.firstOrNull()?.rawLink
                                prefs.edit()
                                    .putString("selected_profile", selectedProfileLink)
                                    .apply()
                            }

                            prefs.edit()
                                .putStringSet("imported_profiles", updatedManualLinks)
                                .apply()
                        }
                    )

                    NebulaTab.SETTINGS -> SettingsScreen(
                        autoConnect = autoConnect,
                        onAutoConnectChange = { enabled ->
                            autoConnect = enabled
                            prefs.edit()
                                .putBoolean("auto_connect", enabled)
                                .apply()
                        },
                        ipv6Enabled = ipv6Enabled,
                        onIpv6Change = { enabled ->
                            ipv6Enabled = enabled
                            prefs.edit()
                                .putBoolean("ipv6_enabled", enabled)
                                .apply()

                            if (connected) {
                                selectedProfileLink?.let { profileLink ->
                                    startVpnService(profileLink)
                                }
                            }
                        }
                    )
                }
            }

            BottomNavigation(
                selected = selectedTab,
                onSelect = { selectedTab = it }
            )
        }
    }
}

enum class NebulaTab {
    HOME, SERVERS, IMPORT, SETTINGS
}

// --------------------------------------------------
// COSMIC BACKGROUND
// --------------------------------------------------

@Composable
fun CosmicBackground() {
    val drift1 = 0.5f
    val drift2 = 0.5f
    val stars = 0.65f

    Canvas(modifier = Modifier.fillMaxSize()) {
        val w = size.width
        val h = size.height

        drawRect(
            brush = Brush.verticalGradient(
                colors = listOf(
                    Color(0xFF080D22),
                    Color(0xFF080F24),
                    Color(0xFF060A18)
                )
            )
        )

        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(
                    Color(0x6630AFFF),
                    Color(0x33205DCC),
                    Color.Transparent
                ),
                center = Offset(w * (0.18f + drift1 * 0.18f), h * 0.25f),
                radius = w * 0.85f
            ),
            radius = w * 0.85f,
            center = Offset(w * (0.18f + drift1 * 0.18f), h * 0.25f)
        )

        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(
                    Color(0x559B5CFF),
                    Color(0x332D46B9),
                    Color.Transparent
                ),
                center = Offset(w * (0.85f - drift2 * 0.2f), h * 0.48f),
                radius = w * 0.8f
            ),
            radius = w * 0.8f,
            center = Offset(w * (0.85f - drift2 * 0.2f), h * 0.48f)
        )

        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(
                    Color(0x4430E9E0),
                    Color(0x2220A8C9),
                    Color.Transparent
                ),
                center = Offset(w * (0.5f + drift2 * 0.12f), h * 0.83f),
                radius = w * 0.72f
            ),
            radius = w * 0.72f,
            center = Offset(w * (0.5f + drift2 * 0.12f), h * 0.83f)
        )

        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(Color(0x1820D9FF), Color.Transparent),
                center = Offset(w * 0.5f, h * 0.48f),
                radius = w * 0.65f
            ),
            radius = w * 0.65f,
            center = Offset(w * 0.5f, h * 0.48f)
        )

        val starPositions = listOf(
            0.08f to 0.12f, 0.25f to 0.08f,
            0.72f to 0.13f, 0.91f to 0.22f,
            0.13f to 0.37f, 0.84f to 0.39f,
            0.34f to 0.52f, 0.68f to 0.61f,
            0.11f to 0.72f, 0.91f to 0.78f,
            0.46f to 0.91f, 0.76f to 0.94f,
            0.56f to 0.19f, 0.39f to 0.29f,
            0.95f to 0.53f, 0.05f to 0.56f
        )

        starPositions.forEachIndexed { index, point ->
            val alpha = 0.65f
            val radius = if (index % 4 == 0) 2.2f else 1.3f

            drawCircle(
                color = Color(0xFFBDEFFF).copy(alpha = alpha),
                radius = radius,
                center = Offset(w * point.first, h * point.second)
            )
        }
    }
}
// --------------------------------------------------
// HOME SCREEN
// --------------------------------------------------

private fun formatTrafficRate(bytesPerSecond: Long): Pair<String, String> {
    return when {
        bytesPerSecond >= 1024L * 1024L ->
            String.format(
                java.util.Locale.US,
                "%.2f",
                bytesPerSecond / (1024.0 * 1024.0)
            ) to "MB/s"

        bytesPerSecond >= 1024L ->
            String.format(
                java.util.Locale.US,
                "%.1f",
                bytesPerSecond / 1024.0
            ) to "KB/s"

        else -> bytesPerSecond.toString() to "B/s"
    }
}
@Composable
fun HomeScreen(
    connected: Boolean,
    selectedProfile: NebulaProfile?,
    errorMessage: String?,
    downloadBytesPerSecond: Long,
    uploadBytesPerSecond: Long,
    onConnect: () -> Unit
) {
    val downloadRate = formatTrafficRate(downloadBytesPerSecond)
    val uploadRate = formatTrafficRate(uploadBytesPerSecond)
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 22.dp)
            .padding(top = 54.dp, bottom = 22.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(
            text = "NEBULA",
            fontSize = 31.sp,
            fontWeight = FontWeight.ExtraBold,
            letterSpacing = 7.sp,
            color = NebulaColors.white
        )

        Spacer(modifier = Modifier.height(38.dp))

        NebulaLightning(
            connected = connected,
            onClick = onConnect
        )

        Spacer(modifier = Modifier.height(18.dp))

        Text(
            text = if (connected) "CONNECTED" else "TAP TO CONNECT",
            fontSize = 13.sp,
            letterSpacing = 3.sp,
            fontWeight = FontWeight.Bold,
            color = if (connected) {
                NebulaColors.green
            } else {
                NebulaColors.cyan
            }
        )

        if (!errorMessage.isNullOrBlank()) {
            Spacer(modifier = Modifier.height(12.dp))

            Text(
                text = errorMessage,
                color = Color(0xFFFF7777),
                fontSize = 13.sp,
                textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                modifier = Modifier.padding(horizontal = 12.dp)
            )
        }

        Spacer(modifier = Modifier.height(22.dp))

        Panel {
            Column(modifier = Modifier.padding(17.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        modifier = Modifier
                            .size(38.dp)
                            .clip(CircleShape)
                            .background(Color(0x2220D9FF)),
                        contentAlignment = Alignment.Center
                    ) {
                        Text("\uD83C\uDF10", fontSize = 23.sp, color = NebulaColors.cyan)
                    }

                    Spacer(modifier = Modifier.width(12.dp))

                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            "CURRENT SERVER",
                            fontSize = 12.sp,
                            letterSpacing = 1.5.sp,
                            color = NebulaColors.muted
                        )

                        Spacer(modifier = Modifier.height(5.dp))

                        Text(
                            selectedProfile?.name ?: "No profile selected",
                            fontSize = 14.sp,
                            color = NebulaColors.white,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            softWrap = false
                        )

                        if (selectedProfile != null) {
                            Spacer(modifier = Modifier.height(5.dp))

                            Text(
                                selectedProfile.protocol,
                                color = NebulaColors.cyan,
                                fontSize = 11.sp,
                                letterSpacing = 1.sp
                            )

                            Spacer(modifier = Modifier.height(3.dp))

                            Text(
                                "${selectedProfile.server}:${selectedProfile.port}",
                                color = NebulaColors.muted,
                                fontSize = 12.sp,
                                maxLines = 1
                            )
                        }
                    }

                }


            }
        }

        Spacer(modifier = Modifier.height(6.dp))

        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            InfoTile(
                modifier = Modifier.weight(1f).height(104.dp),
                title = "DOWNLOAD",
                value = downloadRate.first,
                unit = downloadRate.second,
                icon = "\u2193"
            )

            InfoTile(
                modifier = Modifier.weight(1f).height(104.dp),
                title = "UPLOAD",
                value = uploadRate.first,
                unit = uploadRate.second,
                icon = "\u2191"
            )
        }

        Spacer(modifier = Modifier.height(15.dp))

        Text(
            text = "ENCRYPTED  \u2022  PRIVATE  \u2022  SECURE",
            fontSize = 10.sp,
            letterSpacing = 1.6.sp,
            color = NebulaColors.muted
        )
    }
}

// --------------------------------------------------
// NEON CONNECT BUTTON
// --------------------------------------------------

@Composable
fun NebulaLightning(
    connected: Boolean,
    onClick: () -> Unit
) {
    val context = LocalContext.current


    val pulse = 1f
    val rotation = 0f
    val impulse = 0.5f
    val tapPulse = remember { Animatable(1f) }
    val scope = rememberCoroutineScope()

    val mainColor = if (connected) NebulaColors.green else NebulaColors.cyan
    val secondColor = if (connected) Color(0xFF31FFAE) else NebulaColors.purple

    Box(
        modifier = Modifier.size(224.dp),
        contentAlignment = Alignment.Center
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val center = Offset(size.width / 2f, size.height / 2f)
            val radius = size.width * 0.46f

            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(
                        mainColor.copy(alpha = 0.16f * pulse),
                        secondColor.copy(alpha = 0.08f),
                        Color.Transparent
                    ),
                    center = center,
                    radius = radius * 1.65f
                ),
                radius = radius * 1.65f,
                center = center
            )

            drawArc(
                color = mainColor.copy(alpha = 0.18f),
                startAngle = rotation,
                sweepAngle = 245f,
                useCenter = false,
                topLeft = Offset(center.x - radius, center.y - radius),
                size = ComposeSize(radius * 2f, radius * 2f),
                style = Stroke(width = 1.5.dp.toPx())
            )

            drawArc(
                color = secondColor.copy(alpha = 0.55f),
                startAngle = -rotation * 0.65f,
                sweepAngle = 75f,
                useCenter = false,
                topLeft = Offset(center.x - radius * 0.91f, center.y - radius * 0.91f),
                size = ComposeSize(radius * 1.82f, radius * 1.82f),
                style = Stroke(width = 2.dp.toPx())
            )

            val impulseRadius = radius * (0.72f + impulse * 0.43f)

            drawCircle(
                color = mainColor.copy(alpha = (1f - impulse) * 0.34f),
                radius = impulseRadius,
                center = center,
                style = Stroke(width = 2.dp.toPx())
            )

            for (i in 0 until 8) {
                val angle = Math.toRadians((rotation + i * 45f).toDouble())
                val dotRadius = radius * 0.91f

                val point = Offset(
                    center.x + cos(angle).toFloat() * dotRadius,
                    center.y + sin(angle).toFloat() * dotRadius
                )

                drawCircle(
                    color = mainColor.copy(
                        alpha = if (i % 2 == 0) 0.8f else 0.35f
                    ),
                    radius = if (i % 2 == 0) 2.5.dp.toPx() else 1.5.dp.toPx(),
                    center = point
                )
            }
        }

        Box(
            modifier = Modifier
                .size(158.dp)
                .shadow(
                    elevation = 18.dp,
                    shape = CircleShape,
                    clip = false,
                    ambientColor = NebulaColors.cyan.copy(alpha = 0.65f),
                    spotColor = NebulaColors.purple.copy(alpha = 0.55f)
                )
                .background(
                    brush = Brush.radialGradient(
                        colors = listOf(
                            Color(0xFF172E51),
                            Color(0xFF0D1A35),
                            Color(0xFF091329)
                        )
                    ),
                    shape = CircleShape
                )
                .border(
                    width = 1.5.dp,
                    brush = Brush.linearGradient(
                        colors = listOf(
                            Color(0xFF75F0FF),
                            Color(0xFF42BFFF),
                            Color(0xFFB58AFF),
                            Color(0xFF75F0FF)
                        )
                    ),
                    shape = CircleShape
                )
                .graphicsLayer {
                    scaleX = tapPulse.value
                    scaleY = tapPulse.value
                }
                .clip(CircleShape)
                .clickable {
                    

                    scope.launch {
                        tapPulse.snapTo(1f)
                        tapPulse.animateTo(1.09f, tween(150))
                        tapPulse.animateTo(1f, tween(450))
                    }

                    onClick()
                },
            contentAlignment = Alignment.Center
        ) {
            Canvas(modifier = Modifier.size(94.dp)) {
                val path = Path().apply {
                    moveTo(size.width * 0.57f, size.height * 0.04f)
                    lineTo(size.width * 0.23f, size.height * 0.53f)
                    lineTo(size.width * 0.46f, size.height * 0.53f)
                    lineTo(size.width * 0.36f, size.height * 0.96f)
                    lineTo(size.width * 0.78f, size.height * 0.39f)
                    lineTo(size.width * 0.54f, size.height * 0.39f)
                    close()
                }

                drawPath(
                    path = path,
                    color = mainColor.copy(alpha = 0.24f * pulse),
                    style = Stroke(
                        width = 16.dp.toPx(),
                        cap = StrokeCap.Round,
                        join = StrokeJoin.Round
                    )
                )

                drawPath(
                    path = path,
                    brush = Brush.verticalGradient(listOf(mainColor, secondColor)),
                    style = Stroke(
                        width = 4.dp.toPx(),
                        cap = StrokeCap.Round,
                        join = StrokeJoin.Round
                    )
                )

                drawPath(
                    path = path,
                    brush = Brush.verticalGradient(
                        listOf(Color.White, mainColor, secondColor)
                    )
                )
            }
        }
    }
}

// --------------------------------------------------
// SERVERS SCREEN + RADAR
// --------------------------------------------------

@Composable
fun ServersScreen(
    profiles: List<NebulaProfile>,
    serverLatencies: Map<String, Long?>,
    selectedProfileLink: String?,
    favoriteServers: Set<String>,
    subscriptions: List<NebulaSubscription>,
    manualProfileLinks: Set<String>,
    onServerSelected: (NebulaProfile) -> Unit,
    onFavoriteClick: (String) -> Unit,
    onProfileRemoved: (NebulaProfile, String?) -> Unit,
    importContent: @Composable () -> Unit
) {
    var pendingDeleteProfile by remember { mutableStateOf<NebulaProfile?>(null) }
    val context = LocalContext.current

    val pageCount = subscriptions.size + 1
    val pagerState = androidx.compose.foundation.pager.rememberPagerState(
        pageCount = { pageCount }
    )
    val pagerScope = rememberCoroutineScope()


    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 22.dp)
            .padding(top = 52.dp, bottom = 24.dp)
    ) {
        ScreenHeader("SERVERS", "Choose your destination")

        Spacer(modifier = Modifier.height(24.dp))

        Panel {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(18.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                RadarIcon(
                    active = profiles.isNotEmpty(),
                    modifier = Modifier.size(70.dp),
                    sweepDuration = 16250,
                    animate = false,
                    staticAngle = 225f
                )

                Spacer(modifier = Modifier.width(16.dp))

                Column {
                    Text(
                        "PROFILE STATUS",
                        color = NebulaColors.cyan,
                        fontSize = 13.sp,
                        letterSpacing = 1.5.sp
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        if (profiles.isNotEmpty()) "Profiles ready" else "No profiles imported",
                        color = NebulaColors.white,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                    Spacer(modifier = Modifier.height(5.dp))
                    Text(
                        "${profiles.size} profiles available",
                        color = NebulaColors.muted,
                        fontSize = 13.sp
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(22.dp))
        importContent()
        Spacer(modifier = Modifier.height(28.dp))

        Text(
            "AVAILABLE PROFILES",
            color = NebulaColors.muted,
            fontSize = 12.sp,
            letterSpacing = 1.5.sp
        )

        Spacer(modifier = Modifier.height(12.dp))



        val pagerProfiles = remember(subscriptions, manualProfileLinks, favoriteServers) {
            subscriptions.map { subscription ->
                subscription.profileLinks
                    .mapNotNull { parseProfile(it) }
                    .sortedByDescending { it.rawLink in favoriteServers }
            } + listOf(
                manualProfileLinks
                    .mapNotNull { parseProfile(it) }
                    .sortedByDescending { it.rawLink in favoriteServers }
            )
        }

        LaunchedEffect(pageCount) {
            if (pagerState.currentPage >= pageCount) {
                pagerState.scrollToPage(pageCount - 1)
            }
        }

        Column(modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                androidx.compose.material3.IconButton(
                    modifier = Modifier.size(48.dp),
                    onClick = {
                        pagerScope.launch {
                            pagerState.animateScrollToPage(
                                (pagerState.currentPage - 1).coerceAtLeast(0),
                                animationSpec = androidx.compose.animation.core.tween(
                                    durationMillis = 450,
                                    easing = androidx.compose.animation.core.FastOutSlowInEasing
                                )
                            )
                        }
                    },
                    enabled = pagerState.currentPage > 0
                ) {
                    Text(
                        "\u2039",
                        color = if (pagerState.currentPage > 0) NebulaColors.cyan else NebulaColors.muted,
                        fontSize = 30.sp
                    )
                }

                Text(
                    text = if (pagerState.currentPage < subscriptions.size) {
                        "${subscriptions[pagerState.currentPage].name.uppercase()}  \u2022  ${pagerState.currentPage + 1}/$pageCount"
                    } else {
                        "MY SERVERS  \u2022  $pageCount/$pageCount"
                    },
                    modifier = Modifier.weight(1f),
                    color = NebulaColors.muted,
                    fontSize = 12.sp,
                    letterSpacing = 1.5.sp,
                    textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                    maxLines = 1
                )

                androidx.compose.material3.IconButton(
                    modifier = Modifier.size(48.dp),
                    onClick = {
                        pagerScope.launch {
                            pagerState.animateScrollToPage(
                                (pagerState.currentPage + 1).coerceAtMost(pageCount - 1),
                                animationSpec = androidx.compose.animation.core.tween(
                                    durationMillis = 450,
                                    easing = androidx.compose.animation.core.FastOutSlowInEasing
                                )
                            )
                        }
                    },
                    enabled = pagerState.currentPage < pageCount - 1
                ) {
                    Text(
                        "\u203A",
                        color = if (pagerState.currentPage < pageCount - 1) NebulaColors.cyan else NebulaColors.muted,
                        fontSize = 30.sp
                    )
                }
            }

            androidx.compose.foundation.pager.HorizontalPager(
                state = pagerState,
                modifier = Modifier.fillMaxWidth(),
                pageSpacing = 12.dp,
                beyondViewportPageCount = 1,
                verticalAlignment = Alignment.Top
            ) { page ->
                val isManualPage = page == subscriptions.size

                val pageProfiles = pagerProfiles[page]

                val emptyMessage = if (isManualPage) {
                    "No manually imported servers."
                } else {
                    "No servers in this subscription."
                }

                if (pageProfiles.isEmpty()) {
                    Panel {
                        Text(
                            emptyMessage,
                            modifier = Modifier.padding(18.dp),
                            color = NebulaColors.muted,
                            fontSize = 13.sp
                        )
                    }
                } else {
                    Column {
                        pageProfiles.forEach { profile ->
                            androidx.compose.runtime.key(profile.rawLink) {
                                ServerItem(
                                profileName = profile.name,
                                protocol = profile.protocol,
                                serverAddress = "${profile.server}:${profile.port}",
                                rawLink = profile.rawLink,
                                latency = if (!serverLatencies.containsKey(profile.rawLink)) {
                                    "TESTING"
                                } else {
                                    serverLatencies[profile.rawLink]?.let { "$it ms" } ?: "\u2014"
                                },
                                selected = selectedProfileLink == profile.rawLink,
                                favorite = profile.rawLink in favoriteServers,
                                onClick = { onServerSelected(profile) },
                                onFavoriteClick = { onFavoriteClick(profile.rawLink) },
                                onCopyClick = {
                                    val clipboard = context.getSystemService(
                                        Context.CLIPBOARD_SERVICE
                                    ) as android.content.ClipboardManager
                                    clipboard.setPrimaryClip(
                                        android.content.ClipData.newPlainText(
                                            "Nebula profile",
                                            profile.rawLink
                                        )
                                    )
                                },
                                onDeleteClick = { pendingDeleteProfile = profile }
                            )
                                Spacer(modifier = Modifier.height(10.dp))
                            }
                        }
                    }
                }
            }
        }

        Spacer(modifier = Modifier.height(22.dp))

        Text(
            "SUPPORTED PROTOCOLS",
            color = NebulaColors.muted,
            fontSize = 12.sp,
            letterSpacing = 1.5.sp
        )

        Spacer(modifier = Modifier.height(12.dp))
        ImportItem("VLESS", "Modern encrypted proxy protocol")
        Spacer(modifier = Modifier.height(9.dp))
        ImportItem("HYSTERIA 2", "Fast connection over QUIC")
    }

    pendingDeleteProfile?.let { profile ->
        androidx.compose.material3.AlertDialog(
            onDismissRequest = { pendingDeleteProfile = null },
            containerColor = NebulaColors.panel,
            title = {
                Text("DELETE CONFIGURATION", color = NebulaColors.white)
            },
            text = {
                Text(
                    "Delete '${profile.name}'? This action cannot be undone.",
                    color = NebulaColors.muted
                )
            },
            confirmButton = {
                androidx.compose.material3.TextButton(
                    onClick = {
                        onProfileRemoved(profile, subscriptions.getOrNull(pagerState.currentPage)?.id)
                        pendingDeleteProfile = null
                    }
                ) {
                    Text("DELETE", color = Color(0xFFFF7777))
                }
            },
            dismissButton = {
                androidx.compose.material3.TextButton(
                    onClick = { pendingDeleteProfile = null }
                ) {
                    Text("CANCEL", color = NebulaColors.cyan)
                }
            }
        )
    }
}
@Composable
fun RadarIcon(
    active: Boolean,
    modifier: Modifier = Modifier,
    sweepDuration: Int = 16250,
    animate: Boolean = true,
    staticAngle: Float = 135f
) {
    val angle: Float
    val pulse: Float

    if (animate) {
        val transition = rememberInfiniteTransition(label = "radar")

        val animatedAngle by transition.animateFloat(
            initialValue = 0f,
            targetValue = 360f,
            animationSpec = infiniteRepeatable(
                animation = tween(sweepDuration, easing = LinearEasing)
            ),
            label = "radarSweep"
        )

        val animatedPulse by transition.animateFloat(
            initialValue = 0.45f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(
                animation = tween(1000),
                repeatMode = RepeatMode.Reverse
            ),
            label = "radarPulse"
        )

        angle = animatedAngle
        pulse = animatedPulse
    } else {
        angle = staticAngle
        pulse = 1f
    }

    val radarColor = if (active) NebulaColors.cyan else NebulaColors.muted

    Canvas(modifier = modifier) {
        val center = Offset(size.width / 2f, size.height / 2f)
        val radius = size.minDimension * 0.43f

        for (i in 1..3) {
            drawCircle(
                color = radarColor.copy(alpha = 0.2f + i * 0.08f),
                radius = radius * i / 3f,
                center = center,
                style = Stroke(width = 1.dp.toPx())
            )
        }

        drawLine(
            radarColor.copy(alpha = 0.22f),
            Offset(center.x - radius, center.y),
            Offset(center.x + radius, center.y),
            strokeWidth = 1.dp.toPx()
        )

        drawLine(
            radarColor.copy(alpha = 0.22f),
            Offset(center.x, center.y - radius),
            Offset(center.x, center.y + radius),
            strokeWidth = 1.dp.toPx()
        )

        val beamAngle = Math.toRadians(angle.toDouble())

        val beamEnd = Offset(
            center.x + cos(beamAngle).toFloat() * radius,
            center.y + sin(beamAngle).toFloat() * radius
        )

        drawLine(
            brush = Brush.linearGradient(
                colors = listOf(
                    radarColor.copy(alpha = 0.95f),
                    radarColor.copy(alpha = 0.02f)
                ),
                start = center,
                end = beamEnd
            ),
            start = center,
            end = beamEnd,
            strokeWidth = 2.dp.toPx(),
            cap = StrokeCap.Round
        )

        drawCircle(
            color = radarColor.copy(alpha = 0.12f * pulse),
            radius = radius * 0.65f,
            center = center
        )

        drawCircle(
            color = radarColor,
            radius = 3.dp.toPx(),
            center = center
        )
    }
}

@Composable
fun ServerItem(
    profileName: String,
    protocol: String,
    serverAddress: String,
    rawLink: String,
    latency: String,
    selected: Boolean,
    favorite: Boolean,
    onClick: () -> Unit,
    onFavoriteClick: () -> Unit,
    onCopyClick: () -> Unit,
    onDeleteClick: () -> Unit
) {
    var menuExpanded by remember { mutableStateOf(false) }

    Panel(
        modifier = Modifier.clickable { onClick() },
        borderColor = if (selected) {
            NebulaColors.cyan
        } else {
            Color(0x334A6B99)
        }
    ) {
        Box(modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(16.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .size(38.dp)
                        .clip(CircleShape)
                        .background(Color(0x2220D9FF)),
                    contentAlignment = Alignment.Center
                ) {
                    Text("\uD83C\uDF10", fontSize = 23.sp, color = NebulaColors.cyan)
                }

                Spacer(modifier = Modifier.width(13.dp))

                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        profileName,
                        color = NebulaColors.white,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        protocol,
                        color = NebulaColors.cyan,
                        fontSize = 11.sp,
                        letterSpacing = 1.sp
                    )
                    Spacer(modifier = Modifier.height(3.dp))
                    Text(
                        serverAddress,
                        color = NebulaColors.muted,
                        fontSize = 12.sp,
                        maxLines = 1
                    )
                }

                Column(horizontalAlignment = Alignment.End) {
                    Text(
                        latency,
                        color = if (latency.endsWith("ms")) NebulaColors.green else NebulaColors.muted,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        if (selected) "SELECTED" else "AVAILABLE",
                        color = if (selected) NebulaColors.cyan else NebulaColors.muted,
                        fontSize = 10.sp,
                        letterSpacing = 1.sp
                    )
                }

                Spacer(modifier = Modifier.width(8.dp))

                Box(
                    modifier = Modifier
                        .size(34.dp)
                        .clip(CircleShape)
                        .clickable { onFavoriteClick() },
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = if (favorite) "\u2605" else "\u2606",
                        color = NebulaColors.cyan,
                        fontSize = 23.sp
                    )
                }
            }

            Box(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(top = 2.dp, end = 4.dp)
            ) {
                Text(
                    "\u22EE",
                    modifier = Modifier
                        .clickable { menuExpanded = true }
                        .padding(horizontal = 7.dp, vertical = 3.dp),
                    color = NebulaColors.muted,
                    fontSize = 21.sp
                )

                if (menuExpanded) {
                androidx.compose.ui.window.Dialog(
                    onDismissRequest = { menuExpanded = false }
                ) {
                    Surface(
                        color = NebulaColors.panel,
                        shape = RoundedCornerShape(24.dp),
                        tonalElevation = 8.dp
                    ) {
                        Column(
                            modifier = Modifier
                                .widthIn(min = 260.dp)
                                .padding(12.dp)
                        ) {
                            Text(
                                "SERVER OPTIONS",
                                color = NebulaColors.muted,
                                fontSize = 12.sp,
                                letterSpacing = 1.5.sp,
                                modifier = Modifier.padding(
                                    start = 12.dp,
                                    top = 8.dp,
                                    bottom = 8.dp
                                )
                            )
                            androidx.compose.material3.TextButton(
                                modifier = Modifier.fillMaxWidth(),
                                onClick = {
                                    menuExpanded = false
                                    onCopyClick()
                                }
                            ) {
                                Text(
                                    "Copy link",
                                    color = NebulaColors.white
                                )
                            }
                            androidx.compose.material3.TextButton(
                                modifier = Modifier.fillMaxWidth(),
                                onClick = {
                                    menuExpanded = false
                                    onDeleteClick()
                                }
                            ) {
                                Text(
                                    "Delete",
                                    color = Color(0xFFFF7777)
                                )
                            }
                        }
                    }
                }
                }
            }
        }
    }
}
@Composable
fun ImportScreen(
    profiles: List<NebulaProfile>,
    manualProfileLinks: Set<String>,
    selectedProfileLink: String?,
    subscriptions: List<NebulaSubscription>,
    onSubscriptionsChanged: (List<NebulaSubscription>) -> Unit,
    onProfileSelected: (NebulaProfile) -> Unit,
    onProfileAdded: (NebulaProfile) -> Unit,
    onProfileRemoved: (NebulaProfile, String?) -> Unit,
    onProfilesKept: (Set<String>) -> Unit,
    embedded: Boolean = false
) {
    val context = LocalContext.current


    var showManualDialog by remember { mutableStateOf(false) }
    var showImportActions by remember { mutableStateOf(false) }
    var showScanner by remember { mutableStateOf(false) }
    var linkInput by remember { mutableStateOf("") }
    var errorMessage by remember { mutableStateOf("") }
    var successMessage by remember { mutableStateOf("") }

    var showSubscriptionDialog by remember { mutableStateOf(false) }
    var subscriptionDialogMode by remember { mutableStateOf("add") }
    var editingSubscriptionId by remember { mutableStateOf<String?>(null) }
    var subscriptionNameInput by remember { mutableStateOf("") }
    var subscriptionUrlInput by remember { mutableStateOf("") }
    var deleteSubscriptionId by remember { mutableStateOf<String?>(null) }
    var refreshingSubscriptionId by remember { mutableStateOf<String?>(null) }

    val coroutineScope = rememberCoroutineScope()

    fun refreshSubscription(id: String) {
        coroutineScope.launch {
            refreshingSubscriptionId = id
            errorMessage = ""
            successMessage = ""

            try {
                val result = withContext(Dispatchers.IO) {
                    SubscriptionRepository.refresh(context, id) {
                        parseProfile(it) != null
                    }
                }

                onSubscriptionsChanged(SubscriptionRepository.getAll(context))
                successMessage = "Updated: ${result.imported} profiles imported."
            } catch (e: Exception) {
                errorMessage = "Update failed. Previously imported profiles were kept."
            } finally {
                refreshingSubscriptionId = null
            }
        }
    }

    val cameraPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            showScanner = true
            errorMessage = ""
        } else {
            errorMessage = "Camera permission is required to scan QR codes."
        }
    }

    fun importLink(link: String) {
        val profile = parseProfile(link)

        if (profile == null) {
            errorMessage = "Invalid link. Please use a VLESS or Hysteria 2 link."
            successMessage = ""
        } else {
            val alreadyExists = profile.rawLink in manualProfileLinks

            if (alreadyExists) {
                errorMessage = ""
                successMessage = "This configuration is already imported."
            } else {
                onProfileAdded(profile)
                errorMessage = ""
                successMessage = "Configuration imported successfully."
            }

            linkInput = ""
        }
    }

    if (showScanner) {
        androidx.compose.ui.window.Dialog(
            onDismissRequest = { showScanner = false },
            properties = androidx.compose.ui.window.DialogProperties(
                usePlatformDefaultWidth = false,
                decorFitsSystemWindows = false
            )
        ) {
            CustomQrScanner(
                onQrDetected = { value ->
                    showScanner = false
                    importLink(value)
                },
                onClose = {
                    showScanner = false
                }
            )
        }
        return
    }

    if (showSubscriptionDialog) {
        AlertDialog(
            onDismissRequest = {
                showSubscriptionDialog = false
            },
            containerColor = NebulaColors.panel,
            title = {
                Text(
                    if (subscriptionDialogMode == "add") "ADD SUBSCRIPTION" else "RENAME SUBSCRIPTION",
                    color = NebulaColors.white,
                    fontSize = 16.sp,
                    fontWeight = FontWeight.Bold
                )
            },
            text = {
                CompositionLocalProvider(
                    LocalTextSelectionColors provides TextSelectionColors(
                        handleColor = NebulaColors.cyan,
                        backgroundColor = NebulaColors.cyan.copy(alpha = 0.35f)
                    )
                ) {
                Column {
                    OutlinedTextField(
                        value = subscriptionNameInput,
                        onValueChange = { subscriptionNameInput = it },
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true,
                        colors = androidx.compose.material3.OutlinedTextFieldDefaults.colors(
                            focusedTextColor = NebulaColors.white,
                            unfocusedTextColor = NebulaColors.white,
                            cursorColor = NebulaColors.cyan,
                            focusedLabelColor = NebulaColors.cyan,
                            unfocusedLabelColor = NebulaColors.muted,
                            focusedBorderColor = NebulaColors.cyan,
                            unfocusedBorderColor = NebulaColors.muted
                        ),
                        label = { Text("Subscription name") }
                    )

                    if (subscriptionDialogMode == "add") {
                        Spacer(modifier = Modifier.height(10.dp))
                        OutlinedTextField(
                            value = subscriptionUrlInput,
                            onValueChange = { subscriptionUrlInput = it },
                            modifier = Modifier.fillMaxWidth(),
                            colors = androidx.compose.material3.OutlinedTextFieldDefaults.colors(
                                focusedTextColor = NebulaColors.white,
                                unfocusedTextColor = NebulaColors.white,
                                cursorColor = NebulaColors.cyan,
                                focusedLabelColor = NebulaColors.cyan,
                                unfocusedLabelColor = NebulaColors.muted,
                                focusedBorderColor = NebulaColors.cyan,
                                unfocusedBorderColor = NebulaColors.muted,
                                focusedPlaceholderColor = NebulaColors.muted,
                                unfocusedPlaceholderColor = NebulaColors.muted
                            ),
                            label = { Text("Subscription URL") },
                            placeholder = { Text("https://example.com/subscription") }
                        )
                    }
                }
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        val name = subscriptionNameInput.trim()

                        if (name.isBlank()) {
                            errorMessage = "Enter a subscription name."
                        } else {
                            try {
                                if (subscriptionDialogMode == "add") {
                                    val url = subscriptionUrlInput.trim()
                                    val created = SubscriptionRepository.add(context, name, url)
                                    onSubscriptionsChanged(SubscriptionRepository.getAll(context))
                                    showSubscriptionDialog = false
                                    subscriptionNameInput = ""
                                    subscriptionUrlInput = ""
                                    refreshSubscription(created.id)
                                } else {
                                    val id = editingSubscriptionId
                                    if (id != null) {
                                        SubscriptionRepository.updateName(context, id, name)
                                        onSubscriptionsChanged(SubscriptionRepository.getAll(context))
                                    }
                                    showSubscriptionDialog = false
                                }
                            } catch (e: Exception) {
                                errorMessage = "Could not save subscription. Check the name and URL."
                            }
                        }
                    }
                ) {
                    Text("SAVE", color = NebulaColors.cyan)
                }
            },
            dismissButton = {
                TextButton(onClick = { showSubscriptionDialog = false }) {
                    Text("CANCEL", color = NebulaColors.muted)
                }
            }
        )
    }

    if (deleteSubscriptionId != null) {
        AlertDialog(
            onDismissRequest = { deleteSubscriptionId = null },
            containerColor = NebulaColors.panel,
            title = {
                Text("DELETE SUBSCRIPTION", color = NebulaColors.white)
            },
            text = {
                Text(
                    "Do you want to keep the profiles imported from this subscription?",
                    color = NebulaColors.muted
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        val id = deleteSubscriptionId
                        val subscription = subscriptions.firstOrNull { it.id == id }

                        if (subscription != null) {
                            onProfilesKept(subscription.profileLinks.toSet())


                            SubscriptionRepository.remove(context, subscription.id)
                            onSubscriptionsChanged(SubscriptionRepository.getAll(context))
                        }

                        deleteSubscriptionId = null
                    }
                ) {
                    Text("KEEP PROFILES", color = NebulaColors.cyan)
                }
            },
            dismissButton = {
                Row {
                    TextButton(
                        onClick = {
                            val id = deleteSubscriptionId
                            if (id != null) {
                                SubscriptionRepository.remove(context, id)
                                onSubscriptionsChanged(SubscriptionRepository.getAll(context))
                            }
                            deleteSubscriptionId = null
                        }
                    ) {
                        Text("DELETE ALL", color = Color(0xFFFF7777))
                    }

                    TextButton(onClick = { deleteSubscriptionId = null }) {
                        Text("CANCEL", color = NebulaColors.muted)
                    }
                }
            }
        )
    }

    if (showManualDialog) {
        AlertDialog(
            onDismissRequest = {
                showManualDialog = false
                errorMessage = ""
            },
            containerColor = NebulaColors.panel,
            title = {
                Text(
                    "ADD CONFIGURATION",
                    color = NebulaColors.white,
                    fontSize = 16.sp,
                    fontWeight = FontWeight.Bold
                )
            },
            text = {
                Column {
                    Text(
                        "Paste your VLESS or Hysteria 2 link",
                        color = NebulaColors.muted,
                        fontSize = 14.sp
                    )

                    Spacer(modifier = Modifier.height(12.dp))

                    OutlinedTextField(
                        value = linkInput,
                        onValueChange = {
                            linkInput = it
                            errorMessage = ""
                        },
                        modifier = Modifier.fillMaxWidth(),
                        placeholder = {
                            Text(
                                "vless://... or hysteria2://...",
                                color = NebulaColors.muted
                            )
                        },
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedTextColor = NebulaColors.white,
                            unfocusedTextColor = NebulaColors.white,
                            focusedBorderColor = NebulaColors.cyan,
                            unfocusedBorderColor = NebulaColors.muted,
                            cursorColor = NebulaColors.cyan
                        ),
                        minLines = 3,
                        maxLines = 5
                    )

                    if (errorMessage.isNotEmpty()) {
                        Spacer(modifier = Modifier.height(8.dp))
                        Text(
                            errorMessage,
                            color = Color(0xFFFF7777),
                            fontSize = 13.sp
                        )
                    }
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        val profile = parseProfile(linkInput)

                        if (profile == null) {
                            errorMessage =
                                "Invalid link. Check the protocol, server and port."
                        } else {
                            onProfileAdded(profile)
                            linkInput = ""
                            errorMessage = ""
                            showManualDialog = false
                            successMessage = "Configuration imported successfully."
                        }
                    }
                ) {
                    Text("IMPORT", color = NebulaColors.cyan)
                }
            },
            dismissButton = {
                TextButton(
                    onClick = {
                        showManualDialog = false
                        errorMessage = ""
                    }
                ) {
                    Text("CANCEL", color = NebulaColors.muted)
                }
            }
        )
    }

    Column(
        modifier = if (embedded) {
            Modifier.fillMaxWidth()
        } else {
            Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 22.dp)
                .padding(top = 52.dp, bottom = 24.dp)
        }
    ) {
        if (!embedded) {
            ScreenHeader("IMPORT", "Add your connection profile")
            Spacer(modifier = Modifier.height(20.dp))
        }

        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    "SUBSCRIPTIONS",
                    color = NebulaColors.muted,
                    fontSize = 12.sp,
                    letterSpacing = 1.5.sp
                )
                Text(
                    "${subscriptions.size} subscription(s)",
                    color = NebulaColors.muted,
                    fontSize = 13.sp
                )
            }

            Button(
                onClick = {
                    subscriptionDialogMode = "add"
                    editingSubscriptionId = null
                    subscriptionNameInput = ""
                    subscriptionUrlInput = ""
                    showSubscriptionDialog = true
                },
                colors = ButtonDefaults.buttonColors(
                    containerColor = Color(0xFF123C62)
                ),
                shape = RoundedCornerShape(10.dp)
            ) {
                Text(
                    "+ ADD",
                    color = NebulaColors.cyan,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Bold
                )
            }
        }

        Spacer(modifier = Modifier.height(12.dp))

        if (subscriptions.isEmpty()) {
            Panel {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(18.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Text(
                        "NO SUBSCRIPTIONS",
                        color = NebulaColors.white,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Bold
                    )
                    Spacer(modifier = Modifier.height(5.dp))
                    Text(
                        "Add a subscription URL to import multiple servers.",
                        color = NebulaColors.muted,
                        fontSize = 12.sp
                    )
                }
            }
        } else {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(9.dp)
            ) {
                subscriptions.forEach { subscription ->
                    Panel(modifier = Modifier.fillMaxWidth()) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(15.dp)
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    subscription.name,
                                    color = NebulaColors.white,
                                    fontSize = 15.sp,
                                    fontWeight = FontWeight.Bold
                                )
                                Spacer(modifier = Modifier.height(4.dp))
                                Text(
                                    "${subscription.profileLinks.size} profiles",
                                    color = NebulaColors.cyan,
                                    fontSize = 13.sp
                                )
                            }

                            Text(
                                if (subscription.updatedAt > 0L) {
                                    java.text.SimpleDateFormat(
                                        "dd MMM yyyy, HH:mm",
                                        java.util.Locale.ENGLISH
                                    ).format(java.util.Date(subscription.updatedAt))
                                } else {
                                    "NOT UPDATED"
                                },
                                color = NebulaColors.muted,
                                fontSize = 13.sp
                            )
                        }

                        Spacer(modifier = Modifier.height(12.dp))

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(7.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Button(
                                onClick = {
                                    refreshSubscription(subscription.id)
                                },
                                enabled = refreshingSubscriptionId == null,
                                modifier = Modifier.weight(1.2f),
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = Color(0xFF123C62),
                                    disabledContainerColor = Color(0xFF202B3D)
                                ),
                                shape = RoundedCornerShape(9.dp),
                                contentPadding = PaddingValues(
                                    horizontal = 5.dp,
                                    vertical = 8.dp
                                )
                            ) {
                                Text(
                                    if (refreshingSubscriptionId == subscription.id)
                                        "UPDATING..." else "UPDATE",
                                    color = NebulaColors.cyan,
                                    fontSize = 11.sp
                                )
                            }

                            OutlinedButton(
                                onClick = {
                                    subscriptionDialogMode = "rename"
                                    editingSubscriptionId = subscription.id
                                    subscriptionNameInput = subscription.name
                                    subscriptionUrlInput = ""
                                    showSubscriptionDialog = true
                                },
                                modifier = Modifier.weight(1f),
                                shape = RoundedCornerShape(9.dp),
                                contentPadding = PaddingValues(
                                    horizontal = 5.dp,
                                    vertical = 8.dp
                                )
                            ) {
                                Text("RENAME", color = NebulaColors.white, fontSize = 11.sp)
                            }

                            OutlinedButton(
                                onClick = {
                                    deleteSubscriptionId = subscription.id
                                },
                                modifier = Modifier.weight(1f),
                                shape = RoundedCornerShape(9.dp),
                                contentPadding = PaddingValues(
                                    horizontal = 5.dp,
                                    vertical = 8.dp
                                ),
                                colors = ButtonDefaults.outlinedButtonColors(
                                    contentColor = Color(0xFFFF7777)
                                )
                            ) {
                                Text("DELETE", fontSize = 11.sp)
                            }
                        }
                    }
                }

                }
            }
        }

        Spacer(modifier = Modifier.height(25.dp))

        Panel {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(15.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            "IMPORT CONFIGURATION",
                            color = NebulaColors.white,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Bold
                        )
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            "Add a profile by link or QR code",
                            color = NebulaColors.muted,
                            fontSize = 13.sp
                        )
                    }

                    OutlinedButton(
                        onClick = { showImportActions = !showImportActions },
                        shape = CircleShape,
                        contentPadding = PaddingValues(horizontal = 15.dp, vertical = 5.dp)
                    ) {
                        Text(
                            if (showImportActions) "\u2212" else "+",
                            color = NebulaColors.cyan,
                            fontSize = 22.sp
                        )
                    }
                }

                if (showImportActions) {
                    Spacer(modifier = Modifier.height(12.dp))

                    Button(
                        onClick = {
                            val clipboard = context.getSystemService(
                                Context.CLIPBOARD_SERVICE
                            ) as android.content.ClipboardManager
                            val clip = clipboard.primaryClip
                            val copiedText = if (clip != null && clip.itemCount > 0) {
                                clip.getItemAt(0).coerceToText(context).toString()
                            } else {
                                ""
                            }

                            if (copiedText.isNotBlank()) {
                                importLink(copiedText)
                            } else {
                                errorMessage = "Clipboard is empty."
                                successMessage = ""
                            }
                        },
                        colors = ButtonDefaults.buttonColors(
                            containerColor = Color(0xFF123C62)
                        ),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            "PASTE FROM CLIPBOARD",
                            color = NebulaColors.cyan,
                            letterSpacing = 1.sp
                        )
                    }

                    OutlinedButton(
                        onClick = {
                            linkInput = ""
                            errorMessage = ""
                            showManualDialog = true
                        },
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth(),
                        colors = ButtonDefaults.outlinedButtonColors(
                            contentColor = NebulaColors.white
                        )
                    ) {
                        Text("ADD LINK MANUALLY")
                    }

                    OutlinedButton(
                        onClick = {
                            val granted = ContextCompat.checkSelfPermission(
                                context,
                                Manifest.permission.CAMERA
                            ) == PackageManager.PERMISSION_GRANTED

                            if (granted) {
                                showScanner = true
                            } else {
                                cameraPermissionLauncher.launch(
                                    Manifest.permission.CAMERA
                                )
                            }
                        },
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth(),
                        colors = ButtonDefaults.outlinedButtonColors(
                            contentColor = NebulaColors.white
                        )
                    ) {
                        Text("SCAN QR CODE")
                    }
                }

                if (errorMessage.isNotEmpty()) {
                    Spacer(modifier = Modifier.height(10.dp))
                    Text(
                        errorMessage,
                        color = Color(0xFFFF7777),
                        fontSize = 13.sp
                    )
                }

                if (successMessage.isNotEmpty()) {
                    Spacer(modifier = Modifier.height(10.dp))
                    Text(
                        successMessage,
                        color = NebulaColors.green,
                        fontSize = 13.sp
                    )
                }
            }
        }

        if (!embedded) {
        Spacer(modifier = Modifier.height(22.dp))

        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                "MY CONFIGURATIONS",
                color = NebulaColors.muted,
                fontSize = 12.sp,
                letterSpacing = 1.5.sp,
            )

            Spacer(modifier = Modifier.weight(1f))

            Text(
                profiles.size.toString(),
                color = NebulaColors.cyan,
                fontSize = 14.sp,
                fontWeight = FontWeight.Bold
            )
        }

        Spacer(modifier = Modifier.height(12.dp))

        if (profiles.isEmpty()) {
            Panel {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(20.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Text(
                        "NO CONFIGURATIONS",
                        color = NebulaColors.white,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Bold
                    )

                    Spacer(modifier = Modifier.height(6.dp))

                    Text(
                        "Your imported profiles will appear here",
                        color = NebulaColors.muted,
                        fontSize = 12.sp
                    )
                }
            }
        } else {
            profiles.forEach { profile ->
                ProfileItem(
                    profile = profile,
                    selected = profile.rawLink == selectedProfileLink,
                    onSelect = { onProfileSelected(profile) },
                    onRemove = { onProfileRemoved(profile, null) }
                )

                Spacer(modifier = Modifier.height(9.dp))
            }
        }


        }
    }
}

// --------------------------------------------------
// CUSTOM CAMERA QR SCANNER
// --------------------------------------------------

@Composable
fun CustomQrScanner(
    onQrDetected: (String) -> Unit,
    onClose: () -> Unit
) {
    val context = LocalContext.current

    val dialogWindow = (androidx.compose.ui.platform.LocalView.current.parent
        as? androidx.compose.ui.window.DialogWindowProvider)?.window

    DisposableEffect(dialogWindow) {
        val window = dialogWindow

        if (window != null) {
            window.setLayout(
                android.view.WindowManager.LayoutParams.MATCH_PARENT,
                android.view.WindowManager.LayoutParams.MATCH_PARENT
            )
            window.setBackgroundDrawableResource(android.R.color.transparent)
            androidx.core.view.WindowCompat.setDecorFitsSystemWindows(window, false)

            val controller = androidx.core.view.WindowInsetsControllerCompat(
                window,
                window.decorView
            )
            controller.systemBarsBehavior =
                androidx.core.view.WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            controller.hide(androidx.core.view.WindowInsetsCompat.Type.systemBars())
            window.decorView.post {
                controller.hide(androidx.core.view.WindowInsetsCompat.Type.systemBars())
            }
        }

        onDispose {
            if (window != null) {
                val controller = androidx.core.view.WindowInsetsControllerCompat(
                    window,
                    window.decorView
                )
                controller.show(androidx.core.view.WindowInsetsCompat.Type.systemBars())
                androidx.core.view.WindowCompat.setDecorFitsSystemWindows(window, true)
            }
        }
    }

    val lifecycleOwner = LocalLifecycleOwner.current

    val previewView = remember {
        PreviewView(context).apply {
            scaleType = PreviewView.ScaleType.FILL_CENTER
            implementationMode = PreviewView.ImplementationMode.COMPATIBLE
        }
    }

    val barcodeReader = remember {
        MultiFormatReader().apply {
            setHints(
                mapOf(
                    DecodeHintType.POSSIBLE_FORMATS to listOf(BarcodeFormat.QR_CODE),
                    DecodeHintType.TRY_HARDER to true
                )
            )
        }
    }

    val cameraExecutor = remember {
        Executors.newSingleThreadExecutor()
    }

    val scanHandled = remember {
        AtomicBoolean(false)
    }

    val currentOnQrDetected by rememberUpdatedState(onQrDetected)

    DisposableEffect(previewView, lifecycleOwner) {
        val cameraProviderFuture = ProcessCameraProvider.getInstance(context)

        val listener = Runnable {
            try {
                val cameraProvider = cameraProviderFuture.get()

                val preview = Preview.Builder()
                    .build()
                    .also {
                        it.surfaceProvider = previewView.surfaceProvider
                    }

                val imageAnalysis = ImageAnalysis.Builder()
                    .setTargetResolution(Size(1280, 720))
                    .setBackpressureStrategy(
                        ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST
                    )
                    .build()

                imageAnalysis.setAnalyzer(cameraExecutor) { imageProxy ->
                    try {
                        if (!scanHandled.get()) {
                            val value = decodeQrCode(imageProxy, barcodeReader)

                            if (
                                !value.isNullOrBlank() &&
                                scanHandled.compareAndSet(false, true)
                            ) {
                                currentOnQrDetected(value)
                            }
                        }
                    } catch (_: Exception) {
                        // Ignore invalid camera frames.
                    } finally {
                        imageProxy.close()
                    }
                }

                cameraProvider.unbindAll()

                cameraProvider.bindToLifecycle(
                    lifecycleOwner,
                    CameraSelector.DEFAULT_BACK_CAMERA,
                    preview,
                    imageAnalysis
                )
            } catch (_: Exception) {
                // Camera initialization failed.
            }
        }

        cameraProviderFuture.addListener(
            listener,
            ContextCompat.getMainExecutor(context)
        )

        onDispose {
            try {
                if (cameraProviderFuture.isDone) {
                    cameraProviderFuture.get().unbindAll()
                }
            } catch (_: Exception) {
                // Ignore camera cleanup errors.
            }

            cameraExecutor.shutdown()
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
    ) {
        AndroidView(
            factory = { previewView },
            modifier = Modifier.fillMaxSize()
        )

        Canvas(modifier = Modifier.fillMaxSize()) {
            val frameSize = size.width * 0.68f
            val left = (size.width - frameSize) / 2f
            val top = (size.height - frameSize) / 2f - 25.dp.toPx()

            val overlay = Color.Black.copy(alpha = 0.55f)

            drawRect(
                color = overlay,
                topLeft = Offset.Zero,
                size = ComposeSize(size.width, top)
            )

            drawRect(
                color = overlay,
                topLeft = Offset(0f, top + frameSize),
                size = ComposeSize(
                    size.width,
                    (size.height - top - frameSize).coerceAtLeast(0f)
                )
            )

            drawRect(
                color = overlay,
                topLeft = Offset(0f, top),
                size = ComposeSize(left, frameSize)
            )

            drawRect(
                color = overlay,
                topLeft = Offset(left + frameSize, top),
                size = ComposeSize(
                    (size.width - left - frameSize).coerceAtLeast(0f),
                    frameSize
                )
            )

            val cornerLength = 34.dp.toPx()
            val strokeWidth = 3.dp.toPx()
            val color = NebulaColors.cyan

            drawLine(
                color,
                Offset(left, top),
                Offset(left + cornerLength, top),
                strokeWidth
            )
            drawLine(
                color,
                Offset(left, top),
                Offset(left, top + cornerLength),
                strokeWidth
            )

            drawLine(
                color,
                Offset(left + frameSize, top),
                Offset(left + frameSize - cornerLength, top),
                strokeWidth
            )
            drawLine(
                color,
                Offset(left + frameSize, top),
                Offset(left + frameSize, top + cornerLength),
                strokeWidth
            )

            drawLine(
                color,
                Offset(left, top + frameSize),
                Offset(left + cornerLength, top + frameSize),
                strokeWidth
            )
            drawLine(
                color,
                Offset(left, top + frameSize),
                Offset(left, top + frameSize - cornerLength),
                strokeWidth
            )

            drawLine(
                color,
                Offset(left + frameSize, top + frameSize),
                Offset(left + frameSize - cornerLength, top + frameSize),
                strokeWidth
            )
            drawLine(
                color,
                Offset(left + frameSize, top + frameSize),
                Offset(left + frameSize, top + frameSize - cornerLength),
                strokeWidth
            )
        }

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .align(Alignment.TopCenter)
                .padding(top = 55.dp, start = 24.dp, end = 24.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    "NEBULA",
                    color = NebulaColors.white,
                    fontSize = 19.sp,
                    fontWeight = FontWeight.ExtraBold,
                    letterSpacing = 4.sp
                )

                Spacer(modifier = Modifier.weight(1f))

                Text(
                    "CLOSE",
                    color = NebulaColors.cyan,
                    fontSize = 13.sp,
                    letterSpacing = 1.5.sp,
                    modifier = Modifier
                        .clip(RoundedCornerShape(10.dp))
                        .clickable { onClose() }
                        .padding(10.dp)
                )
            }

            Spacer(modifier = Modifier.height(35.dp))

            Text(
                "SCAN QR CODE",
                color = NebulaColors.white,
                fontSize = 22.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = 2.sp
            )

            Spacer(modifier = Modifier.height(8.dp))

            Text(
                "Align the QR code within the frame",
                color = NebulaColors.muted,
                fontSize = 14.sp
            )
        }

        Column(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = 65.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(
                "SCANNING...",
                color = NebulaColors.cyan,
                fontSize = 14.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = 2.sp
            )

            Spacer(modifier = Modifier.height(9.dp))

            Text(
                "Keep your camera steady",
                color = NebulaColors.muted,
                fontSize = 13.sp
            )
        }
    }
}

// --------------------------------------------------
// PROFILE ITEM
// --------------------------------------------------

@Composable
fun ProfileItem(
    profile: NebulaProfile,
    selected: Boolean,
    onSelect: () -> Unit,
    onRemove: () -> Unit
) {
    Panel(
        modifier = Modifier.clickable {
            onSelect()
        },
        borderColor = if (selected) {
            NebulaColors.cyan
        } else {
            Color(0x334A6B99)
        }
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(15.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(38.dp)
                    .clip(CircleShape)
                    .background(Color(0x2220D9FF)),
                contentAlignment = Alignment.Center
            ) {
                Text("\u25C8", color = NebulaColors.cyan, fontSize = 22.sp)
            }

            Spacer(modifier = Modifier.width(12.dp))

            Column(modifier = Modifier.weight(1f)) {
                Text(
                    profile.name,
                    color = NebulaColors.white,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold
                )

                Spacer(modifier = Modifier.height(4.dp))

                Text(
                    profile.protocol,
                    color = NebulaColors.cyan,
                    fontSize = 11.sp,
                    letterSpacing = 1.sp
                )

                Spacer(modifier = Modifier.height(3.dp))

                Text(
                    "${profile.server}:${profile.port}",
                    color = NebulaColors.muted,
                    fontSize = 12.sp
                )

                if (selected) {
                    Spacer(modifier = Modifier.height(6.dp))

                    Text(
                        "ACTIVE PROFILE",
                        color = NebulaColors.green,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = 1.sp
                    )
                }
            }

            Text(
                "\u00D7",
                color = Color(0xFFFF7777),
                fontSize = 25.sp,
                modifier = Modifier
                    .clickable { onRemove() }
                    .padding(start = 10.dp)
            )
        }
    }
}

@Composable
fun ImportItem(
    title: String,
    description: String
) {
    Panel {
        Column(modifier = Modifier.padding(15.dp)) {
            Text(
                title,
                color = NebulaColors.cyan,
                fontSize = 12.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = 1.sp
            )

            Spacer(modifier = Modifier.height(5.dp))

            Text(
                description,
                color = NebulaColors.muted,
                fontSize = 13.sp
            )
        }
    }
}

// --------------------------------------------------
// SETTINGS SCREEN
// --------------------------------------------------

@Composable
fun SettingsScreen(
    autoConnect: Boolean,
    onAutoConnectChange: (Boolean) -> Unit,
    ipv6Enabled: Boolean,
    onIpv6Change: (Boolean) -> Unit
) {

    val context = LocalContext.current


    val killSwitchSettingsLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) { }

    val killSwitch = false

    // IPv6 state is managed by MainActivity preferences.

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 22.dp)
            .padding(top = 52.dp, bottom = 24.dp)
    ) {
        ScreenHeader("SETTINGS", "Customize your connection")

        Spacer(modifier = Modifier.height(24.dp))

        Text(
            "CONNECTION",
            color = NebulaColors.muted,
            fontSize = 12.sp,
            letterSpacing = 1.5.sp,
        )

        Spacer(modifier = Modifier.height(12.dp))

        SettingSwitch(
            "Auto-connect",
            "Connect automatically",
            autoConnect
        ) {
            onAutoConnectChange(it)
        }

        Spacer(modifier = Modifier.height(9.dp))

        Panel {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 15.dp, vertical = 13.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        "Kill Switch",
                        color = NebulaColors.white,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        "Manage Android VPN protection",
                        color = NebulaColors.muted,
                        fontSize = 13.sp
                    )
                }
                TextButton(
                    onClick = {
                        try {
                            killSwitchSettingsLauncher.launch(
                                Intent(android.provider.Settings.ACTION_VPN_SETTINGS)
                            )
                        } catch (e: Exception) {
                            VpnConnectionState.setError(
                                "Could not open Android VPN settings"
                            )
                        }
                    }
                ) {
                    Text(
                        "MANAGE",
                        color = NebulaColors.cyan,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(9.dp))

        SettingSwitch(
            "IPv6",
            "Enable IPv6 routing",
            ipv6Enabled,
            onIpv6Change
        )

        Spacer(modifier = Modifier.height(24.dp))

        Text(
            "ABOUT",
            color = NebulaColors.muted,
            fontSize = 12.sp,
            letterSpacing = 1.5.sp,
        )

        Spacer(modifier = Modifier.height(12.dp))

        ImportItem("NEBULA VPN", "Version 0.0.1")
    }
}

@Composable
fun SettingSwitch(
    title: String,
    description: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Panel {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 15.dp, vertical = 13.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    title,
                    color = NebulaColors.white,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.SemiBold
                )

                Spacer(modifier = Modifier.height(4.dp))

                Text(
                    description,
                    color = NebulaColors.muted,
                    fontSize = 13.sp
                )
            }

            Switch(
                checked = checked,
                onCheckedChange = onCheckedChange,
                colors = SwitchDefaults.colors(
                    checkedThumbColor = NebulaColors.background,
                    checkedTrackColor = NebulaColors.cyan,
                    uncheckedThumbColor = NebulaColors.muted,
                    uncheckedTrackColor = Color(0xFF25334B)
                )
            )
        }
    }
}

// --------------------------------------------------
// BOTTOM NAVIGATION
// --------------------------------------------------

@Composable
fun BottomNavigation(
    selected: NebulaTab,
    onSelect: (NebulaTab) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(Color(0xEE091225))
            .border(
                width = 0.6.dp,
                color = Color(0x334C8FC8)
            )
            .navigationBarsPadding()
            .padding(horizontal = 8.dp, vertical = 9.dp),
        horizontalArrangement = Arrangement.SpaceEvenly,
        verticalAlignment = Alignment.CenterVertically
    ) {
        NavItem("\u2302", "HOME", NebulaTab.HOME, selected, onSelect, Modifier.weight(1f))
        NavItem("\u25CE", "SERVERS", NebulaTab.SERVERS, selected, onSelect, Modifier.weight(1f))
        NavItem("\u2699", "SETTINGS", NebulaTab.SETTINGS, selected, onSelect, Modifier.weight(1f))
    }
}

@Composable
fun NavItem(
    icon: String,
    label: String,
    tab: NebulaTab,
    selected: NebulaTab,
    onSelect: (NebulaTab) -> Unit,
    modifier: Modifier = Modifier
) {
    val active = tab == selected
    val color = if (active) NebulaColors.cyan else NebulaColors.muted

    Column(
        modifier = modifier
            .clip(RoundedCornerShape(12.dp))
            .clickable { onSelect(tab) }
            .padding(horizontal = 2.dp, vertical = 5.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        if (tab == NebulaTab.SERVERS) {
            RadarIcon(
                active = active,
                modifier = Modifier.size(25.dp),
                sweepDuration = 16250,
                animate = false
            )
        } else {
            Text(
                text = icon,
                fontSize = 22.sp,
                color = color,
                maxLines = 1,
                softWrap = false
            )
        }

        Spacer(modifier = Modifier.height(3.dp))

        Text(
            text = label,
            fontSize = 10.sp,
            letterSpacing = 1.sp,
            fontWeight = if (active) FontWeight.Bold else FontWeight.Normal,
            color = color,
            maxLines = 1,
            softWrap = false
        )
    }
}
// --------------------------------------------------
@Composable
private fun ImportArrowIcon(
    modifier: Modifier = Modifier,
    pointsUp: Boolean,
    bold: Boolean = false
) {
    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        val scale = size.minDimension / 58f

        fun y(value: Float): Float =
            if (pointsUp) h * value else h * (1f - value)

        val inset = if (bold) 0.06f else 0.25f
        val shaftLeft = if (bold) 0.32f else 0.421f
        val shaftRight = if (bold) 0.68f else 0.579f

        val path = Path().apply {
            moveTo(w * shaftLeft, y(0.95f))
            lineTo(w * shaftRight, y(0.95f))
            lineTo(w * shaftRight, y(0.48f))
            lineTo(w * (1f - inset), y(0.48f))
            lineTo(w * 0.50f, y(0.08f))
            lineTo(w * inset, y(0.48f))
            lineTo(w * shaftLeft, y(0.48f))
            close()
        }

        val glowWidth = if (bold) 5f * scale else 8f * scale

        drawPath(
            path = path,
            color = NebulaColors.cyan.copy(alpha = 0.28f),
            style = Stroke(
                width = glowWidth,
                cap = StrokeCap.Round,
                join = StrokeJoin.Round
            )
        )

        drawPath(
            path = path,
            color = NebulaColors.cyan,
            style = Stroke(
                width = 2.5f * scale,
                cap = StrokeCap.Round,
                join = StrokeJoin.Round
            )
        )
    }
}
// SHARED UI
// --------------------------------------------------

@Composable
fun ScreenHeader(
    title: String,
    subtitle: String,
    emphasized: Boolean = false
) {
    Column {
        Text(
            title,
            color = NebulaColors.white,
            fontSize = if (emphasized) 28.sp else 26.sp,
            fontWeight = FontWeight.ExtraBold,
            letterSpacing = 3.sp
        )

        Spacer(modifier = Modifier.height(6.dp))

        Text(
            subtitle,
            color = NebulaColors.muted,
            fontSize = if (emphasized) 16.sp else 14.sp
        )
    }
}

@Composable
fun Panel(
    modifier: Modifier = Modifier,
    borderColor: Color = Color(0x334A6B99),
    content: @Composable ColumnScope.() -> Unit
) {
    Surface(
        modifier = modifier
            .fillMaxWidth()
            .border(
                width = 0.8.dp,
                color = borderColor,
                shape = RoundedCornerShape(18.dp)
            ),
        shape = RoundedCornerShape(18.dp),
        color = NebulaColors.panel.copy(alpha = 0.88f)
    ) {
        Column(content = content)
    }
}

@Composable
fun InfoTile(
    modifier: Modifier = Modifier,
    title: String,
    value: String,
    unit: String,
    icon: String
) {
    Panel(modifier = modifier) {
        Column(modifier = Modifier.padding(15.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    icon,
                    color = NebulaColors.cyan,
                    fontSize = 19.sp
                )

                Spacer(modifier = Modifier.width(7.dp))

                Text(
                    title,
                    color = NebulaColors.muted,
                    fontSize = 11.sp,
                    letterSpacing = 1.sp
                )
            }

            Spacer(modifier = Modifier.height(12.dp))

            Row(verticalAlignment = Alignment.Bottom) {
                Text(
                    value,
                    color = NebulaColors.white,
                    fontSize = 24.sp,
                    fontWeight = FontWeight.Bold
                )

                Spacer(modifier = Modifier.width(5.dp))

                Text(
                    unit,
                    color = NebulaColors.muted,
                    fontSize = 12.sp
                )
            }
        }
    }
}






