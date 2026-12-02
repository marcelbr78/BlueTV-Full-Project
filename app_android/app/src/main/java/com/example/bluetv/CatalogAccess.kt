package com.example.bluetv

import android.content.Context
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import java.security.MessageDigest

internal class CatalogAccess(context: Context) {
    val preferences = context.getSharedPreferences("bluetv_prefs", Context.MODE_PRIVATE)

    private fun value(current: String, legacy: String): String =
        preferences.getString(current, null)?.takeIf { it.isNotBlank() && it != "null" }
            ?: preferences.getString(legacy, "").orEmpty()

    private val host = value("pref_host", "host").trim().trimEnd('/')
        .let { if (it.isNotEmpty() && "://" !in it) "http://$it" else it }
    val base = host.toHttpUrlOrNull()
    val user = value("pref_username", "username")
    val password = value("pref_password", "password")

    val namespace: String = MessageDigest.getInstance("SHA-256").digest(
        listOf(base?.toString().orEmpty(), user, value("pref_client_code", "client_id")).joinToString("\u0000").toByteArray()
    ).joinToString("") { "%02x".format(it) }
    fun streamUrl(item: LibraryItem): String? {
        if (item.kind == LibraryItem.Kind.SERIES || user.isBlank() || password.isBlank()) return null
        val extension = item.extension.takeIf { it.matches(Regex("[A-Za-z0-9]{1,8}")) } ?: item.kind.extension
        return base?.newBuilder()?.addPathSegment(item.kind.path)?.addPathSegment(user)?.addPathSegment(password)
            ?.addPathSegment("${item.id}.$extension")?.build()?.toString()
    }
}
