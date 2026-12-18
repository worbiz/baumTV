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
                    lines.forEach { line ->
                        when (val r = AdBlockListParser.parse(line)) {
                            is ParsedFilterLine.Block -> blocked.add(r.domain)
                            is ParsedFilterLine.Allow -> allowed.add(r.domain)
                            ParsedFilterLine.Ignore -> {}
                        }
                    }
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

    private fun isPopupSubresourceAllowed(host: String): Boolean =
        HostMatcher.containsAny(host, popupButAllowSubresource)

    private fun isAlwaysBlocked(host: String): Boolean =
        HostMatcher.containsAny(host, alwaysBlock)

    private fun isAllowlisted(host: String): Boolean =
        HostMatcher.containsAny(host, allowlist)

    private fun isHostBlocked(host: String): Boolean {
        // Order matters: an allowed suffix short-circuits before a blocked one.
        for (h in HostMatcher.suffixes(host)) {
            if (allowedHosts.contains(h)) return false
            if (blockedHosts.contains(h)) return true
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

}
