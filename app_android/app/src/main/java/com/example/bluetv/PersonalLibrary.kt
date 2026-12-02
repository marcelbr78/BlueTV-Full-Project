package com.example.bluetv

import android.app.DownloadManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Environment
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

internal data class LibraryItem(
    val kind: Kind,
    val id: String,
    val title: String,
    val artwork: String = "",
    val extension: String = "",
    val unrestricted: Boolean = false
) {
    enum class Kind(val path: String, val extension: String) {
        LIVE("live", "ts"), MOVIE("movie", "mp4"), SERIES("series", ""), EPISODE("series", "mp4")
    }

    val key get() = "${kind.name}:$id"
    val progressId get() = if (kind == Kind.EPISODE) "episode:$id" else id
    val canDownload get() = kind == Kind.MOVIE || kind == Kind.EPISODE

    fun encode() = JSONObject()
        .put("kind", kind.name).put("id", id).put("title", title).put("art", artwork)
        .put("ext", extension).put("unrestricted", unrestricted)

    fun putInto(intent: Intent) {
        intent.putExtra("library_item", encode().toString())
    }

    companion object {
        fun fromJson(value: JSONObject): LibraryItem? = runCatching {
            val id = value.getString("id").takeIf { it.isNotBlank() } ?: return null
            LibraryItem(
                Kind.valueOf(value.getString("kind")), id, value.getString("title"),
                value.optString("art"), value.optString("ext"), value.optBoolean("unrestricted")
            )
        }.getOrNull()

        fun fromIntent(intent: Intent): LibraryItem? = intent.getStringExtra("library_item")
            ?.let { runCatching { JSONObject(it) }.getOrNull() }?.let(::fromJson)

        fun fromChannel(channel: Channel, kind: Kind) = LibraryItem(
            kind, channel.id, channel.name, channel.logo,
            channel.url.toHttpUrlOrNull()?.pathSegments?.lastOrNull()?.substringAfterLast('.', "").orEmpty(),
            channel.unrestricted
        )
    }
}

internal class PersonalLibrary(private val context: Context) {
    private val access = CatalogAccess(context)
    private val catalog = access.preferences
    private val store = context.getSharedPreferences("bluetv_library_${access.namespace}", Context.MODE_PRIVATE)
    private val manager = context.getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager

    private fun rows(key: String): List<JSONObject> {
        val array = runCatching { JSONArray(store.getString(key, "[]")) }.getOrElse { JSONArray() }
        return (0 until array.length()).mapNotNull(array::optJSONObject)
    }

    private fun save(key: String, entries: List<JSONObject>) {
        store.edit().putString(key, JSONArray(entries).toString()).apply()
    }

    fun favorites() = rows("favorites").mapNotNull(LibraryItem::fromJson)
    fun history() = rows("history").mapNotNull(LibraryItem::fromJson)
    fun continuing() = history().filter { it.canDownload && ProgressManager.getProgress(context, it.progressId) > 0 }
    fun isFavorite(item: LibraryItem) = favorites().any { it.key == item.key }

    fun toggleFavorite(item: LibraryItem): Boolean {
        if (item.id.isBlank()) return false
        val current = favorites()
        val existing = current.any { it.key == item.key }
        val remaining = current.filterNot { it.key == item.key }
        save("favorites", (if (existing) remaining else listOf(item) + remaining).map(LibraryItem::encode))
        return !existing
    }

