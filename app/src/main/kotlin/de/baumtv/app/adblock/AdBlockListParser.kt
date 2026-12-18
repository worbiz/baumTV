package de.baumtv.app.adblock

/**
 * Result of parsing one filter-list line.
 *
 * ABP rules that anchor the whole host (`||domain^`, `||domain`) produce a
 * Block; `@@||domain^` exceptions produce an Allow. Path-scoped rules
 * (`||domain/pfad`, `@@||domain/pfad`) and malformed lines produce Ignore
 * because they must not block or allowlist the whole host.
 */
sealed interface ParsedFilterLine {
    data class Block(val domain: String) : ParsedFilterLine
    data class Allow(val domain: String) : ParsedFilterLine
    object Ignore : ParsedFilterLine
}

object AdBlockListParser {
    fun parse(raw: String): ParsedFilterLine {
        val line = raw.trim()
        if (line.isEmpty()) return ParsedFilterLine.Ignore
        if (line.startsWith("!") || line.startsWith("[") || line.startsWith("#")) return ParsedFilterLine.Ignore
        if (line.startsWith("@@")) return parseException(line.removePrefix("@@").removePrefix("||"))
        if (line.startsWith("0.0.0.0 ") || line.startsWith("127.0.0.1 ")) return parseHostsLine(line)
        if (line.startsWith("||")) return parseAbpRule(line.removePrefix("||"))
        if (!line.contains('/') && !line.contains('*') && line.contains('.') && !line.contains(' ')) {
            return ParsedFilterLine.Block(line.lowercase())
        }
        return ParsedFilterLine.Ignore
    }

    private fun parseException(rest: String): ParsedFilterLine {
        val domain = rest.takeWhile { it != '^' && it != '/' && it != '$' && it != ':' }.lowercase()
        val after = rest.removePrefix(domain)
        if (domain.contains('.') && !domain.contains('*') && !domain.contains(' ') &&
            (after.isEmpty() || after.startsWith("^"))
        ) {
            return ParsedFilterLine.Allow(domain)
        }
        return ParsedFilterLine.Ignore
    }

    private fun parseHostsLine(line: String): ParsedFilterLine {
        val host = line.split(Regex("\\s+")).getOrNull(1)?.lowercase() ?: return ParsedFilterLine.Ignore
        if (host != "localhost" && host != "0.0.0.0" && host.contains('.')) {
            return ParsedFilterLine.Block(host)
        }
        return ParsedFilterLine.Ignore
    }

    private fun parseAbpRule(rest: String): ParsedFilterLine {
        val domain = rest.takeWhile { it != '^' && it != '/' && it != '$' && it != ':' }.lowercase()
        val after = rest.removePrefix(domain)
        // Only rules that anchor the whole host (||domain, ||domain^, ||domain^$...)
        // may block the host. Path-scoped rules such as
        // ||www.google.com/url?q=$urlskip=?q must NOT block every request to the
        // host - that overblocked www.google.com and broke YouTube playback.
        if (domain.contains('.') && !domain.contains('*') && !domain.contains(' ') &&
            (after.isEmpty() || after.startsWith("^"))
        ) {
            return ParsedFilterLine.Block(domain)
        }
        return ParsedFilterLine.Ignore
    }
}
