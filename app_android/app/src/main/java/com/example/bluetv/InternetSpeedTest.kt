package com.example.bluetv

import android.os.SystemClock
import okhttp3.Call
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import okio.Buffer
import java.io.IOException
import java.util.concurrent.TimeUnit

internal class InternetSpeedTest {
    data class Result(val downloadMbps: Double, val uploadMbps: Double, val latencyMs: Long)

    private val client = OkHttpClient.Builder().callTimeout(12, TimeUnit.SECONDS).build()
    @Volatile private var cancelled = false
    @Volatile private var activeCall: Call? = null

    fun run(): Result {
        download(0)
        val latency = List(3) { download(0) }.sorted()[1] / 1_000_000
        val pilotDown = mbps(250_000, download(250_000))
        val downloadBytes = sampleSize(pilotDown, 250_000, 10_000_000)
        val down = mbps(downloadBytes, download(downloadBytes))
        val pilotUp = mbps(250_000, upload(250_000))
        val uploadBytes = sampleSize(pilotUp, 125_000, 2_000_000)
        val up = mbps(uploadBytes, upload(uploadBytes))
        return Result(down, up, latency)
    }

    fun cancel() {
        cancelled = true
        activeCall?.cancel()
    }

    private fun mbps(bytes: Int, nanos: Long): Double = bytes * 8_000.0 / nanos.coerceAtLeast(1)

    private fun sampleSize(mbps: Double, minimum: Int, maximum: Int): Int =
        (mbps * 187_500).toInt().coerceIn(minimum, maximum)

    private fun download(bytes: Int): Long = measure(
        Request.Builder().url("https://speed.cloudflare.com/__down?bytes=$bytes").build()
    ) { response ->
        if (bytes > 0) {
            val source = response.body?.source() ?: throw IOException("Resposta vazia")
            val buffer = Buffer()
            var received = 0L
            while (received < bytes) {
                val length = source.read(buffer, minOf(32_768, bytes - received))
                if (length == -1L) throw IOException("Transferência incompleta")
                received += length
                buffer.clear()
            }
        }
    }

    private fun upload(bytes: Int): Long = measure(
        Request.Builder().url("https://speed.cloudflare.com/__up")
            .post(ByteArray(bytes).toRequestBody("application/octet-stream".toMediaType()))
            .build()
    ) { }

    private inline fun measure(request: Request, consume: (Response) -> Unit): Long {
        val call = client.newCall(request)
        activeCall = call
        try {
            if (cancelled) throw IOException("Teste cancelado")
            val start = SystemClock.elapsedRealtimeNanos()
            call.execute().use { response ->
                if (!response.isSuccessful) throw IOException("HTTP ${response.code}")
                consume(response)
                return SystemClock.elapsedRealtimeNanos() - start
            }
        } finally {
            activeCall = null
        }
    }
}
