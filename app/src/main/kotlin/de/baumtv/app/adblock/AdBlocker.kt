package de.baumtv.app.adblock

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.ConcurrentHashMap

object AdBlockLists {
    // Common uBlock Origin default lists (raw filter lists)
    val DEFAULT_LISTS = listOf(
        "https://ublockorigin.github.io/uAssets/filters/filters.txt",
        "https://ublockorigin.github.io/uAssets/filters/badware.txt",
        "https://ublockorigin.github.io/uAssets/filters/privacy.txt",
        "https://ublockorigin.github.io/uAssets/filters/quick-fixes.txt",
        "https://ublockorigin.github.io/uAssets/filters/unbreak.txt",
        "https://easylist.to/easylist/easylist.txt",
        "https://easylist.to/easylist/easyprivacy.txt",
        "https://pgl.yoyo.org/adservers/serverlist.php?hostformat=hosts&showintro=0&mimetype=plaintext",
        "https://raw.githubusercontent.com/StevenBlack/hosts/master/hosts",
        "https://ublockorigin.github.io/uAssets/filters/resource-abuse.txt"
    )
}

class AdBlocker(private val context: Context) {
    private val dir = File(context.filesDir, "adblock").apply { mkdirs() }
    private val blockedHosts = ConcurrentHashMap.newKeySet<String>()
    @Volatile var enabled: Boolean = true
    @Volatile var lastUpdate: Long = 0L
    @Volatile var ruleCount: Int = 0

    fun loadFromDisk() {
        val set = HashSet<String>(100_000)
        dir.listFiles()?.forEach { f ->
            try {
                f.bufferedReader().useLines { lines ->
                    lines.forEach { line -> parseLine(line, set) }
                }
            } catch (_: Throwable) {}
        }
        blockedHosts.clear()
        blockedHosts.addAll(set)
        ruleCount = blockedHosts.size
    }

    suspend fun updateAll(): Result<Int> = withContext(Dispatchers.IO) {
        try {
            var count = 0
            AdBlockLists.DEFAULT_LISTS.forEachIndexed { idx, urlStr ->
                try {
                    val conn = URL(urlStr).openConnection() as HttpURLConnection
                    conn.connectTimeout = 15000
                    conn.readTimeout = 30000
                    conn.setRequestProperty("User-Agent", "baumTV-adblock/1.0")
                    conn.inputStream.use { input ->
                        File(dir, "list_$idx.txt").outputStream().use { out -> input.copyTo(out) }
                    }
                    conn.disconnect()
                    count++
                } catch (_: Throwable) { }
            }
            loadFromDisk()
            lastUpdate = System.currentTimeMillis()
            Result.success(count)
        } catch (t: Throwable) {
            Result.failure(t)
        }
    }

    fun shouldBlock(url: String): Boolean {
        if (!enabled) return false
        val host = hostOf(url) ?: return false
        return isHostBlocked(host)
    }

    private fun isHostBlocked(host: String): Boolean {
        var h = host.lowercase()
        while (h.isNotEmpty()) {
            if (blockedHosts.contains(h)) return true
            val dot = h.indexOf('.')
            if (dot <= 0) break
            h = h.substring(dot + 1)
        }
        return false
    }

    private fun hostOf(url: String): String? {
        return try {
            val u = URL(url)
            u.host?.lowercase()
        } catch (_: Throwable) {
            val m = Regex("^[a-z]+://([^/:?#]+)").find(url.lowercase())
            m?.groupValues?.getOrNull(1)
        }
    }

    private fun parseLine(raw: String, out: MutableSet<String>) {
        val line = raw.trim()
        if (line.isEmpty()) return
        if (line.startsWith("!") || line.startsWith("[") || line.startsWith("#") || line.startsWith("@@")) return
        // hosts format
        if (line.startsWith("0.0.0.0 ") || line.startsWith("127.0.0.1 ")) {
            val host = line.split(Regex("\\s+")).getOrNull(1)?.lowercase() ?: return
            if (host != "localhost" && host.contains('.')) out.add(host)
            return
        }
        // ABP domain rule: ||domain^
        if (line.startsWith("||")) {
            val rest = line.removePrefix("||")
            val domain = rest.takeWhile { it != '^' && it != '/' && it != '$' && it != ':' }
                .lowercase()
            if (domain.contains('.') && !domain.contains('*') && !domain.contains(' ')) {
                // only block if it's a plain domain rule (no path selector complexity)
                val after = rest.removePrefix(domain)
                if (after.startsWith("^") || after.startsWith("/") || after.startsWith("$") || after.isEmpty()) {
                    out.add(domain)
                }
            }
            return
        }
        // plain domain
        if (!line.contains('/') && !line.contains('*') && line.contains('.') && !line.contains(' ')) {
            out.add(line.lowercase())
        }
    }

    fun cleanTrackingParams(url: String): String {
        return try {
            val u = URL(url)
            val q = u.query ?: return url
            val params = q.split("&").filter { p ->
                val name = p.substringBefore("=").lowercase()
                !(name.startsWith("utm_") || name == "fbclid" || name == "gclid" || name == "yclid" ||
                    name == "mc_cid" || name == "mc_eid" || name == "igshid" || name == "vero_id" ||
                    name == "ref_src" || name == "_hsenc" || name == "_hsmi" || name == "mkt_tok" ||
                    name.startsWith("trk") || name == "spm")
            }
            val newQuery = params.joinToString("&").ifEmpty { null }
            val base = url.substringBefore("?")
            val frag = if (u.ref != null) "#${u.ref}" else ""
            if (newQuery == null) base + frag else "$base?$newQuery$frag"
        } catch (_: Throwable) {
            url
        }
    }
}
