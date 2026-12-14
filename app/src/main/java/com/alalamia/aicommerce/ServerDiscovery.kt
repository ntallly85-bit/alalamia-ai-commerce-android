package com.alalamia.aicommerce

import org.json.JSONObject
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.NetworkInterface
import java.net.SocketTimeoutException

/**
 * Finds the Windows hub on the local network by broadcasting a probe on UDP 4712 and reading the
 * hub's advertised base URLs. Discovery only produces candidates; ConnectionManager still enforces
 * the transport policy (HTTP only for private LAN addresses, HTTPS otherwise).
 */
class ServerDiscovery(private val port: Int = 4712, private val timeoutMs: Int = 1500) {
    data class Server(val baseUrls: List<String>, val externalBaseUrl: String?)

    fun discover(): Server? {
        val probe = PROBE.toByteArray(Charsets.UTF_8)
        DatagramSocket().use { socket ->
            socket.broadcast = true
            socket.soTimeout = 400
            broadcastTargets().forEach { target ->
                runCatching { socket.send(DatagramPacket(probe, probe.size, target, port)) }
            }
            val deadline = System.currentTimeMillis() + timeoutMs
            val buffer = ByteArray(4096)
            while (System.currentTimeMillis() < deadline) {
                val packet = DatagramPacket(buffer, buffer.size)
                try {
                    socket.receive(packet)
                } catch (_: SocketTimeoutException) {
                    continue
                }
                val parsed = runCatching {
                    JSONObject(String(packet.data, 0, packet.length, Charsets.UTF_8))
                }.getOrNull() ?: continue
                if (parsed.optString("service") != SERVICE) continue
                val urls = mutableListOf<String>()
                parsed.optJSONArray("baseUrls")?.let { array ->
                    for (index in 0 until array.length()) urls.add(array.optString(index))
                }
                parsed.optString("baseUrl").takeIf { it.isNotBlank() }?.let { primary ->
                    if (!urls.contains(primary)) urls.add(0, primary)
                }
                if (urls.isEmpty()) continue
                return Server(urls.filter { it.isNotBlank() }, parsed.optString("externalBaseUrl").takeIf { it.isNotBlank() })
            }
        }
        return null
    }

    private fun broadcastTargets(): List<InetAddress> {
        val targets = linkedSetOf<InetAddress>()
        runCatching { targets.add(InetAddress.getByName("255.255.255.255")) }
        runCatching {
            NetworkInterface.getNetworkInterfaces().toList()
                .filter { it.isUp && !it.isLoopback }
                .forEach { network ->
                    network.interfaceAddresses.forEach { address -> address.broadcast?.let { targets.add(it) } }
                }
        }
        return targets.toList()
    }

    companion object {
        const val PROBE = "ALALAMIA_DISCOVER_V1"
        private const val SERVICE = "alalamia-ai-commerce"
    }
}
