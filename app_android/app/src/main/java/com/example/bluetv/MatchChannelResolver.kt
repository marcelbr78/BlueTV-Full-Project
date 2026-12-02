package com.example.bluetv

import java.text.Normalizer
import java.util.Locale

internal class MatchChannelResolver(channels: List<Channel>) {
    data class Broadcast(val label: String, val streamId: String = "")

    private data class EventFeed(val home: Set<String>, val away: Set<String>, val time: String, val slot: String)
    private val named = linkedMapOf<String, MutableList<Channel>>()
    private val events = linkedMapOf<EventFeed, MutableList<Channel>>()

    init {
        for (channel in channels) {
            val label = cleanLabel(channel.name)
            val key = channelKey(label)
            if (key.isNotEmpty()) named.getOrPut(key, ::mutableListOf).add(channel)
            eventFeed(label)?.let { event -> events.getOrPut(event, ::mutableListOf).add(channel) }
        }
    }

    fun configuredChannels(labels: List<String>): List<Channel> =
        resolveNamed(labels.map { Broadcast(it) }, forEvent = false).distinctBy { it.url }

    /**
     * Some providers publish today's games as live streams but the schedule API
     * may not have received its feed yet. Turn those event streams into playable
     * match cards so the MATCH tab can still load automatically.
     */
    fun discoveredMatches(): List<Channel> = events.entries
        .groupBy { Triple(it.key.home, it.key.away, it.key.time) }
        .mapNotNull { (key, feeds) ->
            val sample = feeds.asSequence().flatMap { it.value.asSequence() }.firstOrNull()
                ?: return@mapNotNull null
            val parts = eventName.matchEntire(cleanLabel(sample.name)) ?: return@mapNotNull null
            val home = parts.groupValues[1].trim()
            val away = parts.groupValues[2].trim()
            val time = parts.groupValues[3].replace('h', ':', ignoreCase = true)
            val broadcasts = feeds.flatMap { (event, candidates) ->
                candidates.map { Broadcast("(${event.slot})", it.streamId) }
            }
            val options = resolve(home, away, time, broadcasts, includeEventFeeds = true)
            Channel(
                id = "provider-${key.third}-${home}-${away}",
                name = "$home x $away",
                url = options.firstOrNull()?.url.orEmpty(),
                logo = "",
                group = "",
                isMatch = true,
                teamA = home,
                teamB = away,
                matchTime = time,
                matchChannels = options,
                matchBroadcasts = broadcasts.map { it.label }.distinct()
            )
        }
        .sortedBy { it.matchTime }

    fun resolve(
        home: String,
        away: String,
        time: String,
        broadcasts: List<Broadcast>,
        includeEventFeeds: Boolean
    ): List<Channel> {
        val result = mutableListOf<Channel>()
        if (includeEventFeeds) {
            val homeTokens = teamTokens(home)
            val awayTokens = teamTokens(away)
            val kickoff = clock.find(time)?.value
            if (homeTokens.isNotEmpty() && awayTokens.isNotEmpty() && kickoff != null) {
                events.forEach { (event, candidates) ->
                    if (event.time == kickoff && sameTeam(event.home, homeTokens) && sameTeam(event.away, awayTokens)) {
                        val preferredId = broadcasts.firstOrNull { broadcast ->
                            broadcast.label.trim() == "(${event.slot})" &&
                                candidates.any { it.id == broadcast.streamId }
                        }?.streamId
                        result.add(bestChannel("Sinal do jogo ${event.slot}", candidates, preferredId))
                    }
                }
            }
        }

        return (result + resolveNamed(broadcasts, forEvent = true)).distinctBy { it.url }
    }

    private fun resolveNamed(broadcasts: List<Broadcast>, forEvent: Boolean): List<Channel> =
        broadcasts.distinctBy { channelKey(cleanLabel(it.label)) }.mapNotNull { broadcast ->
            val label = cleanLabel(broadcast.label)
            val key = channelKey(label)
            // A platform name or slot number alone does not identify the signal for a specific event.
            if (key.isBlank() || (forEvent && (key == "youtube" || key.all(Char::isDigit)))) return@mapNotNull null
            val candidates = named[key] ?: return@mapNotNull null
            bestChannel(label, candidates, broadcast.streamId)
        }

    private fun bestChannel(label: String, candidates: List<Channel>, preferredId: String?): Channel {
        val channel = M3UParser.fuseChannels(candidates.map { candidate ->
            val badge = quality.find(withoutBadges(candidate.name))?.groupValues?.get(1)?.uppercase(Locale.ROOT)
            val standard = when (badge) {
                "8K" -> "UHD"
                "FULL HD", "FULLHD" -> "FHD"
                "HEVC", "H265", "H264" -> null
                else -> badge
            }
            candidate.copy(name = if (standard == null) label else "$label $standard")
        }).first()
        val preferred = candidates.firstOrNull { it.id == preferredId }
            ?: candidates.firstOrNull { it.url == channel.url }
            ?: candidates.first()
        return channel.copy(id = preferred.id, name = label, url = preferred.url, streamId = preferred.streamId,
            unrestricted = preferred.unrestricted)
    }

