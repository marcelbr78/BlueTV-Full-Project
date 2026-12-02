package com.example.bluetv

import android.content.SharedPreferences
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

internal object SubscriptionValidity {
    const val PANEL_KEY = "validade"
    const val PROVIDER_KEY = "provider_validade"

    private val isoDate = Regex("""^(\d{4})-(\d{2})-(\d{2})(?:$|[T ])""")
    private val localDate = Regex("""^(\d{1,2})/(\d{1,2})/(\d{4})(?:$|\s)""")
    private val brasilia = TimeZone.getTimeZone("America/Sao_Paulo")

    fun panel(prefs: SharedPreferences): String? = format(prefs.getString(PANEL_KEY, null))

    fun display(prefs: SharedPreferences): String? =
        panel(prefs) ?: format(prefs.getString(PROVIDER_KEY, null))

    fun format(raw: String?): String? {
        val value = raw?.trim().orEmpty()
        val formatter = SimpleDateFormat("dd/MM/yyyy", Locale("pt", "BR")).apply {
            timeZone = brasilia
            isLenient = false
        }
        value.toLongOrNull()?.let { timestamp ->
            val millis = when (timestamp) {
                in 1_000_000_000L..9_999_999_999L -> timestamp * 1_000
                in 1_000_000_000_000L..9_999_999_999_999L -> timestamp
                else -> return null
            }
            return formatter.format(Date(millis))
        }
        val date = isoDate.find(value)?.destructured?.let { (year, month, day) -> "$day/$month/$year" }
            ?: localDate.find(value)?.destructured?.let { (day, month, year) -> "$day/$month/$year" }
            ?: return null
        return runCatching { formatter.parse(date)?.let(formatter::format) }.getOrNull()
    }
}
