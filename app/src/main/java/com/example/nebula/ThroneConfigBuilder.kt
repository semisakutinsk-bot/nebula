
package com.example.nebula

import android.util.Base64
import org.json.JSONArray
import org.json.JSONObject
import java.net.ServerSocket
import java.util.UUID

data class ThroneVpnConfig(
    val coreConfig: String,
    val xrayConfig: String? = null,
    val needXray: Boolean = false
)

object ThroneConfigBuilder {

    private const val TAG = "NEBULA-CONFIG"

    private val allowedFlows = setOf(
        "",
        "xtls-rprx-vision",
        "xtls-rprx-vision-udp443"
    )

    fun build(
        profile: NebulaProfile,
        ipv6Enabled: Boolean = true
    ): ThroneVpnConfig {
        val protocol = profile.protocol
            .lowercase()
            .replace("-", "")
            .replace(" ", "")




        return when (protocol) {
            "hysteria2", "hy2" -> ThroneVpnConfig(
                coreConfig = SingBoxConfigBuilder.build(profile, ipv6Enabled)
            )

            "vless" -> buildVless(profile, ipv6Enabled)

            else -> throw IllegalArgumentException(
                "NEBULA: unsupported protocol: ${profile.protocol}"
            )
        }
    }

    fun buildForUrlTest(
        profile: NebulaProfile,
        ipv6Enabled: Boolean = true
    ): ThroneVpnConfig {
        val config = build(profile, ipv6Enabled)
        val core = org.json.JSONObject(config.coreConfig)

        // Keep real proxy outbounds, but remove VPN TUN inbound.
        core.put("inbounds", org.json.JSONArray())

        return config.copy(coreConfig = core.toString())
    }
    private fun buildVless(
        profile: NebulaProfile,
        ipv6Enabled: Boolean
    ): ThroneVpnConfig {
        validateVlessProfile(profile)

        val security = resolveSecurity(profile)
        val network = resolveNetwork(profile.network)

        if (security == "reality") {
            require(network in setOf("tcp", "xhttp", "grpc")) {
                "NEBULA: Reality supports only TCP, XHTTP and gRPC transports"
            }

            validateReality(profile)
        }

        val port = ServerSocket(0).use { it.localPort }
        val auth = UUID.randomUUID().toString().replace("-", "")

        val core = JSONObject().apply {
            put("log", JSONObject().apply {
                put("level", "debug")
                put("timestamp", true)
            })

            put("dns", JSONObject().apply {
                put(
                    "servers",
                    JSONArray().put(
                        JSONObject().apply {
                            put("type", "tcp")
                            put("tag", "dns-remote")
                            put("server", "1.1.1.1")
                            put("server_port", 53)
                            put("detour", "proxy")
                        }
                    )
                )
                put("final", "dns-remote")
            })

            put(
                "inbounds",
                JSONArray().put(
                    JSONObject().apply {
                        put("type", "tun")
                        put("tag", "tun-in")
                        put(
                            "address",
                            JSONArray().apply {
                                put("172.19.0.1/30")
                                if (ipv6Enabled) {
                                    put("fdfe:dcba:9876::1/126")
                                }
                            }
                        )
                        put("mtu", 1400)
                        put("auto_route", true)
                        put("strict_route", true)
                        put("stack", "gvisor")
                    }
                )
            )

            put(
                "outbounds",
                JSONArray().apply {
                    put(
                        JSONObject().apply {
                            put("type", "socks")
                            put("tag", "proxy")
                            put("server", "127.0.0.1")
                            put("server_port", port)
                            put("version", "5")
                            put("username", auth)
                            put("password", auth)
                        }
                    )

                    put(
                        JSONObject().apply {
                            put("type", "direct")
                            put("tag", "direct")
                        }
                    )

                    put(
                        JSONObject().apply {
                            put("type", "block")
                            put("tag", "block")
                        }
                    )
                }
            )

            put("route", JSONObject().apply {
                put("auto_detect_interface", true)
                put("rules", JSONArray().put(
                    JSONObject().apply {
                        put("protocol", "dns")
                        put("action", "hijack-dns")
                    }
                ))
                put("final", "proxy")
            })
        }

        val xray = JSONObject().apply {
            put("log", JSONObject().apply {
                put("loglevel", "debug")
            })



            put(
                "inbounds",
                JSONArray().put(
                    JSONObject().apply {
                        put("tag", "nebula-bridge")
                        put("listen", "127.0.0.1")
                        put("port", port)
                        put("protocol", "socks")
                        put(
                            "settings",
                            JSONObject().apply {
                                put("auth", "password")
                                put("udp", true)
                                put(
                                    "accounts",
                                    JSONArray().put(
                                        JSONObject().apply {
                                            put("user", auth)
                                            put("pass", auth)
                                        }
                                    )
                                )
                            }
                        )
                    }
                )
            )

            put(
                "outbounds",
                JSONArray().put(
                    buildXrayVlessOutbound(profile, security, network)
                )
            )

            put("routing", JSONObject().apply {
                put("domainStrategy", "AsIs")
                put(
                    "rules",
                    JSONArray().put(
                        JSONObject().apply {
                            put("type", "field")
                            put(
                                "inboundTag",
                                JSONArray().put("nebula-bridge")
                            )
                            put("outboundTag", "proxy")
                        }
                    )
                )
            })
        }

        android.util.Log.d(
            TAG,
            """
    VLESS CONFIG CHECK:
    profile.security=${profile.security}
    profile.network=${profile.network}
    resolved.security=$security
    resolved.network=$network
    hasPublicKey=${profile.publicKey.isNotBlank()}
    sni=${profile.sni}
    fingerprint=${profile.fingerprint}
    shortId=${profile.shortId}
    flow=${profile.flow}
    streamSettings=${xray.getJSONArray("outbounds")
                .getJSONObject(0)
                .getJSONObject("streamSettings")}
    """.trimIndent()
        )

        return ThroneVpnConfig(
            coreConfig = core.toString(),
            xrayConfig = xray.toString(),
            needXray = true
        )
    }

