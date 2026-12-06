package de.baumtv.app.net

import android.webkit.CookieManager
import de.baumtv.app.data.settings.DnsProvider
import de.baumtv.app.data.settings.PersistedSettings
import de.baumtv.app.data.settings.ProxySettings
import de.baumtv.app.data.settings.ProxyType
import de.baumtv.app.data.settings.SettingsRepository
import okhttp3.Dns
import okhttp3.OkHttpClient

import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Proxy as JavaProxy

object ProxyDnsConfig {
    fun buildClient(settings: SettingsRepository): OkHttpClient = buildClient(settings.settings.value)

    fun buildClient(s: PersistedSettings): OkHttpClient {
        val proxy = buildProxy(s)
        val dns = buildDns(s.dnsProvider())
        return OkHttpClient.Builder()
            .proxy(proxy)
            .dns(dns)
            .followRedirects(true)
            .followSslRedirects(true)
            .addNetworkInterceptor { chain ->
                val resp = chain.proceed(chain.request())
                val cookies = resp.headers("Set-Cookie")
                if (cookies.isNotEmpty()) {
                    val cm = CookieManager.getInstance()
                    val url = chain.request().url.toString()
                    cookies.forEach { cm.setCookie(url, it) }
                    cm.flush()
                }
                resp
            }
            .build()
    }

    private fun buildProxy(s: PersistedSettings): JavaProxy? {
        val type = runCatching { ProxyType.valueOf(s.proxyType) }.getOrDefault(ProxyType.NONE)
        if (type == ProxyType.NONE || s.proxyHost.isBlank()) return JavaProxy.NO_PROXY
        val javaType = when (type) {
            ProxyType.HTTP, ProxyType.HTTPS -> JavaProxy.Type.HTTP
            ProxyType.SOCKS4, ProxyType.SOCKS5 -> JavaProxy.Type.SOCKS
            else -> JavaProxy.Type.HTTP
        }
        return JavaProxy(javaType, InetSocketAddress(s.proxyHost, s.proxyPort))
    }

    private fun buildDns(provider: DnsProvider): Dns = when (provider) {
        DnsProvider.SYSTEM -> Dns.SYSTEM
        else -> CustomDns(provider.dnsServer())
    }

    fun PersistedSettings.dnsProvider(): DnsProvider =
        runCatching { DnsProvider.valueOf(dns) }.getOrDefault(DnsProvider.SYSTEM)

    fun DnsProvider.dnsServer(): String = when (this) {
        DnsProvider.QUAD9 -> "9.9.9.9"
        DnsProvider.MULLVAD -> "194.242.2.2"
        DnsProvider.ADGUARD -> "94.140.14.14"
        DnsProvider.DIGITALCOURAGE -> "46.38.225.230"
        else -> ""
    }

    class CustomDns(private val server: String) : Dns {
        override fun lookup(hostname: String): List<InetAddress> {
            return try {
                resolve(hostname, server) ?: Dns.SYSTEM.lookup(hostname)
            } catch (_: Throwable) {
                try { Dns.SYSTEM.lookup(hostname) } catch (_: Throwable) { emptyList() }
            }
        }

        private fun resolve(host: String, server: String): List<InetAddress>? {
            val v4 = resolveType(host, server, 1, 4)
            val v6 = resolveType(host, server, 28, 16)
            val combined = (v4 ?: emptyList()) + (v6 ?: emptyList())
            return if (combined.isEmpty()) null else combined
        }

        private fun resolveType(host: String, server: String, qtype: Int, rdlenExpected: Int): List<InetAddress>? {
            var socket: java.net.DatagramSocket? = null
            return try {
                val query = buildQuery(host, qtype)
                socket = java.net.DatagramSocket()
                socket.soTimeout = 4000
                val addr = InetAddress.getByName(server)
                socket.send(java.net.DatagramPacket(query, query.size, addr, 53))
                val buf = ByteArray(1024)
                val resp = java.net.DatagramPacket(buf, buf.size)
                socket.receive(resp)
                parseResponse(buf, resp.length, qtype, rdlenExpected)
            } catch (_: Throwable) {
                null
            } finally {
                socket?.close()
            }
        }

        private fun buildQuery(host: String, qtype: Int): ByteArray {
            val out = java.io.ByteArrayOutputStream()
            out.write(0x12); out.write(0x34)
            out.write(0x01); out.write(0x00)
            out.write(0x00); out.write(0x01)
            out.write(0x00); out.write(0x00)
            out.write(0x00); out.write(0x00)
            out.write(0x00); out.write(0x00)
            for (label in host.trimEnd('.').split('.')) {
                val b = label.toByteArray(Charsets.UTF_8)
                out.write(b.size)
                out.write(b)
            }
            out.write(0)
            out.write((qtype shr 8) and 0xFF); out.write(qtype and 0xFF)
            out.write(0x00); out.write(0x01)
            return out.toByteArray()
        }

        private fun parseResponse(data: ByteArray, len: Int, qtype: Int, rdlenExpected: Int): List<InetAddress>? {
            if (len < 12) return null
            val rcode = data[3].toInt() and 0x0F
            if (rcode != 0) return null
            val qd = ((data[4].toInt() and 0xFF) shl 8) or (data[5].toInt() and 0xFF)
            val an = ((data[6].toInt() and 0xFF) shl 8) or (data[7].toInt() and 0xFF)
            var pos = 12
            repeat(qd) {
                pos = skipName(data, pos)
                pos += 4
            }
            val result = mutableListOf<InetAddress>()
            repeat(an) {
                pos = skipName(data, pos)
                if (pos + 10 > len) return@repeat
                val type = ((data[pos].toInt() and 0xFF) shl 8) or (data[pos + 1].toInt() and 0xFF)
                val cls = ((data[pos + 2].toInt() and 0xFF) shl 8) or (data[pos + 3].toInt() and 0xFF)
                val rdlen = ((data[pos + 8].toInt() and 0xFF) shl 8) or (data[pos + 9].toInt() and 0xFF)
                pos += 10
                if (type == qtype && cls == 1 && rdlen == rdlenExpected && pos + rdlenExpected <= len) {
                    val ip = InetAddress.getByAddress(data.copyOfRange(pos, pos + rdlenExpected))
                    result.add(ip)
                }
                pos += rdlen
            }
            return if (result.isEmpty()) null else result
        }

        private fun skipName(data: ByteArray, pos: Int): Int {
            var p = pos
            while (p < data.size) {
                val l = data[p].toInt() and 0xFF
                if (l == 0) { p++; break }
                if (l and 0xC0 == 0xC0) { p += 2; break }
                p += 1 + l
            }
            return p
        }
    }
}