    private fun eventFeed(label: String): EventFeed? {
        val parts = eventName.matchEntire(label) ?: return null
        return EventFeed(teamTokens(parts.groupValues[1]), teamTokens(parts.groupValues[2]),
            parts.groupValues[3].replace('h', ':', ignoreCase = true), parts.groupValues[4])
    }

    private fun sameTeam(first: Set<String>, second: Set<String>): Boolean {
        if (first.isEmpty() || second.isEmpty()) return false
        if (first == second) return true
        if (first.filter(::isTeamQualifier).toSet() != second.filter(::isTeamQualifier).toSet()) return false
        val shorter = if (first.size < second.size) first else second
        val longer = if (first.size < second.size) second else first
        return shorter.size >= 2 && longer.size == shorter.size + 1 && longer.containsAll(shorter)
    }

    private fun teamTokens(value: String): Set<String> {
        val name = normalized(value)
        return (teamAliases[name] ?: name).split(' ').filter { it.isNotBlank() && it !in teamSuffixes }
            .map { if (it in femaleTeamMarkers) "feminino" else it }.toSet()
    }

    private fun isTeamQualifier(token: String): Boolean =
        token == "feminino" || token == "reserva" || youthMarker.matches(token)

    companion object {
        private val separators = Regex("[^a-z0-9]+")
        private val accents = Regex("\\p{M}+")
        private val prefix = Regex("""^\s*(?:[\[|(]\s*(?:BR|BRA|BRASIL|JOGOS DO DIA)\s*[\]|)]\s*|(?:BR|BRA|BRASIL|JOGOS DO DIA)\s*[:|»\-]\s*)+""",
            RegexOption.IGNORE_CASE)
        private val quality = Regex("""(?:^|[\s\[|/(_-])(8K|4K|UHD|FHD|FULL\s?HD|1080P?|HD|720P?|SD|480P?|HEVC|H265|H264)[²³¹]?\s*[\])|]*\s*$""",
            RegexOption.IGNORE_CASE)
        private val trailingBadge = Regex("""(?:\s|[\[|/(])+(?:60\s?FPS|H[ .]?26[45]|HEVC)\s*[\])|]*\s*$""",
            RegexOption.IGNORE_CASE)
        private val eventName = Regex("""^(.+?)\s+(?:x|vs\.?|×)\s+(.+?)\s+(\d{2}[:h]\d{2})\s*\((\d+)\)$""",
            RegexOption.IGNORE_CASE)
        private val clock = Regex("""(?<!\d)\d{2}:\d{2}(?!\d)""")
        private val youthMarker = Regex("(?:sub|u)[0-9]{1,2}|[0-9]{1,2}")
        private val teamAliases = mapOf(
            "athletico" to "athletico pr",
            "athletico paranaense" to "athletico pr",
            "atletico paranaense" to "athletico pr",
            "atletico pr" to "athletico pr",
            "bragantino" to "red bull bragantino",
            "rb bragantino" to "red bull bragantino",
            "vasco" to "vasco da gama",
            "vasco da gama saf" to "vasco da gama"
        )
        private val femaleTeamMarkers = setOf("f", "fem", "feminino", "women", "w")
        private val teamSuffixes = setOf("fc", "sc", "ac", "cf", "ec", "de", "da", "do", "the", "clube")

        private fun cleanLabel(value: String): String {
            val noPrefix = prefix.replace(value.trim(), "")
            return quality.replace(withoutBadges(noPrefix), "").trim(' ', '|', '-', '_', ':')
        }

        private fun withoutBadges(value: String): String {
            var current = value
            while (true) {
                val stripped = trailingBadge.replace(current, "")
                if (stripped == current) return current
                current = stripped
            }
        }

        private fun normalized(value: String): String = separators.replace(
            accents.replace(Normalizer.normalize(value, Normalizer.Form.NFKD), "").lowercase(Locale.ROOT), " "
        ).trim()

        private fun channelKey(label: String): String {
            val packed = normalized(label.replace("+", " plus ")).replace(" ", "")
            return when (packed) {
                "caze", "cazetv", "canalcaze", "canalcazetv" -> "cazetv"
                "goat", "goattv", "canalgoat", "canalgoattv" -> "canalgoat"
                "xports", "xsports", "xportstv", "xsportstv", "canalxsports" -> "xsports"
                "bandesportes", "bandsport", "bandsports", "canalbandsports" -> "bandsports"
                "espn1", "espnbr", "espnbrasil" -> "espn"
                "sportv1", "sporttv", "sporttv1" -> "sportv"
                "sporttv2" -> "sportv2"
                "sporttv3" -> "sportv3"
                else -> packed
            }
        }
    }
}
