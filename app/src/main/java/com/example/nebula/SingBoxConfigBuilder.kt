
package com.example.nebula

import org.json.JSONArray
import org.json.JSONObject

object SingBoxConfigBuilder {

    fun build(
        profile: NebulaProfile,
        ipv6Enabled: Boolean = true
    ): String {
        val normalizedProtocol = profile.protocol
            .lowercase()
            .replace("-", "")
            .replace(" ", "")

        val outbound = when (normalizedProtocol) {
            "vless" -> buildVless(profile)
            "hysteria2", "hy2" -> buildHysteria2(profile)
            else -> throw IllegalArgumentException(
                "NEBULA: unsupported sing-box protocol: ${profile.protocol}"
            )
        }

        val config = JSONObject()

        config.put("log", JSONObject().apply {
            put("level", "debug")
            put("timestamp", true)
        })

        config.put("dns", JSONObject().apply {
            put("servers", JSONArray().put(
                JSONObject().apply {
                    put("type", "tcp")
                    put("tag", "dns-remote")
                    put("server", "1.1.1.1")
                    put("server_port", 53)
                    put("detour", "proxy")
                }
            ))
            put("final", "dns-remote")
        })

        config.put("inbounds", JSONArray().put(
            JSONObject().apply {
                put("type", "tun")
                put("tag", "tun-in")
                put("address", JSONArray().apply {
                    put("172.19.0.1/30")
                    if (ipv6Enabled) {
                        put("fdfe:dcba:9876::1/126")
                    }
                })
                put("mtu", 1400)
                put("auto_route", true)
                put("strict_route", true)
                put("stack", "gvisor")
            }
        ))

        config.put("outbounds", JSONArray().apply {
            put(outbound)

            put(JSONObject().apply {
                put("type", "direct")
                put("tag", "direct")
            })

            put(JSONObject().apply {
                put("type", "block")
                put("tag", "block")
            })
        })

        config.put("route", JSONObject().apply {
            put("auto_detect_interface", true)
            put("final", "proxy")
        })

        return config.toString(2)
    }

    private fun buildVless(profile: NebulaProfile): JSONObject {
        require(profile.uuid.isNotBlank()) {
            "NEBULA: VLESS UUID is missing"
        }

        val outbound = JSONObject().apply {
            put("type", "vless")
            put("tag", "proxy")
            put("server", profile.server)
            put("server_port", profile.port)
            put("uuid", profile.uuid)
        }

        if (profile.flow.isNotBlank()) {
            outbound.put("flow", profile.flow)
        }

        val hasReality = profile.publicKey.isNotBlank()

        if (
            profile.security.equals("tls", true) ||
            profile.security.equals("reality", true) ||
            hasReality
        ) {
            outbound.put("tls", buildTls(profile))
        }

        val network = profile.network.lowercase()

        if (network.isNotBlank() && network != "tcp") {
            outbound.put("transport", buildTransport(profile))
        }

        return outbound
    }

    private fun buildHysteria2(profile: NebulaProfile): JSONObject {
        require(profile.password.isNotBlank()) {
            "NEBULA: Hysteria2 password is missing"
        }

        return JSONObject().apply {
            put("type", "hysteria2")
            put("tag", "proxy")
            put("server", profile.server)
            put("server_port", profile.port)
            put("password", profile.password)

            if (profile.obfs.isNotBlank()) {
                require(profile.obfsPassword.isNotBlank()) {
                    "NEBULA: Hysteria2 obfuscation password is missing"
                }
                put("obfs", JSONObject().apply {
                    put("type", profile.obfs.lowercase())
                    put("password", profile.obfsPassword)
                })
            }

            // Hysteria 2 always uses TLS.
            put("tls", buildTls(profile, useUtls = false, alpnProtocols = profile.alpn))
        }
    }

    private fun buildTls(profile: NebulaProfile, useUtls: Boolean = true, alpnProtocols: List<String> = emptyList()): JSONObject {
        return JSONObject().apply {
            put("enabled", true)

            val serverName = profile.sni.ifBlank {
                profile.server
            }

            put("server_name", serverName)

            if (alpnProtocols.isNotEmpty()) {
                put("alpn", JSONArray().apply {
                    alpnProtocols.forEach { put(it) }
                })
            }

            if (useUtls && profile.fingerprint.isNotBlank()) {
                put("utls", JSONObject().apply {
                    put("enabled", true)
                    put("fingerprint", profile.fingerprint)
                })
            }

            if (profile.allowInsecure) {
                put("insecure", true)
            }

            // REALITY configuration.
            // mldsa65_verify is intentionally omitted:
            // libbox 1.14.0 does not support this field.
            if (profile.publicKey.isNotBlank()) {
                put("reality", JSONObject().apply {
                    put("enabled", true)
                    put("public_key", profile.publicKey)

                    if (profile.shortId.isNotBlank()) {
                        put("short_id", profile.shortId)
                    }
                })
            }
        }
    }

    private fun buildTransport(profile: NebulaProfile): JSONObject {
        val network = profile.network.lowercase()

        return JSONObject().apply {
            put("type", network)

            when (network) {
                "ws" -> {
                    if (profile.path.isNotBlank()) {
                        put("path", profile.path)
                    }

                    if (profile.hostHeader.isNotBlank()) {
                        put("headers", JSONObject().apply {
                            put("Host", profile.hostHeader)
                        })
                    }
                }

                "http" -> {
                    if (profile.path.isNotBlank()) {
                        put("path", profile.path)
                    }

                    if (profile.hostHeader.isNotBlank()) {
                        put(
                            "host",
                            JSONArray().put(profile.hostHeader)
                        )
                    }
                }

                "httpupgrade" -> {
                    if (profile.path.isNotBlank()) {
                        put("path", profile.path)
                    }

                    if (profile.hostHeader.isNotBlank()) {
                        put("host", profile.hostHeader)
                    }
                }

                "grpc" -> {
                    if (profile.serviceName.isNotBlank()) {
                        put("service_name", profile.serviceName)
                    }
                }

                else -> {
                    throw IllegalArgumentException(
                        "NEBULA: unsupported transport: ${profile.network}"
                    )
                }
            }
        }
    }
}



