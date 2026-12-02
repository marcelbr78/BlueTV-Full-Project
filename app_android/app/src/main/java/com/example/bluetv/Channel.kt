package com.example.bluetv

data class Channel(
    val id: String,
    val name: String,
    val url: String,
    val logo: String,
    val group: String,
    val streamId: String = "",
    val qualityUrls: Map<String, String> = emptyMap(),
    var epgTitle: String = "",
    var epgStart: Long = 0,
    var epgEnd: Long = 0,
    var epgDesc: String = "",
    var year: String = "",
    var isMatch: Boolean = false,
    var teamA: String = "",
    var teamB: String = "",
    var matchTime: String = "",
    var tournamentLogo: String = "",
    var matchChannels: List<Channel> = emptyList(),
    val unrestricted: Boolean = false,
    val matchBroadcasts: List<String> = emptyList(),
    val homeLogo: String = "",
    val awayLogo: String = "",
    val matchStatus: String = "",
    val matchScore: String = "",
    val epgNextTitle: String = "",
    val catalogMetadata: CatalogMetadata? = null
) {
    fun getEpgProgress(): Int {
        if (epgStart == 0L || epgEnd == 0L) return 0
        val now = System.currentTimeMillis() / 1000
        if (now < epgStart) return 0
        if (now > epgEnd) return 100
        val total = epgEnd - epgStart
        val passed = now - epgStart
        return ((passed.toDouble() / total.toDouble()) * 100).toInt()
    }
}