    fun recoverFavorites(channels: List<Channel>, kind: LibraryItem.Kind): Set<String> {
        val current = favorites()
        val pending = if (store.contains("legacy_favorites")) {
            store.getStringSet("legacy_favorites", emptySet()).orEmpty()
        } else if (!catalog.contains("favorites_migrated")) {
            catalog.getString("favorites", "").orEmpty().split(',').filter(String::isNotBlank).toSet()
        } else emptySet()
        val recovered = if (pending.isEmpty()) emptyList() else channels.asSequence()
            .filter { it.id in pending }
            .distinctBy(Channel::id)
            .map { LibraryItem.fromChannel(it, kind) }
            .toList()
        val remaining = pending - recovered.map { it.id }.toSet()
        val updated = (current + recovered).distinctBy { it.key }
        store.edit().putStringSet("legacy_favorites", remaining).apply()
        if (!catalog.contains("favorites_migrated")) {
            catalog.edit().putBoolean("favorites_migrated", true).apply()
        }
        if (updated != current) save("favorites", updated.map(LibraryItem::encode))
        val matching = updated.asSequence().filter { it.kind == kind }.map(LibraryItem::id).toSet()
        return channels.asSequence().map(Channel::id).filter { it in matching }.toSet()
    }

    fun record(item: LibraryItem) {
        if (item.id.isBlank()) return
        save("history", (listOf(item) + history().filterNot { it.key == item.key }).take(100).map(LibraryItem::encode))
    }

    fun clearHistory() = store.edit().remove("history").apply()

    fun url(item: LibraryItem): String? = access.streamUrl(item)

    fun open(item: LibraryItem, resume: Boolean = false, downloaded: Uri? = null) {
        val url = downloaded?.toString() ?: url(item)
        if (url == null && item.kind != LibraryItem.Kind.SERIES) return
        val details = downloaded == null && !resume && item.kind in listOf(LibraryItem.Kind.MOVIE, LibraryItem.Kind.SERIES)
        context.startActivity(Intent(context, if (details) DetailActivity::class.java else PlayerActivity::class.java).apply {
            item.putInto(this)
            putExtra("stream_url", url.orEmpty())
            putExtra("stream_id", item.progressId)
            putExtra("is_series", item.kind == LibraryItem.Kind.SERIES)
            putExtra("live", item.kind == LibraryItem.Kind.LIVE)
            putExtra("channel_name", item.title)
            putExtra("channel_logo", item.artwork)
            if (!details && item.canDownload) putExtra("start_pos", ProgressManager.getProgress(context, item.progressId))
        })
    }

    data class Download(val item: LibraryItem, val id: Long, val status: Int)
    enum class DownloadResult { QUEUED, EXISTS, FAILED }

    fun downloads(): List<Download> = rows("downloads").mapNotNull { row ->
        val item = row.optJSONObject("item")?.let(LibraryItem::fromJson) ?: return@mapNotNull null
        val id = row.optLong("id", -1L)
        val status = runCatching {
            manager.query(DownloadManager.Query().setFilterById(id))?.use { cursor ->
                if (cursor.moveToFirst()) cursor.getInt(cursor.getColumnIndexOrThrow(DownloadManager.COLUMN_STATUS)) else null
            }
        }.getOrNull() ?: DownloadManager.STATUS_FAILED
        Download(item, id, status)
    }

    fun enqueue(item: LibraryItem): DownloadResult {
        if (!item.canDownload) return DownloadResult.FAILED
        if (downloads().any { it.item.key == item.key }) return DownloadResult.EXISTS
        val source = url(item) ?: return DownloadResult.FAILED
        val id = runCatching {
            manager.enqueue(DownloadManager.Request(Uri.parse(source))
                .setTitle(item.title)
                .setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
                .setDestinationInExternalFilesDir(context, Environment.DIRECTORY_MOVIES, "${UUID.randomUUID()}.media"))
        }.getOrNull() ?: return DownloadResult.FAILED
        save("downloads", listOf(JSONObject().put("id", id).put("item", item.encode())) + rows("downloads"))
        return DownloadResult.QUEUED
    }

    fun downloadUri(download: Download): Uri? = manager.getUriForDownloadedFile(download.id)

    fun remove(download: Download) {
        manager.remove(download.id)
        save("downloads", rows("downloads").filterNot { it.optLong("id") == download.id })
    }
}
