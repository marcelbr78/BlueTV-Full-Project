package com.example.bluetv

import org.json.JSONArray
import org.json.JSONObject
import java.text.Normalizer
import java.util.Locale

data class CatalogMetadata(
    val categories: List<String> = emptyList(),
    val genres: List<String> = emptyList(),
    val countries: List<String> = emptyList(),
    val audio: List<String> = emptyList(),
    val rating: Double? = null
)

internal object CatalogFields {
    private val marks = Regex("\\p{M}+")
    private val separator = Regex("[,;|/]")
    private val yearPrefix = Regex("^(?:19|20)\\d{2}(?!\\d)")
    private val yearInTitle = Regex("[\\[(]((?:19|20)\\d{2})[\\])]")

    fun normalize(text: String): String =
        marks.replace(Normalizer.normalize(text, Normalizer.Form.NFD), "").lowercase(Locale.ROOT)

    fun year(row: JSONObject, title: String): String =
        sequenceOf("year", "release_year", "releaseDate", "release_date", "releasedate")
            .mapNotNull { yearPrefix.find(row.optString(it).trim())?.value }
            .firstOrNull() ?: yearInTitle.find(title)?.groupValues?.get(1).orEmpty()

    fun metadata(row: JSONObject, categories: List<String>): CatalogMetadata = CatalogMetadata(
        categories = categories.filter(String::isNotBlank).distinctBy(::normalize),
        genres = values(row, "genre", "genres"),
        countries = values(row, "country", "countries"),
        audio = values(row, "audio_language", "audio_languages", "audio"),
        rating = row.optString("rating").replace(',', '.').toDoubleOrNull()?.takeIf { it > 0 && it <= 10 }
    )

    private fun values(row: JSONObject, vararg names: String): List<String> = names.asSequence()
        .flatMap { name ->
            when (val value = row.opt(name)) {
                is JSONArray -> (0 until value.length()).asSequence().mapNotNull { value.opt(it) as? String }
                is String -> value.splitToSequence(separator)
                else -> emptySequence()
            }
        }
        .map(String::trim)
        .filter { it.isNotEmpty() && !it.equals("null", true) }
        .distinctBy(::normalize)
        .toList()
}
