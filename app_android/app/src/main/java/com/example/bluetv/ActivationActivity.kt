package com.example.bluetv

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.View
import android.widget.*
import androidx.appcompat.app.AppCompatActivity
import okhttp3.*
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.io.IOException
import java.util.UUID
import java.util.concurrent.TimeUnit

class ActivationActivity : AppCompatActivity() {

    private val BACKEND_URL = BuildConfig.BACKEND_URL
    private val API_KEY = BuildConfig.APP_API_KEY
    private val PREFS_NAME = "bluetv_prefs"

    private val client = OkHttpClient.Builder()
        .connectTimeout(30, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .build()

    private val handler = Handler(Looper.getMainLooper())
    private var pollingRunnable: Runnable? = null

    private lateinit var tvClientId: TextView
    private lateinit var tvStatus: TextView
    private lateinit var btnSolicitar: Button
    private lateinit var ivQrCode: ImageView
    private lateinit var progressBar: ProgressBar

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_activation)

        tvClientId = findViewById(R.id.tvClientId)
        tvStatus   = findViewById(R.id.tvStatus)
        btnSolicitar = findViewById(R.id.btnSolicitar)
        val btnAtivarDepois = findViewById<Button>(R.id.btnAtivarDepois)
        ivQrCode   = findViewById(R.id.ivQrCode)
        progressBar = findViewById(R.id.progressBar)

        val clientId = getOrCreateClientId()
        tvClientId.text = clientId
        val prefs = getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val signedOut = prefs.getString("status", "") == "signed_out"
        generateQrCode(clientId)
        btnSolicitar.setOnClickListener { openWhatsApp(clientId) }

        if (signedOut) {
            findViewById<TextView>(R.id.tvActivationInstructions).setText(R.string.activation_signed_out_instructions)
            progressBar.visibility = View.GONE
            tvStatus.setText(R.string.account_signed_out)
            btnAtivarDepois.setText(R.string.account_reconnect)
            btnAtivarDepois.setOnClickListener {
                prefs.edit().putString("status", "pending").apply()
                btnAtivarDepois.isEnabled = false
                progressBar.visibility = View.VISIBLE
                tvStatus.text = "Aguardando ativação..."
                startPolling(clientId)
            }
        } else {
            tvStatus.text = "Aguardando ativação..."
            startPolling(clientId)
            btnAtivarDepois.setOnClickListener {
                prefs.edit().putString("status", "skipped").apply()
                pollingRunnable?.let { handler.removeCallbacks(it) }
                startActivity(Intent(this, HomeActivity::class.java))
                finish()
            }
        }
    }

    private fun getOrCreateClientId(): String {
        val prefs = getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        var id = prefs.getString("client_id", null)
        if (id == null) {
            id = generateDeviceId()
            prefs.edit().putString("client_id", id).apply()
            registerClient(id)
        }
        return id
    }

    private fun generateDeviceId(): String {
        val chars = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789"
        val androidId = android.provider.Settings.Secure.getString(
            contentResolver, android.provider.Settings.Secure.ANDROID_ID
        )
        return "BLUETV-" + if (!androidId.isNullOrEmpty()) {
            val seed = androidId.toLongOrNull(16) ?: androidId.hashCode().toLong()
            val rng = java.util.Random(seed)
            (1..5).map { chars[rng.nextInt(chars.length)] }.joinToString("")
        } else {
            (1..5).map { chars.random() }.joinToString("")
        }
    }

    private fun registerClient(clientId: String) {
        val json = JSONObject()
        json.put("client_code", clientId)
        json.put("device_id", UUID.randomUUID().toString())
        json.put("device_model", android.os.Build.MANUFACTURER + " " + android.os.Build.MODEL)
        val body = json.toString().toRequestBody("application/json".toMediaType())
        val req = Request.Builder().url("$BACKEND_URL/app/register")
            .post(body).addHeader("x-api-key", API_KEY).build()
        client.newCall(req).enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) {
                runOnUiThread { tvStatus.text = "Sem conexão. Tentando..." }
            }
            override fun onResponse(call: Call, response: Response) {
                response.close()
                runOnUiThread { tvStatus.text = "Aguardando ativação..." }
            }
        })
    }

    private fun generateQrCode(clientId: String) {
        val msg = "Olá bom dia! Sou cliente ID $clientId e gostaria de um teste iptv BlueTV"
        runCatching { SupportContact.qr(SupportContact.link(msg), 300) }
            .onSuccess { ivQrCode.setImageBitmap(it) }
    }

    private fun openWhatsApp(clientId: String) {
        val msg = "Olá bom dia! Sou cliente ID $clientId e gostaria de um teste iptv BlueTV"
        SupportContact.open(this, SupportContact.link(msg))
    }

    private fun startPolling(clientId: String) {
        pollingRunnable = object : Runnable {
            override fun run() {
                checkStatus(clientId)
                handler.postDelayed(this, 5000)
            }
        }
        handler.post(pollingRunnable!!)
    }

    private fun checkStatus(clientId: String) {
        val req = Request.Builder()
            .url("$BACKEND_URL/app/status/bluetv/$clientId")
            .addHeader("x-api-key", API_KEY).build()

        client.newCall(req).enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) {
                runOnUiThread { tvStatus.text = "Erro de conexão. Tentando..." }
            }

            override fun onResponse(call: Call, response: Response) {
                val body = response.body?.string()
                response.close()

                if (body == null) {
                    runOnUiThread { tvStatus.text = "Resposta vazia. Tentando..." }
                    return
                }

                try {
                    val json = JSONObject(body)
                    val status = json.optString("status")

                    runOnUiThread { tvStatus.text = "Status: $status" }

                    if (status == "ok") {
                        val x = json.optJSONObject("xtream") ?: run {
                            runOnUiThread { tvStatus.text = "Erro: xtream ausente" }
                            return
                        }

                        runOnUiThread {
                            if (isFinishing || isDestroyed) return@runOnUiThread
                            val prefs = getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                            if (prefs.getString("status", "") == "signed_out") return@runOnUiThread
                            prefs.edit()
                                .putString("status", "ok")
                                .putString("pref_host", x.optString("host"))
                                .putString("pref_username", x.optString("username"))
                                .putString("pref_password", x.optString("password"))
                                .putString("pref_client_code", clientId)
                                .putString(SubscriptionValidity.PANEL_KEY, x.optString("validade"))
                                .remove(SubscriptionValidity.PROVIDER_KEY)
                                .putString("m3u_url", x.optString("m3u_url"))
                                .apply()

                            pollingRunnable?.let { handler.removeCallbacks(it) }
                            startActivity(Intent(this@ActivationActivity, HomeActivity::class.java))
                            finish()
                        }
                    }
                } catch (e: Exception) {
                    runOnUiThread { tvStatus.text = "Erro: ${e.message}" }
                }
            }
        })
    }

    override fun onDestroy() {
        super.onDestroy()
        pollingRunnable?.let { handler.removeCallbacks(it) }
    }

    override fun onResume() {
        super.onResume()
        BlueTvAppUpdater(this).checkForUpdate()
        BlueTvAppUpdater(this).resumePendingInstallation()
    }
}
