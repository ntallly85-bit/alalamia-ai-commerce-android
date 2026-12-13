package com.alalamia.aicommerce

import org.json.JSONObject
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.HttpURLConnection
import java.net.InetAddress
import java.net.URI
import java.net.URL

class ConnectionManager(
    private val localBaseUrl: String?,
    private val externalBaseUrl: String?,
    private val timeoutMs: Int = 5000,
    private val maxAttempts: Int = 3
) {
    data class Endpoint(val baseUrl: String, val external: Boolean)

    fun chooseEndpoint(): Endpoint? {
        val candidates = listOfNotNull(
            localBaseUrl?.trim()?.takeIf { it.isNotEmpty() }?.let { Endpoint(it, false) },
            externalBaseUrl?.trim()?.takeIf { it.isNotEmpty() }?.let { Endpoint(it, true) }
        )
        return candidates.firstOrNull { checkHealth(it) }
    }

    fun discover(): Endpoint? {
        val request = "ALALAMIA_DISCOVER_V1".toByteArray(Charsets.UTF_8)
        return runCatching {
            DatagramSocket().use { socket ->
                socket.broadcast = true
                socket.soTimeout = timeoutMs
                val packet = DatagramPacket(request, request.size, InetAddress.getByName("255.255.255.255"), DISCOVERY_PORT)
                socket.send(packet)
                val buffer = ByteArray(2048)
                val response = DatagramPacket(buffer, buffer.size)
                socket.receive(response)
                val json = JSONObject(String(response.data, 0, response.length, Charsets.UTF_8))
                val url = json.optString("baseUrl").trim()
                if (url.isBlank()) null else Endpoint(url, false).takeIf { checkHealth(it) }
            }
        }.getOrNull()
    }

    fun checkHealth(endpoint: Endpoint): Boolean {
        val uri = runCatching { URI(endpoint.baseUrl) }.getOrNull() ?: return false
        if (uri.scheme !in setOf("http", "https")) return false
        if (endpoint.external && uri.scheme != "https") return false
        return runCatching {
            (URL(endpoint.baseUrl.trimEnd('/') + "/health").openConnection() as HttpURLConnection).run {
                connectTimeout = timeoutMs
                readTimeout = timeoutMs
                requestMethod = "GET"
                instanceFollowRedirects = false
                responseCode in 200..299
            }
        }.getOrDefault(false)
    }

    fun <T> withRetry(operation: (Endpoint) -> T): T {
        val endpoint = chooseEndpoint() ?: error("لا يوجد Backend متاح داخل الشبكة")
        var lastError: Throwable? = null
        repeat(maxAttempts.coerceAtLeast(1)) {
            try { return operation(endpoint) } catch (error: Throwable) { lastError = error }
        }
        throw lastError ?: IllegalStateException("فشل الاتصال")
    }

    companion object { const val DISCOVERY_PORT = 4712 }
}
