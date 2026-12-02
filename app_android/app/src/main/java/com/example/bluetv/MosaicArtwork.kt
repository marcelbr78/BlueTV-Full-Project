package com.example.bluetv

import android.content.Context
import android.os.Build
import com.bumptech.glide.Glide
import com.bumptech.glide.Priority
import com.bumptech.glide.load.DataSource
import com.bumptech.glide.load.Options
import com.bumptech.glide.load.data.DataFetcher
import com.bumptech.glide.load.model.ModelLoader
import com.bumptech.glide.load.model.ModelLoaderFactory
import com.bumptech.glide.load.model.MultiModelLoaderFactory
import com.bumptech.glide.signature.ObjectKey
import okhttp3.Call
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import java.io.IOException
import java.io.InputStream
import java.security.KeyStore
import java.security.cert.CertificateFactory
import java.util.concurrent.TimeUnit
import javax.net.ssl.SSLContext
import javax.net.ssl.TrustManagerFactory
import javax.net.ssl.X509TrustManager

internal object MosaicArtwork {
    private const val TMDB_HOST = "image.tmdb.org"
    private var registered = false

    fun model(context: Context, source: String): Any {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N_MR1) return source
        val url = source.toHttpUrlOrNull() ?: return source
        val standardPort = if (url.isHttps) 443 else 80
        if (url.host != TMDB_HOST || url.port != standardPort) return source
        if (!registerLoader(context.applicationContext)) return source
        return TmdbImage(url.newBuilder().scheme("https").port(443).build())
    }

    @Synchronized
    private fun registerLoader(context: Context): Boolean {
        if (registered) return true
        val client = runCatching { buildImageClient(context) }.getOrNull() ?: return false
        Glide.get(context).registry.append(
            TmdbImage::class.java, InputStream::class.java,
            object : ModelLoaderFactory<TmdbImage, InputStream> {
                override fun build(multiFactory: MultiModelLoaderFactory) = TmdbImageLoader(client)
                override fun teardown() = Unit
            }
        )
        registered = true
        return true
    }

    private fun buildImageClient(context: Context): OkHttpClient {
        // Android 6 and 7.0 lack ISRG Root X1. This trust store is used only for TMDB artwork.
        val root = context.resources.openRawResource(R.raw.isrg_root_x1).use {
            CertificateFactory.getInstance("X.509").generateCertificate(it)
        }
        val roots = KeyStore.getInstance(KeyStore.getDefaultType()).apply {
            load(null)
            setCertificateEntry("isrg-root-x1", root)
        }
        val trustManager = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm()).apply {
            init(roots)
        }.trustManagers.filterIsInstance<X509TrustManager>().single()
        val tls = SSLContext.getInstance("TLS").apply { init(null, arrayOf(trustManager), null) }
        return OkHttpClient.Builder()
            .sslSocketFactory(tls.socketFactory, trustManager)
            .followRedirects(false)
            .callTimeout(15, TimeUnit.SECONDS)
            .build()
    }

    private data class TmdbImage(val url: HttpUrl)

    private class TmdbImageLoader(private val client: OkHttpClient) : ModelLoader<TmdbImage, InputStream> {
        override fun handles(model: TmdbImage) = true

        override fun buildLoadData(model: TmdbImage, width: Int, height: Int, options: Options):
            ModelLoader.LoadData<InputStream> {
            val request = Request.Builder().url(model.url).build()
            return ModelLoader.LoadData(ObjectKey(model.url), TmdbImageFetcher(client.newCall(request)))
        }
    }

    private class TmdbImageFetcher(private val call: Call) : DataFetcher<InputStream> {
        private var response: Response? = null

        override fun loadData(priority: Priority, callback: DataFetcher.DataCallback<in InputStream>) {
            val stream = try {
                val received = call.execute()
                response = received
                if (!received.isSuccessful) throw IOException("TMDB HTTP ${received.code}")
                received.body?.byteStream() ?: throw IOException("Imagem TMDB vazia")
            } catch (error: IOException) {
                callback.onLoadFailed(error)
                return
            }
            callback.onDataReady(stream)
        }

        override fun getDataClass() = InputStream::class.java
        override fun getDataSource() = DataSource.REMOTE
        override fun cancel() = call.cancel()

        override fun cleanup() {
            response?.close()
            response = null
        }
    }
}
