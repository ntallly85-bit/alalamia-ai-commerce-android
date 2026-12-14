package com.alalamia.aicommerce

import java.net.HttpURLConnection
import java.net.URI
import java.net.URL

/** Centralized Android-to-Backend connection policy. No LAN discovery or manual endpoint input. */
class ConnectionManager(
    private val baseUrl: String = BackendConfig.baseUrl,
    private val healthPath: String = BackendConfig.healthPath,
    private val timeoutMs: Int = 5000,
    private val maxAttempts: Int = 3
) {
    data class Endpoint(val baseUrl: String, val external: Boolean)

    fun endpoint(): Endpoint {
        val normalized = baseUrl.trim().trimEnd('/')
        val uri = runCatching { URI(normalized) }.getOrNull()
            ?: error("عنوان Backend غير صالح")
        require(uri.scheme in setOf("http", "https")) { "مخطط Backend غير مدعوم" }
        require(!(uri.host.isNullOrBlank())) { "عنوان Backend بلا مضيف" }
        val local = isLocalHost(uri.host)
        require(local || uri.scheme == "https") { "الاتصال الخارجي يتطلب HTTPS" }
        val external = !local
        return Endpoint(normalized, external)
    }

    fun checkHealth(endpoint: Endpoint = endpoint()): Boolean {
        val connection = runCatching {
            (URL(endpoint.baseUrl + "/" + healthPath.trimStart('/')).openConnection() as HttpURLConnection).apply {
                connectTimeout = timeoutMs
                readTimeout = timeoutMs
                requestMethod = "GET"
                instanceFollowRedirects = false
                setRequestProperty("Accept", "application/json")
            }
        }.getOrNull() ?: return false
        return runCatching {
            connection.connect()
            connection.responseCode in 200..299
        }.getOrDefault(false).also { connection.disconnect() }
    }

    fun <T> withRetry(operation: (Endpoint) -> T): T {
        val selected = endpoint()
        var lastError: Throwable? = null
        repeat(maxAttempts.coerceAtLeast(1)) { attempt ->
            try {
                return operation(selected)
            } catch (error: Throwable) {
                lastError = error
                if (attempt + 1 < maxAttempts) Thread.sleep(backoffMs(attempt))
            }
        }
        throw lastError ?: IllegalStateException("فشل الاتصال بـ Backend")
    }

    fun backoffMs(attempt: Int): Long = (1000L * (1L shl attempt.coerceIn(0, 5))).coerceAtMost(30_000L)

    // Loopback, mDNS and RFC1918/link-local addresses are the trusted local LAN the
    // Windows hub lives on; anything else counts as external and must use HTTPS.
    private fun isLocalHost(host: String): Boolean {
        val name = host.trim().lowercase().removeSurrounding("[", "]")
        if (name == "localhost" || name == "::1" || name.endsWith(".local")) return true
        if (name.isNotEmpty() && !name.contains('.') && !name.contains(':')) return true
        val octets = name.split('.').map { it.toIntOrNull() ?: return false }
        if (octets.size != 4 || octets.any { it !in 0..255 }) return false
        val (a, b) = octets
        return a == 127 ||
            a == 10 ||
            (a == 192 && b == 168) ||
            (a == 172 && b in 16..31) ||
            (a == 169 && b == 254)
    }
}

object BackendConfig {
    const val baseUrl: String = BuildConfig.BACKEND_BASE_URL
    const val healthPath: String = BuildConfig.BACKEND_HEALTH_PATH
}
