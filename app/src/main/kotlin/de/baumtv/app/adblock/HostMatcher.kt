package de.baumtv.app.adblock

/**
 * Single home for the host-suffix walk used by the AdBlocker policy checks.
 * A host matches any set member if the host itself or one of its parent
 * domains (example.com -> example.com) is in the set.
 */
object HostMatcher {
    fun suffixes(host: String): List<String> {
        val out = ArrayList<String>()
        var h = host.lowercase()
        while (h.isNotEmpty()) {
            out.add(h)
            val dot = h.indexOf('.')
            if (dot <= 0) break
            h = h.substring(dot + 1)
        }
        return out
    }

    fun containsAny(host: String, set: Set<String>): Boolean {
        return suffixes(host).any(set::contains)
    }
}
