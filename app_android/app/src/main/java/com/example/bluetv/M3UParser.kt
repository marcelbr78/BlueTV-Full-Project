package com.example.bluetv

import java.util.Locale

object M3UParser {

    /**
     * Regex que reconhece sufixos de qualidade no final do nome do canal.
     * Trata: FHD², HD², SD², 4K, UHD, 1080p, 720p, 480p, etc.
     */
    private val qualityRegex = Regex(
        """[\s\-_]*(4K|UHD|FHD|1080[pi]?|HD|720[pi]?|SD|480[pi]?)[\u00B2\u00B3\u00B9]?\s*$""",
        RegexOption.IGNORE_CASE
    )

    private val QUALITY_ORDER = listOf("UHD", "4K", "FHD", "1080", "HD", "720", "SD", "480")

    /**
     * Une variantes de qualidade do mesmo canal em um único objeto.
     * Ex: "ESPN FHD²", "ESPN HD²", "ESPN SD²" → "ESPN" com qualityUrls = {FHD→url1, HD→url2, SD→url3}
     */
    fun fuseChannels(channels: List<Channel>): List<Channel> {
        if (channels.isEmpty()) return emptyList()

        // key (baseName lowercase) -> Map<QualityTag, URL>
        val urlsMap = LinkedHashMap<String, MutableMap<String, String>>()
        // key -> Best Channel Metadata (Name, Logo, etc)
        val bestChan = LinkedHashMap<String, Pair<Channel, Int>>()

        for (ch in channels) {
            val match = qualityRegex.find(ch.name)
            val baseName = if (match != null) ch.name.substring(0, match.range.first).trim() else ch.name
            val qualTag = match?.groupValues?.get(1)?.uppercase(Locale.ROOT) ?: "SD"
            val rank = rankOf(qualTag)

            val key = baseName.lowercase(Locale.ROOT).trim()

            if (!urlsMap.containsKey(key)) {
                urlsMap[key] = mutableMapOf()
            }
            urlsMap[key]!![qualTag] = ch.url

            val currentBest = bestChan[key]
            if (currentBest == null || rank < currentBest.second) {
                // Mantemos o nome base sem a tag de qualidade no objeto final
                bestChan[key] = Pair(ch.copy(name = baseName), rank)
            }
        }

        return bestChan.map { (key, pair) ->
            val metadata = pair.first
            val qualities = urlsMap[key] ?: emptyMap()
            // A URL principal será a de melhor qualidade por padrão
            val bestUrl = getBestUrl(qualities)
            metadata.copy(url = bestUrl, qualityUrls = qualities.toMap())
        }
    }

    private fun rankOf(quality: String): Int {
        QUALITY_ORDER.forEachIndexed { i, q -> 
            if (quality.contains(q, ignoreCase = true)) return i 
        }
        return QUALITY_ORDER.size
    }

    private fun getBestUrl(qualities: Map<String, String>): String {
        for (q in QUALITY_ORDER) {
            val entry = qualities.entries.firstOrNull { it.key.contains(q, ignoreCase = true) }
            if (entry != null) return entry.value
        }
        return qualities.values.firstOrNull() ?: ""
    }

    /** URLs em ordem crescente para permitir fallback FHD → HD → SD. */
    fun qualityVariantsLowToHigh(channel: Channel): List<Pair<String, String>> =
        channel.qualityUrls.entries
            .filter { it.value.isNotBlank() }
            .distinctBy { it.value }
            .sortedByDescending { rankOf(it.key) }
            .map { it.key to it.value }
            .ifEmpty { listOf("SD" to channel.url).filter { it.second.isNotBlank() } }

    /** Começa em HD quando existe; caso contrário escolhe a variante mais baixa. */
    fun preferredHdIndex(channel: Channel): Int {
        val variants = qualityVariantsLowToHigh(channel)
        return variants.indexOfFirst { (tag, _) ->
            tag.equals("HD", true) || tag.startsWith("720", true)
        }.takeIf { it >= 0 } ?: 0
    }

    // Parser manual para M3U caso necessário
    fun parse(content: String): List<Channel> {
        val list = mutableListOf<Channel>()
        // ... lógica de parse m3u omitida por brevidade pois o foco é Xtream ...
        return fuseChannels(list)
    }
}