    private fun validateVlessProfile(profile: NebulaProfile) {
        require(profile.server.isNotBlank()) {
            "NEBULA: VLESS server address is missing"
        }

        require(profile.server.none { it.isWhitespace() }) {
            "NEBULA: invalid VLESS server address"
        }

        require(profile.port in 1..65535) {
            "NEBULA: invalid VLESS server port: ${profile.port}"
        }

        require(profile.uuid.isNotBlank()) {
            "NEBULA: VLESS UUID is missing"
        }

        val validUuid = runCatching {
            UUID.fromString(profile.uuid)
        }.isSuccess

        require(validUuid) {
            "NEBULA: invalid VLESS UUID"
        }

        require(profile.flow in allowedFlows) {
            "NEBULA: unsupported VLESS flow: ${profile.flow}"
        }
    }

    private fun resolveSecurity(profile: NebulaProfile): String {
        val declared = profile.security.trim().lowercase()
        val hasPublicKey = profile.publicKey.isNotBlank()

        if (hasPublicKey) {
            require(declared.isEmpty() || declared == "reality") {
                "NEBULA: Reality public key conflicts with security=$declared"
            }
            return "reality"
        }

        require(profile.pqv.isBlank()) {
            "NEBULA: MLDSA65 key supplied without a Reality public key"
        }

        return when (declared) {
            "", "none" -> "none"
            "tls" -> "tls"
            "reality" -> throw IllegalArgumentException(
                "NEBULA: Reality public key (pbk) is missing"
            )
            else -> throw IllegalArgumentException(
                "NEBULA: unsupported VLESS security: $declared"
            )
        }
    }

    private fun resolveNetwork(value: String): String {
        return when (value.trim().lowercase()) {
            "", "tcp", "raw" -> "tcp"
            "ws", "websocket" -> "ws"
            "grpc" -> "grpc"
            "httpupgrade" -> "httpupgrade"
            "xhttp", "splithttp" -> "xhttp"
            else -> throw IllegalArgumentException(
                "NEBULA: unsupported Xray transport: $value"
            )
        }
    }

