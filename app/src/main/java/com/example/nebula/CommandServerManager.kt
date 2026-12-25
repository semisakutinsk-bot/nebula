package com.example.nebula

import android.content.Context
import android.util.Log
import io.throneproj.mobile.LogSink
import io.throneproj.mobile.Mobile
import io.throneproj.mobile.StartOptions
import io.throneproj.mobile.Instance
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledExecutorService
import java.util.concurrent.TimeUnit

object CommandServerManager {

    private const val TAG = "NEBULA-THRONE"
    private const val TRAFFIC_TAG = "proxy"

    @Volatile
    private var instance: Instance? = null

    @Volatile
    private var trafficExecutor: ScheduledExecutorService? = null

    private var platform: ThronePlatform? = null

    @Synchronized
    fun start(
        context: Context,
        vpnService: NebulaVpnService,
        config: ThroneVpnConfig
    ) {
        check(instance == null) {
            "NEBULA: ThroneCore is already running"
        }

        ThroneCoreManager.initialize(context)

        Mobile.setLogSink(object : LogSink {
            override fun write(level: Int, message: String) {
                val priority = when (level) {
                    Mobile.LogLevelPanic,
                    Mobile.LogLevelFatal,
                    Mobile.LogLevelError -> Log.ERROR

                    Mobile.LogLevelWarn -> Log.WARN
                    Mobile.LogLevelInfo -> Log.INFO
                    Mobile.LogLevelDebug -> Log.DEBUG
                    else -> Log.VERBOSE
                }

                Log.println(priority, "NEBULA-CORE", message)
            }
        })

        Log.i(TAG, "ThroneCore log sink registered")

        val newPlatform = ThronePlatform(vpnService)

        try {
            Mobile.checkConfig(config.coreConfig)

            config.xrayConfig?.let {
                Mobile.checkXrayConfig(it)
            }

            val options = StartOptions().apply {
                setCoreConfig(config.coreConfig)
                setNeedXray(config.needXray)
                setXrayConfig(config.xrayConfig ?: "")
            }

            val newInstance = Mobile.newInstance(newPlatform, options)

            platform = newPlatform
            instance = newInstance

            Log.i(TAG, "Starting ThroneCore ${Mobile.version()}")

            newInstance.start()

            Log.i(TAG, "ThroneCore started successfully")

            startTrafficMonitoring(
                newInstance,
                vpnService.applicationContext
            )

        } catch (e: Exception) {
            stopTrafficMonitoring()

            try {
                instance?.close()
            } catch (_: Exception) {
            }

            instance = null
            platform = null

            throw IllegalStateException(
                "NEBULA: ThroneCore start failed: ${e.message}",
                e
            )
        }
    }

    private fun startTrafficMonitoring(
        current: Instance,
        context: Context
    ) {
        try {
            val reader = current.newTrafficReader(TRAFFIC_TAG)

            val executor = Executors.newSingleThreadScheduledExecutor { runnable ->
                Thread(runnable, "Nebula-Traffic").apply {
                    isDaemon = true
                }
            }

            trafficExecutor = executor

            var lastReadAt = System.currentTimeMillis()

            executor.scheduleWithFixedDelay(
                {
                    try {
                        val data = reader.read() ?: ByteArray(0)

                        val buffer = ByteBuffer
                            .wrap(data)
                            .order(ByteOrder.LITTLE_ENDIAN)

                        var uploadDelta = 0L
                        var downloadDelta = 0L

                        if (buffer.remaining() >= 16) {
                            uploadDelta = buffer.long.coerceAtLeast(0L)
                            downloadDelta = buffer.long.coerceAtLeast(0L)
                        }

                        val now = System.currentTimeMillis()
                        val interval = (now - lastReadAt).coerceAtLeast(1L)
                        lastReadAt = now

                        val uploadRate =
                            (uploadDelta.toDouble() * 1000.0 / interval).toLong()

                        val downloadRate =
                            (downloadDelta.toDouble() * 1000.0 / interval).toLong()

                        VpnConnectionState.publishTraffic(
                            context,
                            downloadRate,
                            uploadRate
                        )

                    } catch (e: Exception) {
                        Log.w(TAG, "Traffic statistics read failed: ${e.message}")
                    }
                },
                1,
                1,
                TimeUnit.SECONDS
            )

            Log.i(TAG, "Traffic monitoring started")

        } catch (e: Exception) {
            // Ошибка статистики не должна прерывать VPN-подключение.
            trafficExecutor = null
            Log.w(TAG, "Traffic monitoring unavailable: ${e.message}")
        }
    }

    private fun stopTrafficMonitoring() {
        trafficExecutor?.shutdownNow()
        trafficExecutor = null
    }

    @Synchronized
    fun stopVpn() {
        stop()
    }

    @Synchronized
    fun stop() {
        stopTrafficMonitoring()

        val current = instance
        instance = null

        try {
            current?.close()
            Log.i(TAG, "ThroneCore stopped")
        } catch (e: Exception) {
            Log.e(TAG, "Error stopping ThroneCore", e)
        }

        platform = null
    }

    fun isRunning(): Boolean = instance != null
}