package com.example.bluetv

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.util.AtomicFile
import android.util.JsonReader
import android.util.JsonWriter
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.io.FilterOutputStream
import java.io.Reader
import java.io.Writer
import java.security.MessageDigest
import java.util.concurrent.Executors
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream

internal class VodCache(context: Context) {
    private val root = File(context.noBackupFilesDir, "vod_catalog")
    private val changes = context.getSharedPreferences("bluetv_vod_updates", Context.MODE_PRIVATE)
    private val savedTimes = mutableMapOf<Key, Long>()

    data class Key(val account: String, val kind: String, val tab: String, val scope: String = "")

    data class Entry<T>(val value: T, val savedAt: Long) {
        fun isFresh(invalidatedAt: Long): Boolean = fresh(savedAt, invalidatedAt)
    }

    fun invalidate(account: String) {
        changes.edit().putLong(account, System.currentTimeMillis()).apply()
    }

    fun invalidatedAt(account: String): Long = changes.getLong(account, 0)

    fun isKnownFresh(key: Key): Boolean =
        savedTimes[key]?.let { fresh(it, invalidatedAt(key.account)) } == true

    fun <T> read(key: Key, decode: (Reader) -> T, onRead: (Entry<T>?) -> Unit) {
        disk.execute {
            val file = fileFor(key)
            val entry = runCatching {
                AtomicFile(file).openRead().use { raw ->
                    DataInputStream(GZIPInputStream(raw)).use { data ->
                        val savedAt = data.readLong()
                        val value = decode(data.bufferedReader(Charsets.UTF_8))
                        Entry(value, savedAt)
                    }
                }
            }.getOrNull()
            if (entry != null) file.setLastModified(System.currentTimeMillis())
            main.post {
                if (entry != null) savedTimes[key] = entry.savedAt
                onRead(entry)
            }
        }
    }

    fun <T> write(key: Key, value: T, savedAt: Long, encode: (T, Writer) -> Unit) {
        savedTimes[key] = savedAt
        disk.execute {
            runCatching {
                val file = fileFor(key)
                file.parentFile?.mkdirs()
                val atomic = AtomicFile(file)
                val raw = atomic.startWrite()
                try {
                    val wrapper = object : FilterOutputStream(raw) {
                        override fun write(b: ByteArray, off: Int, len: Int) = raw.write(b, off, len)
                        override fun close() = flush()
                    }
                    DataOutputStream(GZIPOutputStream(wrapper)).use {
                        it.writeLong(savedAt)
                        val output = it.bufferedWriter(Charsets.UTF_8)
                        encode(value, output)
                        output.flush()
                    }
                    if (raw.channel.size() > MAX_ENTRY_BYTES) {
                        atomic.failWrite(raw)
                        return@runCatching
                    }
                    atomic.finishWrite(raw)
                } catch (error: Exception) {
                    atomic.failWrite(raw)
                    throw error
                }
                trim()
            }
        }
    }

    private fun fileFor(key: Key): File {
        val identity = listOf(key.kind, key.tab, key.scope).joinToString("\u0000")
        val digest = MessageDigest.getInstance("SHA-256").digest(identity.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }
        return File(File(root, key.account), "$digest.snapshot")
    }

    private fun trim() {
        val files = root.walkTopDown().filter { it.isFile && it.extension == "snapshot" }
            .sortedBy(File::lastModified).toList()
        var bytes = files.sumOf(File::length)
        for (file in files) {
            if (bytes <= MAX_CACHE_BYTES) break
            val size = file.length()
            if (file.delete()) bytes -= size
        }
    }

    companion object {
        private const val REFRESH_MS = 24 * 60 * 60 * 1000L
        private const val MAX_ENTRY_BYTES = 16 * 1024 * 1024L
        private const val MAX_CACHE_BYTES = 64 * 1024 * 1024L
        private val disk = Executors.newSingleThreadExecutor()
        private val main = Handler(Looper.getMainLooper())

        private fun fresh(savedAt: Long, invalidatedAt: Long): Boolean {
            val age = System.currentTimeMillis() - savedAt
            return savedAt >= invalidatedAt && age in 0 until REFRESH_MS
        }

        fun encodeTitles(titles: List<Channel>, output: Writer) {
            val rows = JsonWriter(output)
            rows.beginArray()
            for (title in titles) {
                rows.beginArray()
                rows.value(title.id)
                rows.value(title.name)
                rows.value(title.logo)
                rows.value(title.url.toHttpUrlOrNull()?.pathSegments?.lastOrNull().orEmpty())
                rows.value(title.year)
                rows.value(title.unrestricted)
                rows.endArray()
            }
            rows.endArray()
        }

        fun decodeTitles(input: Reader, access: CatalogAccess, category: String, series: Boolean): List<Channel> {
            val rows = JsonReader(input)
            val movieBase = if (series) null else access.base?.newBuilder()
                    ?.addPathSegment("movie")
                    ?.addPathSegment(access.user)
                    ?.addPathSegment(access.password)
                    ?.build()
            return buildList {
                rows.beginArray()
                while (rows.hasNext()) {
                    rows.beginArray()
                    val id = rows.nextString()
                    val name = rows.nextString()
                    val cover = rows.nextString()
                    val filename = rows.nextString()
                    val year = rows.nextString()
                    val unrestricted = rows.nextBoolean()
                    rows.endArray()
                    val url = movieBase?.newBuilder()?.addPathSegment(filename)?.build()?.toString().orEmpty()
                    add(Channel(id, name, url, cover, category, id, year = year, unrestricted = unrestricted))
                }
                rows.endArray()
            }
        }
    }
}
