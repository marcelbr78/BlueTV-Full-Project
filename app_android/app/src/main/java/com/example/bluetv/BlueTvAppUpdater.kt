package com.example.bluetv

import android.app.Activity
import android.app.AlertDialog
import android.app.ProgressDialog
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.widget.Toast
import androidx.core.content.FileProvider
import okhttp3.Call
import okhttp3.Callback
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.security.MessageDigest
import java.util.Locale
import java.util.concurrent.TimeUnit

/** Checks the release configured in the BlueTV admin panel and offers a verified APK install. */
internal class BlueTvAppUpdater(private val activity: Activity) {
    private val main = Handler(Looper.getMainLooper())
    private val client = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .build()

    fun checkForUpdate() {
        val now = android.os.SystemClock.elapsedRealtime()
        synchronized(BlueTvAppUpdater::class.java) {
            if (checking || (lastCheckAt > 0 && now - lastCheckAt < CHECK_INTERVAL_MS)) return
            checking = true
            lastCheckAt = now
        }
        val request = Request.Builder()
            .url("${BuildConfig.BACKEND_URL}/app/bluetv/update")
            .header("x-api-key", BuildConfig.APP_API_KEY)
            .get()
            .build()
        client.newCall(request).enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) = finishCheck()

            override fun onResponse(call: Call, response: Response) {
                val release = runCatching {
                    response.use {
                        if (!it.isSuccessful) return@use null
                        JSONObject(it.body?.string().orEmpty()).optJSONObject("release")
                    }
                }.getOrNull()
                finishCheck()
                if (release == null || release.optLong("version_code") <= BuildConfig.VERSION_CODE) return
                val name = release.optString("version_name")
                val pathOrUrl = release.optString("apk_url")
                val sha256 = release.optString("sha256").lowercase(Locale.ROOT)
                val url = if (pathOrUrl.startsWith('/')) {
                    BuildConfig.BACKEND_URL.trimEnd('/') + pathOrUrl
                } else pathOrUrl
                if (name.isBlank() || !Uri.parse(url).scheme.equals("https", true) || !sha256.matches(Regex("[a-f0-9]{64}"))) return
                main.post {
                    if (activity.isFinishing || activity.isDestroyed) return@post
                    AlertDialog.Builder(activity)
                        .setTitle("Atualização do BlueTV")
                        .setMessage("A versão $name está disponível. Deseja baixar e instalar agora?")
                        .setNegativeButton("Depois", null)
                        .setPositiveButton("Atualizar") { _, _ -> downloadAndInstall(name, url, sha256) }
                        .show()
                }
            }
        })
    }

    fun resumePendingInstallation() {
        val prefs = activity.getSharedPreferences(PREFS, Activity.MODE_PRIVATE)
        val path = prefs.getString(PENDING_APK, null) ?: return
        if (!File(path).isFile || !canInstallPackages()) return
        prefs.edit().remove(PENDING_APK).apply()
        install(File(path))
    }

    private fun downloadAndInstall(version: String, address: String, expectedHash: String) {
        val progress = ProgressDialog(activity).apply {
            setTitle("Atualizando BlueTV")
            setMessage("Baixando versão $version…")
            setIndeterminate(true)
            setCancelable(false)
            show()
        }
        val requestBuilder = Request.Builder().url(address).get()
        if (Uri.parse(address).host.equals(Uri.parse(BuildConfig.BACKEND_URL).host, true)) {
            requestBuilder.header("x-api-key", BuildConfig.APP_API_KEY)
        }
        val request = requestBuilder.build()
        client.newCall(request).enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) = finishDownload(progress, "Não foi possível baixar a atualização.")

            override fun onResponse(call: Call, response: Response) {
                var result: File? = null
                var error: String? = null
                try {
                    response.use { res ->
                        if (!res.isSuccessful || !res.request.url.isHttps) throw IOException("Link de download inválido.")
                        val body = res.body ?: throw IOException("O servidor não enviou o APK.")
                        val directory = File(activity.cacheDir, "updates").apply { if (!exists()) mkdirs() }
                        val target = File(directory, "BlueTV-$version.apk")
                        val digest = MessageDigest.getInstance("SHA-256")
                        var total = 0L
                        body.byteStream().use { input ->
                            FileOutputStream(target).use { output ->
                                val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
                                while (true) {
                                    val count = input.read(buffer)
                                    if (count < 0) break
                                    total += count
                                    if (total > MAX_APK_BYTES) throw IOException("O APK excede o tamanho permitido.")
                                    digest.update(buffer, 0, count)
                                    output.write(buffer, 0, count)
                                }
                                output.fd.sync()
                            }
                        }
                        val actual = digest.digest().joinToString("") { "%02x".format(it) }
                        if (actual != expectedHash) {
                            target.delete()
                            throw IOException("A verificação do APK falhou.")
                        }
                        result = target
                    }
                } catch (e: Exception) {
                    error = e.message ?: "Falha ao verificar o APK."
                }
                val downloaded = result
                val message = error
                main.post {
                    if (progress.isShowing) progress.dismiss()
                    if (activity.isFinishing || activity.isDestroyed) return@post
                    if (downloaded == null) {
                        Toast.makeText(activity, message ?: "Falha ao baixar atualização.", Toast.LENGTH_LONG).show()
                    } else if (!canInstallPackages()) {
                        activity.getSharedPreferences(PREFS, Activity.MODE_PRIVATE).edit()
                            .putString(PENDING_APK, downloaded.absolutePath).apply()
                        AlertDialog.Builder(activity)
                            .setTitle("Permitir atualização")
                            .setMessage("Permita que o BlueTV instale atualizações nesta TV. Depois, confirme a instalação do Android.")
                            .setNegativeButton("Agora não", null)
                            .setPositiveButton("Abrir configurações") { _, _ -> openInstallSettings() }
                            .show()
                    } else {
                        install(downloaded)
                    }
                }
            }
        })
    }

    private fun finishDownload(progress: ProgressDialog, message: String) {
        main.post {
            if (progress.isShowing) progress.dismiss()
            if (!activity.isFinishing && !activity.isDestroyed) {
                Toast.makeText(activity, message, Toast.LENGTH_LONG).show()
            }
        }
    }

    private fun canInstallPackages(): Boolean =
        Build.VERSION.SDK_INT < Build.VERSION_CODES.O || activity.packageManager.canRequestPackageInstalls()

    private fun openInstallSettings() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            activity.startActivity(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${activity.packageName}")))
        }
    }

    private fun install(apk: File) {
        try {
            val uri = FileProvider.getUriForFile(activity, "${BuildConfig.APPLICATION_ID}.fileprovider", apk)
            val intent = Intent(Intent.ACTION_VIEW)
                .setDataAndType(uri, "application/vnd.android.package-archive")
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
            activity.startActivity(intent)
        } catch (_: Exception) {
            Toast.makeText(activity, "Não foi possível abrir o instalador do Android.", Toast.LENGTH_LONG).show()
        }
    }

    private fun finishCheck() {
        synchronized(BlueTvAppUpdater::class.java) { checking = false }
    }

    companion object {
        private const val CHECK_INTERVAL_MS = 60_000L
        private const val MAX_APK_BYTES = 128L * 1024 * 1024
        private const val PREFS = "bluetv_prefs"
        private const val PENDING_APK = "pending_update_apk"
        @Volatile private var checking = false
        @Volatile private var lastCheckAt = 0L
    }
}
