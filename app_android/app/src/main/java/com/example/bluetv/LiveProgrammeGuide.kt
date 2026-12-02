package com.example.bluetv

import android.util.Base64
import org.json.JSONArray
import org.json.JSONObject
import java.nio.ByteBuffer

internal data class LiveProgramme(val title: String, val start: Long, val end: Long)

internal data class LiveProgrammeGuide(val current: LiveProgramme?, val next: LiveProgramme?) {
    companion object {
        fun read(body: String?, now: Long): LiveProgrammeGuide? {
            val listings = body?.let { runCatching { JSONObject(it).optJSONArray("epg_listings") }.getOrNull() }
                ?: return null
            return fromListings(listings, now)
        }

        private fun fromListings(listings: JSONArray, now: Long): LiveProgrammeGuide {
            var current: LiveProgramme? = null
            var next: LiveProgramme? = null
            for (index in 0 until listings.length()) {
                val row = listings.optJSONObject(index) ?: continue
                val title = decodeTitle(row.optString("title"))
                if (title.isBlank()) continue
                val start = row.optLong("start_timestamp", 0)
                val end = row.optLong("stop_timestamp", row.optLong("end_timestamp", 0))
                val entry = LiveProgramme(title, start, end)
                if (start > 0 && end > start) {
                    if (now in start until end && (current == null || start > current.start)) current = entry
                    if (start > now && (next == null || start < next.start)) next = entry
                } else if (current == null && (row.optBoolean("now_playing") || row.optInt("now_playing") == 1)) {
                    current = entry
                }
            }
            return LiveProgrammeGuide(current, next)
        }

        fun decodeTitle(value: String): String = runCatching {
            if (value.isBlank() || value.equals("null", ignoreCase = true)) return ""
            val decoded = Charsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(Base64.decode(value, Base64.DEFAULT))).toString()
            decoded.takeIf { it.isNotBlank() && it.none(Char::isISOControl) } ?: value
        }.getOrDefault(value).trim()
    }
}
