package com.alalamia.aicommerce

import java.net.HttpURLConnection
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
        return candidates.firstOrNull { endpoint -> checkHealth(endpoint) }
    }

    fun checkHealth(endpoint: Endpoint): Boolean {
        val uri = runCatching { URI(endpoint.baseUrl) }.getOrNull() ?: return false
        if (uri.scheme !in setOf("http", "https")) return false
        if (endpoint.external && uri.scheme != "https") return false
        return runCatching {
            val connection = URL(endpoint.baseUrl.trimEnd('/') + "/health").openConnection() as HttpURLConnection
            connection.connectTimeout = timeoutMs
            connection.readTimeout = timeoutMs
            connection.requestMethod = "GET"
            connection.instanceFollowRedirects = false
            connection.responseCode in 200..299
        }.getOrDefault(false)
    }

    fun <T> withRetry(operation: (Endpoint) -> T): T {
        val endpoint = chooseEndpoint() ?: error("لا يوجد عنوان Backend معتمد ومتاح")
        var lastError: Throwable? = null
        repeat(maxAttempts.coerceAtLeast(1)) {
            try { return operation(endpoint) } catch (error: Throwable) { lastError = error }
        }
        throw lastError ?: IllegalStateException("فشل الاتصال")
    }
}