    private fun validateReality(profile: NebulaProfile) {
        validateRawUrlBase64(
            value = profile.publicKey,
            expectedLength = 32,
            field = "Reality public key (pbk)"
        )

        if (profile.pqv.isNotBlank()) {
            validateRawUrlBase64(
                value = profile.pqv,
                expectedLength = 1952,
                field = "MLDSA65 verification key (pqv)"
            )
        }

        if (profile.shortId.isNotBlank()) {
            require(
                profile.shortId.length <= 16 &&
                        profile.shortId.length % 2 == 0 &&
                        profile.shortId.matches(Regex("^[0-9a-fA-F]+$"))
            ) {
                "NEBULA: invalid Reality short ID (sid)"
            }
        }

        if (profile.spiderX.isNotBlank()) {
            require(profile.spiderX.startsWith("/")) {
                "NEBULA: Reality spiderX (spx) must start with /"
            }
        }
    }

    private fun validateRawUrlBase64(
        value: String,
        expectedLength: Int,
        field: String
    ) {
        require(
            value.isNotBlank() &&
                    value.matches(Regex("^[A-Za-z0-9_-]+$"))
        ) {
            "NEBULA: invalid Base64URL value for $field"
        }

        val decoded = try {
            Base64.decode(
                value,
                Base64.URL_SAFE or Base64.NO_PADDING or Base64.NO_WRAP
            )
        } catch (_: IllegalArgumentException) {
            throw IllegalArgumentException(
                "NEBULA: cannot decode $field"
            )
        }

        require(decoded.size == expectedLength) {
            "NEBULA: $field must decode to $expectedLength bytes, got ${decoded.size}"
        }
    }

    private fun buildXrayVlessOutbound(
        profile: NebulaProfile,
        security: String,
        network: String
    ): JSONObject {
        val settings = JSONObject().apply {
            put("address", profile.server)
            put("port", profile.port)
            put("id", profile.uuid)
            put("encryption", profile.encryption)

            if (profile.flow.isNotBlank()) {
                put("flow", profile.flow)
            }
        }

        return JSONObject().apply {
            put("tag", "proxy")
            put("protocol", "vless")
            put("settings", settings)
            put(
                "streamSettings",
                buildStreamSettings(profile, security, network)
            )
        }
    }

    private fun buildStreamSettings(
        profile: NebulaProfile,
        security: String,
        network: String
    ): JSONObject {
        val result = JSONObject().apply {
            put("network", network)
            put("security", security)
        }

        when (network) {
            "ws" -> result.put(
                "wsSettings",
                JSONObject().apply {
                    if (profile.path.isNotBlank()) {
                        put("path", profile.path)
                    }

                    if (profile.hostHeader.isNotBlank()) {
                        put(
                            "headers",
                            JSONObject().put("Host", profile.hostHeader)
                        )
                    }
                }
            )

            "grpc" -> result.put(
                "grpcSettings",
                JSONObject().apply {
                    put("serviceName", profile.serviceName)
                }
            )

            "httpupgrade" -> result.put(
                "httpupgradeSettings",
                JSONObject().apply {
                    put("path", profile.path)
                    put("host", profile.hostHeader)
                }
            )

            "xhttp" -> result.put(
                "xhttpSettings",
                JSONObject().apply {
                    put("path", profile.path)
                    put("host", profile.hostHeader)
                }
            )
        }

        if (security == "reality") {
            result.put(
                "realitySettings",
                JSONObject().apply {
                    put(
                        "serverName",
                        profile.sni.ifBlank { profile.server }
                    )
                    put(
                        "fingerprint",
                        profile.fingerprint.ifBlank { "chrome" }
                    )
                    put("password", profile.publicKey)

                    if (profile.shortId.isNotBlank()) {
                        put("shortId", profile.shortId)
                    }

                    if (profile.spiderX.isNotBlank()) {
                        put("spiderX", profile.spiderX)
                    }

                }
            )
        }

        if (security == "tls") {
            result.put(
                "tlsSettings",
                JSONObject().apply {
                    put(
                        "serverName",
                        profile.sni.ifBlank { profile.server }
                    )

                    if (profile.fingerprint.isNotBlank()) {
                        put("fingerprint", profile.fingerprint)
                    }

                    put("allowInsecure", profile.allowInsecure)
                }
            )
        }

        return result
    }
}

