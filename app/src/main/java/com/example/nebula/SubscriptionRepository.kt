package com.example.nebula

import android.content.Context
import android.util.Base64
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.nio.charset.StandardCharsets
import java.util.UUID

data class NebulaSubscription(
    val id: String,
    val name: String,
    val url: String,
    val updatedAt: Long,
    val profileLinks: List<String>
)

data class SubscriptionUpdateResult(
    val subscription: NebulaSubscription,
    val imported: Int,
    val skipped: Int
)

object SubscriptionRepository {

    private const val PREFS_NAME = "nebula_subscriptions"
    private const val KEY_SUBSCRIPTIONS = "subscriptions_v1"
    private const val MAX_RESPONSE_SIZE = 2 * 1024 * 1024

    private fun prefs(context: Context) =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun getAll(context: Context): List<NebulaSubscription> {
        val raw = prefs(context).getString(KEY_SUBSCRIPTIONS, null)
            ?: return emptyList()

        return try {
            val array = JSONArray(raw)
            buildList {
                for (i in 0 until array.length()) {
                    val item = array.optJSONObject(i) ?: continue
                    val links = item.optJSONArray("profiles") ?: JSONArray()

                    add(
                        NebulaSubscription(
                            id = item.optString("id"),
                            name = item.optString("name"),
                            url = item.optString("url"),
                            updatedAt = item.optLong("updatedAt"),
                            profileLinks = buildList {
                                for (j in 0 until links.length()) {
                                    val link = links.optString(j).trim()
                                    if (link.isNotEmpty()) add(link)
                                }
                            }
                        )
                    )
                }
            }
        } catch (_: Exception) {
            emptyList()
        }
    }

    private fun saveAll(
        context: Context,
        subscriptions: List<NebulaSubscription>
    ) {
        val array = JSONArray()

        subscriptions.forEach { subscription ->
            val links = JSONArray()
            subscription.profileLinks.forEach { links.put(it) }

            array.put(
                JSONObject()
                    .put("id", subscription.id)
                    .put("name", subscription.name)
                    .put("url", subscription.url)
                    .put("updatedAt", subscription.updatedAt)
                    .put("profiles", links)
            )
        }

        prefs(context).edit()
            .putString(KEY_SUBSCRIPTIONS, array.toString())
            .apply()
    }

    fun add(
        context: Context,
        name: String,
        url: String
    ): NebulaSubscription {
        require(url.startsWith("https://", true) ||
                url.startsWith("http://", true)) {
            "Subscription URL must use HTTP or HTTPS"
        }

        val subscription = NebulaSubscription(
            id = UUID.randomUUID().toString(),
            name = name.trim().ifEmpty { "Subscription" },
            url = url.trim(),
            updatedAt = 0L,
            profileLinks = emptyList()
        )

        saveAll(context, getAll(context) + subscription)
        return subscription
    }

    fun remove(
        context: Context,
        subscriptionId: String
    ) {
        saveAll(
            context,
            getAll(context).filterNot { it.id == subscriptionId }
        )
    }

    fun removeProfileLink(
        context: Context,
        rawLink: String
    ) {
        val updated = getAll(context).map { subscription ->
            subscription.copy(
                profileLinks = subscription.profileLinks.filterNot {
                    it == rawLink
                }
            )
        }

        saveAll(context, updated)
    }

    fun removeProfileFromSubscription(
        context: Context,
        subscriptionId: String,
        rawLink: String
    ) {
        val updated = getAll(context).map { subscription ->
            if (subscription.id == subscriptionId) {
                subscription.copy(
                    profileLinks = subscription.profileLinks.filterNot {
                        it == rawLink
                    }
                )
            } else {
                subscription
            }
        }
        saveAll(context, updated)
    }

    fun updateName(
        context: Context,
        subscriptionId: String,
        name: String
    ) {
        val updated = getAll(context).map {
            if (it.id == subscriptionId) it.copy(name = name.trim()) else it
        }
        saveAll(context, updated)
    }

    fun refresh(
        context: Context,
        subscriptionId: String,
        isValidProfile: (String) -> Boolean
    ): SubscriptionUpdateResult {
        val subscriptions = getAll(context)
        val old = subscriptions.firstOrNull { it.id == subscriptionId }
            ?: error("Subscription not found")

        val connection = URL(old.url).openConnection() as HttpURLConnection

        try {
            connection.requestMethod = "GET"
            connection.connectTimeout = 15_000
            connection.readTimeout = 15_000
            connection.instanceFollowRedirects = true
            connection.setRequestProperty(
                "User-Agent",
                "Nebula Android VPN"
            )

            val responseCode = connection.responseCode
            if (responseCode !in 200..299) {
                error("Subscription server returned HTTP $responseCode")
            }

            val body = connection.inputStream.use { input ->
                val output = java.io.ByteArrayOutputStream()
                val buffer = ByteArray(8192)
                var total = 0

                while (true) {
                    val count = input.read(buffer)
                    if (count < 0) break

                    total += count
                    if (total > MAX_RESPONSE_SIZE) {
                        error("Subscription response is too large")
                    }

                    output.write(buffer, 0, count)
                }

                output.toByteArray()
            }

            if (body.isEmpty()) error("Subscription response is empty")

            val content = decodeContent(
                String(body, StandardCharsets.UTF_8)
            )

            val candidates = content
                .lineSequence()
                .map { it.trim() }
                .filter { it.startsWith("vless://", true) ||
                          it.startsWith("hysteria2://", true) ||
                          it.startsWith("hy2://", true) }
                .distinct()
                .toList()

            val valid = candidates.filter(isValidProfile).distinct()

            if (valid.isEmpty()) {
                error("No supported profiles found in subscription")
            }

            val updated = old.copy(
                updatedAt = System.currentTimeMillis(),
                profileLinks = valid
            )

            saveAll(
                context,
                subscriptions.map {
                    if (it.id == subscriptionId) updated else it
                }
            )

            return SubscriptionUpdateResult(
                subscription = updated,
                imported = valid.size,
                skipped = candidates.size - valid.size
            )
        } finally {
            connection.disconnect()
        }
    }

    private fun decodeContent(raw: String): String {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return ""

        if (trimmed.contains("://")) return trimmed

        val compact = trimmed.filterNot { it.isWhitespace() }

        val decoded = try {
            val normalized = compact
                .replace('-', '+')
                .replace('_', '/')

            val padded = normalized + "=".repeat(
                (4 - normalized.length % 4) % 4
            )

            String(
                Base64.decode(padded, Base64.DEFAULT),
                StandardCharsets.UTF_8
            )
        } catch (_: Exception) {
            return trimmed
        }

        return if (decoded.contains("://")) decoded else trimmed
    }
}
