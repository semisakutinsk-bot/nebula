
package com.example.nebula

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.system.OsConstants
import android.util.Log
import io.throneproj.mobile.ConnectionOwner
import io.throneproj.mobile.InterfaceUpdateListener
import io.throneproj.mobile.LocalDNSTransport
import io.throneproj.mobile.Mobile
import io.throneproj.mobile.NetworkInterfaceIterator
import io.throneproj.mobile.Notification
import io.throneproj.mobile.PlatformInterface
import io.throneproj.mobile.StringIterator
import io.throneproj.mobile.TunOptions
import io.throneproj.mobile.WIFIState
import java.net.NetworkInterface as AndroidNetworkInterface

class ThronePlatform(
    private val vpnService: NebulaVpnService,
    private val allowTun: Boolean = true
) : PlatformInterface {

    private val connectivityManager =
        vpnService.getSystemService(Context.CONNECTIVITY_SERVICE)
                as ConnectivityManager

    private var networkCallback: ConnectivityManager.NetworkCallback? = null
    private var callbackHandlerThread: HandlerThread? = null
    private var defaultInterfaceListener: InterfaceUpdateListener? = null
    private var currentDefaultNetwork: Network? = null

    override fun autoDetectInterfaceControl(fd: Int) {
        Log.i("NEBULA-PROTECT", "protect() called, fd=$fd")

        val protected = vpnService.protect(fd)

        Log.i("NEBULA-PROTECT", "protect(fd=$fd) returned $protected")

        if (!protected) {
            error("NEBULA: failed to protect socket")
        }
    }

    override fun usePlatformAutoDetectInterfaceControl(): Boolean = true

    override fun useProcFS(): Boolean = false

    override fun openTun(options: TunOptions): Int {
        check(allowTun) { "TUN is disabled for URL tests" }
        return vpnService.establishThroneTun(options)
    }

    override fun startDefaultInterfaceMonitor(
        listener: InterfaceUpdateListener
    ) {
        closeDefaultInterfaceMonitor(listener)

        defaultInterfaceListener = listener

        val thread = HandlerThread("NEBULA-ThroneNetworkMonitor").apply {
            start()
        }

        callbackHandlerThread = thread
        val handler = Handler(thread.looper)

        val request = NetworkRequest.Builder()
            .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
            .addCapability(NetworkCapabilities.NET_CAPABILITY_NOT_RESTRICTED)
            .addCapability(NetworkCapabilities.NET_CAPABILITY_NOT_VPN)
            .build()

        val callback = object : ConnectivityManager.NetworkCallback() {

            override fun onAvailable(network: Network) {
                currentDefaultNetwork = network
                updateDefaultInterface(network, listener)
            }

            override fun onCapabilitiesChanged(
                network: Network,
                networkCapabilities: NetworkCapabilities
            ) {
                if (!networkCapabilities.hasTransport(
                        NetworkCapabilities.TRANSPORT_VPN
                    )
                ) {
                    currentDefaultNetwork = network
                    updateDefaultInterface(network, listener)
                }
            }

            override fun onLost(network: Network) {
                if (currentDefaultNetwork == network) {
                    currentDefaultNetwork = null

                    listener.updateDefaultInterface(
                        "",
                        -1,
                        false,
                        false
                    )

                    listener.updateNetworkPath("")

                    Log.w("NEBULA", "Physical network lost")
                }
            }

            override fun onUnavailable() {
                listener.updateDefaultInterface(
                    "",
                    -1,
                    false,
                    false
                )
            }
        }

        networkCallback = callback

        try {
            when {
                Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> {
                    connectivityManager.registerBestMatchingNetworkCallback(
                        request,
                        callback,
                        handler
                    )
                }

                Build.VERSION.SDK_INT >= Build.VERSION_CODES.P -> {
                    connectivityManager.requestNetwork(
                        request,
                        callback,
                        handler
                    )
                }

                else -> {
                    connectivityManager.registerDefaultNetworkCallback(
                        callback,
                        handler
                    )
                }
            }

            Log.i("NEBULA", "ThroneCore network monitor started")

        } catch (e: Exception) {
            networkCallback = null

            Log.e("NEBULA", "Cannot start network monitor", e)

            throw IllegalStateException(
                "NEBULA: cannot start network monitor: ${e.message}",
                e
            )
        }
    }

    override fun closeDefaultInterfaceMonitor(
        listener: InterfaceUpdateListener
    ) {
        networkCallback?.let { callback ->
            try {
                connectivityManager.unregisterNetworkCallback(callback)
            } catch (e: Exception) {
                Log.w(
                    "NEBULA",
                    "Network callback already unregistered",
                    e
                )
            }
        }

        networkCallback = null
        defaultInterfaceListener = null
        currentDefaultNetwork = null

        callbackHandlerThread?.quitSafely()
        callbackHandlerThread = null
    }

    private fun updateDefaultInterface(
        network: Network,
        listener: InterfaceUpdateListener
    ) {
        Thread {
            repeat(10) {
                try {
                    val linkProperties =
                        connectivityManager.getLinkProperties(network)

                    val interfaceName = linkProperties?.interfaceName

                    if (!interfaceName.isNullOrBlank()) {
                        val networkInterface =
                            AndroidNetworkInterface.getByName(interfaceName)

                        if (networkInterface != null) {
                            listener.updateDefaultInterface(
                                interfaceName,
                                networkInterface.index,
                                false,
                                false
                            )

                            listener.updateNetworkPath(interfaceName)

                            Log.i(
                                "NEBULA",
                                "Default interface: $interfaceName, " +
                                        "index=${networkInterface.index}"
                            )

                            return@Thread
                        }
                    }
                } catch (e: Exception) {
                    Log.w(
                        "NEBULA",
                        "Waiting for physical interface",
                        e
                    )
                }

                Thread.sleep(100)
            }

            Log.e(
                "NEBULA",
                "Could not resolve physical network interface"
            )
        }.start()
    }

    override fun getInterfaces(): NetworkInterfaceIterator {
        val result =
            mutableListOf<io.throneproj.mobile.NetworkInterface>()

        val javaInterfaces =
            mutableMapOf<String, AndroidNetworkInterface>()

        try {
            val enumeration =
                AndroidNetworkInterface.getNetworkInterfaces()

            if (enumeration != null) {
                while (enumeration.hasMoreElements()) {
                    val item = enumeration.nextElement()
                    javaInterfaces[item.name] = item
                }
            }

            for (network in connectivityManager.allNetworks) {
                try {
                    val capabilities =
                        connectivityManager.getNetworkCapabilities(network)
                            ?: continue

                    if (capabilities.hasTransport(
                            NetworkCapabilities.TRANSPORT_VPN
                        )
                    ) {
                        continue
                    }

                    if (!capabilities.hasCapability(
                            NetworkCapabilities.NET_CAPABILITY_INTERNET
                        )
                    ) {
                        continue
                    }

                    val linkProperties =
                        connectivityManager.getLinkProperties(network)
                            ?: continue

                    val interfaceName =
                        linkProperties.interfaceName ?: continue

                    val androidInterface =
                        javaInterfaces[interfaceName] ?: continue

                    val item =
                        io.throneproj.mobile.NetworkInterface()

                    item.setName(interfaceName)
                    item.setIndex(androidInterface.index)

                    item.setMTU(
                        try {
                            androidInterface.mtu
                        } catch (_: Exception) {
                            1500
                        }
                    )

                    item.setAddresses(
                        StringArray(
                            androidInterface.interfaceAddresses.mapNotNull {
                                it.toPrefix()
                            }
                        )
                    )

                    item.setDNSServer(
                        StringArray(
                            linkProperties.dnsServers.mapNotNull {
                                it.hostAddress
                            }
                        )
                    )

                    item.setGateway(
                        StringArray(
                            linkProperties.routes
                                .filter {
                                    it.destination.prefixLength == 0
                                }
                                .mapNotNull { it.gateway }
                                .filterNot {
                                    it.isAnyLocalAddress
                                }
                                .mapNotNull { it.hostAddress }
                        )
                    )

                    val type = when {
                        capabilities.hasTransport(
                            NetworkCapabilities.TRANSPORT_WIFI
                        ) -> Mobile.InterfaceTypeWIFI

                        capabilities.hasTransport(
                            NetworkCapabilities.TRANSPORT_CELLULAR
                        ) -> Mobile.InterfaceTypeCellular

                        capabilities.hasTransport(
                            NetworkCapabilities.TRANSPORT_ETHERNET
                        ) -> Mobile.InterfaceTypeEthernet

                        else -> Mobile.InterfaceTypeOther
                    }

                    item.setType(type)

                    var interfaceFlags = 0

                    if (androidInterface.isUp) {
                        interfaceFlags =
                            interfaceFlags or OsConstants.IFF_UP
                    }

                    interfaceFlags =
                        interfaceFlags or OsConstants.IFF_RUNNING

                    if (androidInterface.isLoopback) {
                        interfaceFlags =
                            interfaceFlags or OsConstants.IFF_LOOPBACK
                    }

                    if (androidInterface.isPointToPoint) {
                        interfaceFlags =
                            interfaceFlags or OsConstants.IFF_POINTOPOINT
                    }

                    if (androidInterface.supportsMulticast()) {
                        interfaceFlags =
                            interfaceFlags or OsConstants.IFF_MULTICAST
                    }

                    item.setFlags(interfaceFlags)

                    item.setMetered(
                        !capabilities.hasCapability(
                            NetworkCapabilities.NET_CAPABILITY_NOT_METERED
                        )
                    )

                    result.add(item)

                    Log.d(
                        "NEBULA",
                        "Found interface: $interfaceName " +
                                "(${androidInterface.index})"
                    )

                } catch (e: Exception) {
                    Log.w(
                        "NEBULA",
                        "Could not read network interface",
                        e
                    )
                }
            }
        } catch (e: Exception) {
            Log.e("NEBULA", "getInterfaces failed", e)
        }

        Log.i(
            "NEBULA",
            "Physical interfaces found: ${result.size}"
        )

        return InterfaceArray(result.iterator())
    }

    override fun findConnectionOwner(
        ipProtocol: Int,
        sourceAddress: String,
        sourcePort: Int,
        destinationAddress: String,
        destinationPort: Int
    ): ConnectionOwner {
        return ConnectionOwner()
    }

    override fun packageNamesByUid(uid: Int): StringIterator {
        return StringArray(emptyList())
    }

    override fun localDNSTransport(): LocalDNSTransport? = null

    override fun readWIFIState(): WIFIState? = null

    override fun clearDNSCache() {
    }

    override fun sendNotification(notification: Notification) {
    }

    override fun cancelNotification(
        identifier: String,
        typeID: Int
    ) {
    }

    private class InterfaceArray(
        private val iterator:
        Iterator<io.throneproj.mobile.NetworkInterface>
    ) : NetworkInterfaceIterator {

        override fun hasNext(): Boolean = iterator.hasNext()

        override fun next(): io.throneproj.mobile.NetworkInterface {
            return iterator.next()
        }
    }

    private class StringArray(
        values: List<String>
    ) : StringIterator {

        private val items = values.toList()
        private var position = 0

        override fun len(): Int = items.size

        override fun hasNext(): Boolean {
            return position < items.size
        }

        override fun next(): String {
            return items[position++]
        }
    }

    private fun java.net.InterfaceAddress.toPrefix(): String? {
        val hostAddress = address.hostAddress?.substringBefore('%')
            ?.takeIf { it.isNotBlank() } ?: return null
        return "$hostAddress/$networkPrefixLength"
    }
}
