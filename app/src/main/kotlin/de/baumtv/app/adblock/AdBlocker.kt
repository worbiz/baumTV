package de.baumtv.app.adblock

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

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
    private val allowedHosts = ConcurrentHashMap.newKeySet<String>()
    @Volatile var enabled: Boolean = true
    @Volatile var lastUpdate: Long = 0L
    private val _ruleCount = MutableStateFlow(0)
    val ruleCountFlow: StateFlow<Int> = _ruleCount
    var ruleCount: Int
        get() = _ruleCount.value
        private set(value) { _ruleCount.value = value }
    private val _isUpdating = MutableStateFlow(false)
    val isUpdatingFlow: StateFlow<Boolean> = _isUpdating
    var isUpdating: Boolean
        get() = _isUpdating.value
        private set(value) { _isUpdating.value = value }

    fun loadFromDisk() {
        val blocked = HashSet<String>(100_000)
        val allowed = HashSet<String>(1024)
        dir.listFiles()?.forEach { f ->
            try {
                f.bufferedReader().useLines { lines ->
                    lines.forEach { line -> parseLine(line, blocked, allowed) }
                }
            } catch (_: Throwable) {}
        }
        blockedHosts.clear()
        blockedHosts.addAll(blocked)
        allowedHosts.clear()
        allowedHosts.addAll(allowed)
        ruleCount = blockedHosts.size
    }

    suspend fun updateAll(): Result<Int> = withContext(Dispatchers.IO) {
        if (isUpdating) return@withContext Result.success(0)
        isUpdating = true
        try {
            var count = 0
            AdBlockLists.DEFAULT_LISTS.forEachIndexed { idx, urlStr ->
                try {
                    val conn = URL(urlStr).openConnection() as HttpURLConnection
                    conn.connectTimeout = 15000
                    conn.readTimeout = 30000
                    conn.setRequestProperty("User-Agent", "baumTV-adblock/1.0")
                    conn.instanceFollowRedirects = true
                    val maxBytes = 5 * 1024 * 1024 // 5MB per list
                    conn.inputStream.use { input ->
                        File(dir, "list_$idx.txt").outputStream().use { out ->
                            val buf = ByteArray(8192)
                            var total = 0
                            while (true) {
                                val r = input.read(buf)
                                if (r <= 0) break
                                total += r
                                if (total > maxBytes) break
                                out.write(buf, 0, r)
                            }
                        }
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
        } finally {
            isUpdating = false
        }
    }

    private val allowlist = setOf(
        "challenges.cloudflare.com",
        "cloudflare.com",
        "voe.sx", "voe.to", "voe.st", "voeunblock.com", "voeunblock1.com", "voeunblock2.com",
        "voeunblck.com", "jilliandescribecompany.com",
        "serienstream.to", "s.to",
        "googlevideo.com", "youtube.com", "youtube-nocookie.com", "youtubei.googleapis.com",
        "ytimg.com", "ggpht.com", "gstatic.com", "googleapis.com", "googleusercontent.com",
        "accounts.google.com", "consent.youtube.com", "consent.google.com", "play.google.com"
    )

    // Allow as subresource (some players require them) but block main-frame navigation.
    private val popupButAllowSubresource = setOf(
        "loritrainingstate.com"
    )

    // Always block known popunder/ad-redirect domains (even if adblock toggle is off)
    private val alwaysBlock = setOf(
        "rabon.org", "popcash.net", "popads.net", "propellerads.com", "onclicka.com",
        "tsyndicate.com", "adsterra.com", "a-ads.com",
        // Popunder scripts/targets seen on video hosts (S.to, VOE)
        "llvpn.com", "ueuee.com", "flugpate.org", "ablelaunchshorts.com",
        "lowlandremediatecold.com"
    )

    fun shouldBlock(url: String): Boolean {
        val host = hostOf(url) ?: return false
        if (isAlwaysBlocked(host)) return true
        if (isPopupSubresourceAllowed(host)) return false
        if (!enabled) return false
        if (isAllowlisted(host)) return false
        return isHostBlocked(host)
    }

    /** Block main-frame popunder/ad redirects even when adblock is off. */
    fun shouldBlockMainFrame(url: String, currentHost: String?, hasGesture: Boolean = true): Boolean {
        val host = hostOf(url) ?: return false
        if (isAlwaysBlocked(host) || isPopupSubresourceAllowed(host)) return true
        if (isAllowlisted(host)) return false
        // Do not block normal navigations just because the destination host is on an adblock list.
        // That breaks legitimate sites (e.g. rumble.com) and is too aggressive for main-frame loads.
        return false
    }

    private fun isPopupSubresourceAllowed(host: String): Boolean {
        var h = host.lowercase()
        while (h.isNotEmpty()) {
            if (popupButAllowSubresource.contains(h)) return true
            val dot = h.indexOf('.')
            if (dot <= 0) break
            h = h.substring(dot + 1)
        }
        return false
    }

    private fun isAlwaysBlocked(host: String): Boolean {
        var h = host.lowercase()
        while (h.isNotEmpty()) {
            if (alwaysBlock.contains(h)) return true
            val dot = h.indexOf('.')
            if (dot <= 0) break
            h = h.substring(dot + 1)
        }
        return false
    }

    private fun isAllowlisted(host: String): Boolean {
        var h = host.lowercase()
        while (h.isNotEmpty()) {
            if (allowlist.contains(h)) return true
            val dot = h.indexOf('.')
            if (dot <= 0) break
            h = h.substring(dot + 1)
        }
        return false
    }

    private fun isHostBlocked(host: String): Boolean {
        var h = host.lowercase()
        while (h.isNotEmpty()) {
            if (allowedHosts.contains(h)) return false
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

    private fun parseLine(raw: String, blocked: MutableSet<String>, allowed: MutableSet<String>) {
        val line = raw.trim()
        if (line.isEmpty()) return
        if (line.startsWith("!") || line.startsWith("[") || line.startsWith("#")) return
        if (line.startsWith("@@")) {
            val rest = line.removePrefix("@@").removePrefix("||")
            val domain = rest.takeWhile { it != '^' && it != '/' && it != '$' && it != ':' }.lowercase()
            val after = rest.removePrefix(domain)
            // Same anchoring rule as below: a path-scoped exception (e.g.
            // @@||example.com/tracker.js) must not allowlist the whole host.
            if (domain.contains('.') && !domain.contains('*') && !domain.contains(' ') &&
                (after.isEmpty() || after.startsWith("^"))) allowed.add(domain)
            return
        }
        // hosts format
        if (line.startsWith("0.0.0.0 ") || line.startsWith("127.0.0.1 ")) {
            val host = line.split(Regex("\\s+")).getOrNull(1)?.lowercase() ?: return
            if (host != "localhost" && host != "0.0.0.0" && host.contains('.')) blocked.add(host)
            return
        }
        // ABP domain rule: ||domain^
        if (line.startsWith("||")) {
            val rest = line.removePrefix("||")
            val domain = rest.takeWhile { it != '^' && it != '/' && it != '$' && it != ':' }.lowercase()
            if (domain.contains('.') && !domain.contains('*') && !domain.contains(' ')) {
                val after = rest.removePrefix(domain)
                // Only rules that anchor the whole host (||domain, ||domain^, ||domain^$...)
                // may block the host. Path-scoped rules such as
                // ||www.google.com/url?q=$urlskip=?q must NOT block every request to the
                // host - that overblocked www.google.com and broke YouTube playback.
                if (after.isEmpty() || after.startsWith("^")) {
                    blocked.add(domain)
                }
            }
            return
        }
        // plain domain
        if (!line.contains('/') && !line.contains('*') && line.contains('.') && !line.contains(' ')) {
            blocked.add(line.lowercase())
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
