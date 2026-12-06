package dev.hiorcraft.openssh.terminal

/** Findet IPv4- und IPv6-Adressen in einer Terminalzeile. */
internal object IpHighlighter {
    private const val OCTET = "(?:25[0-5]|2[0-4]\\d|1?\\d?\\d)"
    private val ipv4 = Regex("(?<![\\w.])(?:$OCTET\\.){3}$OCTET(?!\\w|\\.\\d)")
    private val ipv6Candidate = Regex("(?<![\\w:.])[0-9a-fA-F]{0,4}(?::[0-9a-fA-F]{0,4}){2,8}(?![\\w:])")

    fun find(line: String): List<IntRange> =
        ipv4.findAll(line).map { it.range }.toList() + ipv6Candidate.findAll(line).mapNotNull { ipv6Range(it) }

    /** Sortiert Uhrzeiten (17:52:12) und MAC-Adressen aus: ohne `::` sind genau acht Gruppen nötig. */
    private fun ipv6Range(match: MatchResult): IntRange? {
        var text = match.value
        // Doppelpunkt als Satzzeichen hinter der Adresse
        if (text.endsWith(":") && !text.endsWith("::")) text = text.dropLast(1)
        val groups = text.split(":").count { it.isNotEmpty() }
        val compressed = text.windowed(2).count { it == "::" }
        val valid = when (compressed) {
            0 -> groups == 8 && text.count { it == ':' } == 7
            1 -> groups in 1..7 && !(text.startsWith(":") && !text.startsWith("::"))
            else -> false
        }
        return if (valid) match.range.first until match.range.first + text.length else null
    }
}
