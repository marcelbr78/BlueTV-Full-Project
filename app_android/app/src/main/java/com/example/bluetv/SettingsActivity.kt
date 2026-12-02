package com.example.bluetv

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.content.SharedPreferences
import android.os.Bundle
import android.util.TypedValue
import android.view.View
import android.widget.Button
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.annotation.IdRes
import androidx.annotation.StringRes
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.isVisible
import com.bumptech.glide.Glide
import com.example.bluetv.databinding.ActivitySettingsBinding
import kotlin.math.roundToInt

class SettingsActivity : AppCompatActivity() {
    private enum class Section(@IdRes val tileId: Int) {
        ACCOUNT(R.id.tileAccount),
        PLAYBACK(R.id.tilePlayback),
        CAPTIONS(R.id.tileCaptions),
        PARENTAL(R.id.tileParental),
        LIBRARY(R.id.tileLibrary),
        INTERNET(R.id.tileInternet),
        MAINTENANCE(R.id.tileMaintenance),
        SUPPORT(R.id.tileSupport)
    }

    private data class Option(val label: CharSequence, val onClick: (Button) -> Unit)

    private lateinit var binding: ActivitySettingsBinding
    private val prefs by lazy { getSharedPreferences("bluetv_prefs", MODE_PRIVATE) }
    private val playback by lazy { PlaybackPreferences(this) }
    private val parental by lazy { ParentalControls(this) }
    private var speedTest: InternetSpeedTest? = null
    private var openSection: Section? = null
    private val validityListener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
        if (key == SubscriptionValidity.PANEL_KEY || key == SubscriptionValidity.PROVIDER_KEY) updateValidity()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivitySettingsBinding.inflate(layoutInflater)
        setContentView(binding.root)

        binding.btnBack.setOnClickListener { navigateBack() }
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() = navigateBack()
        })
        binding.tvClientId.setOnClickListener {
            val id = prefs.value("client_id", "pref_client_code") ?: return@setOnClickListener
            val clipboard = getSystemService(CLIPBOARD_SERVICE) as ClipboardManager
            clipboard.setPrimaryClip(ClipData.newPlainText(getString(R.string.account_device), id))
            Toast.makeText(this, R.string.account_device_copied, Toast.LENGTH_SHORT).show()
        }
        val columns = binding.settingsGrid.columnCount
        Section.entries.forEachIndexed { index, section ->
            findViewById<Button>(section.tileId).apply {
                setOnClickListener { showSection(section) }
                if (index < columns) nextFocusUpId = binding.btnBack.id
                if (index % columns == 0) nextFocusLeftId = binding.tvClientId.id
            }
        }
        binding.settingsPanel.addOnLayoutChangeListener { panel, _, _, _, _, _, _, _, _ ->
            val gap = dp(5)
            val widthLimit = panel.width / columns - 2 * gap
            val heightLimit = (panel.height / 2 - 2 * gap).coerceAtLeast(dp(88))
            val size = minOf(widthLimit, heightLimit, dp(132))
            if (size > 0 && binding.tileAccount.layoutParams.width != size) {
                val verticalPadding = ((size - dp(72)) / 2).coerceAtLeast(dp(4))
                Section.entries.forEach { section ->
                    val tile = findViewById<Button>(section.tileId)
                    tile.setPaddingRelative(tile.paddingStart, verticalPadding, tile.paddingEnd, verticalPadding)
                    tile.setTextSize(TypedValue.COMPLEX_UNIT_SP, if (size < dp(110)) 13f else 15f)
                    tile.layoutParams = tile.layoutParams.apply {
                        width = size
                        height = size
                    }
                }
            }
        }
        val restoredSection = Section.entries.firstOrNull { it.name == savedInstanceState?.getString("section") }
        val restoredFocus = savedInstanceState?.getInt("focus", View.NO_ID) ?: View.NO_ID
        if (restoredSection == null) {
            showGrid(findViewById<View>(restoredFocus)?.id ?: binding.tileAccount.id)
        } else {
            showSection(restoredSection, savedInstanceState?.getInt("option") ?: 0)
            if (restoredFocus == binding.btnBack.id || restoredFocus == binding.tvClientId.id) {
                findViewById<View>(restoredFocus).requestFocus()
            }
        }
    }

    private fun dp(value: Int) = (value * resources.displayMetrics.density).roundToInt()

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putString("section", openSection?.name)
        outState.putInt("focus", currentFocus?.id ?: View.NO_ID)
        outState.putInt("option", binding.settingsOptions.indexOfChild(currentFocus).coerceAtLeast(0))
    }

    private fun navigateBack() {
        val section = openSection
        if (section == null) finish() else showGrid(section.tileId)
    }

    private fun showGrid(focusId: Int) {
        openSection = null
        binding.settingsSubmenu.isVisible = false
        binding.settingsScroll.isVisible = true
        binding.btnBack.nextFocusDownId = binding.tileAccount.id
        binding.tvClientId.nextFocusRightId = binding.tileAccount.id
        findViewById<View>(focusId).requestFocus()
        binding.settingsOptions.removeAllViews()
    }

    private fun showSection(section: Section, focusIndex: Int = 0) {
        openSection = section
        binding.tvSettingsSection.text = findViewById<Button>(section.tileId).text
        val container = binding.settingsOptions
        container.removeAllViews()
        val buttons = options(section).map { option ->
            val button = layoutInflater.inflate(R.layout.item_settings_option, container, false) as Button
            button.id = View.generateViewId()
            button.text = option.label
            button.nextFocusLeftId = binding.tvClientId.id
            button.setOnClickListener { option.onClick(button) }
            container.addView(button)
            button
        }
        val first = buttons.first()
        first.nextFocusUpId = binding.btnBack.id
        binding.btnBack.nextFocusDownId = first.id
        binding.tvClientId.nextFocusRightId = first.id
        binding.settingsScroll.isVisible = false
        binding.settingsSubmenu.isVisible = true
        binding.settingsOptionsScroll.scrollTo(0, 0)
        (buttons.getOrNull(focusIndex) ?: first).requestFocus()
    }

    private fun options(section: Section): List<Option> = when (section) {
        Section.ACCOUNT -> listOf(
            option(R.string.account_connection, ::showConnection),
            option(R.string.account_renew) { showSupport(R.string.account_renew, R.string.support_renew_message) },
            option(R.string.account_reactivate) { confirmReactivation() },
            option(R.string.account_sign_out) { confirmReactivation(signOut = true) }
        )
        Section.PLAYBACK -> listOf(
            playbackOption(PlaybackPreferences.Setting.SCREEN),
            playbackOption(PlaybackPreferences.Setting.AUDIO)
        )
        Section.CAPTIONS -> listOf(
            playbackOption(PlaybackPreferences.Setting.SUBTITLES),
            playbackOption(PlaybackPreferences.Setting.SIZE),
            playbackOption(PlaybackPreferences.Setting.COLOR)
        )
        Section.PARENTAL -> listOf(
            Option(parentalSummary()) { button ->
                parental.showSettings { button.text = parentalSummary() }
            }
        )
        Section.LIBRARY -> listOf(
            option(R.string.library_favorites) { openLibrary(LibraryPage.FAVORITES) },
            option(R.string.library_history) { openLibrary(LibraryPage.HISTORY) },
            option(R.string.library_continue) { openLibrary(LibraryPage.CONTINUE) },
            option(R.string.library_downloads) { openLibrary(LibraryPage.DOWNLOADS) }
        )
        Section.INTERNET -> listOf(
            option(R.string.account_speedtest, ::showSpeedTest),
            option(R.string.account_connection, ::showConnection)
        )
        Section.MAINTENANCE -> listOf(
            option(R.string.account_refresh_catalog) {
                setResult(RESULT_OK)
                finish()
            },
            Option(getText(R.string.account_clear_images), ::confirmClearImages),
            option(R.string.account_clear_history, ::confirmClearHistory),
            option(R.string.account_clear_progress, ::confirmClearProgress)
        )
        Section.SUPPORT -> listOf(
            option(R.string.account_help, ::showHelp),
            option(R.string.account_feedback) { showSupport(R.string.account_feedback, R.string.support_feedback_message) },
            option(R.string.account_about, ::showAbout)
        )
    }

    private fun option(@StringRes title: Int, onClick: () -> Unit) = Option(getText(title)) { onClick() }

    private fun playbackOption(setting: PlaybackPreferences.Setting) =
        Option(playback.summary(setting)) { button ->
            playback.choose(setting) { button.text = playback.summary(setting) }
        }

    private fun parentalSummary() = getString(
        R.string.account_setting_summary,
        getString(R.string.account_configure_pin),
        getString(if (parental.enabled) R.string.account_activated else R.string.account_off)
    )

    private fun showAbout() {
        AlertDialog.Builder(this)
            .setTitle(R.string.account_about)
            .setMessage(getString(R.string.account_version, BuildConfig.VERSION_NAME))
            .setPositiveButton(android.R.string.ok, null)
            .show()
    }

    override fun onResume() {
        super.onResume()
        updateAccount()
    }

    override fun onStart() {
        super.onStart()
        prefs.registerOnSharedPreferenceChangeListener(validityListener)
    }

    override fun onStop() {
        prefs.unregisterOnSharedPreferenceChangeListener(validityListener)
        super.onStop()
    }

    override fun onDestroy() {
        speedTest?.cancel()
        super.onDestroy()
    }

    private fun SharedPreferences.value(vararg keys: String): String? =
        keys.firstNotNullOfOrNull { key ->
            getString(key, null)?.takeUnless { it.isBlank() || it.equals("null", ignoreCase = true) }
        }

    private fun updateAccount() {
        val unknown = getString(R.string.account_unavailable)
        binding.tvAccountName.text = prefs.value("pref_username", "username") ?: applicationInfo.loadLabel(packageManager)
        binding.tvClientId.text = prefs.value("client_id", "pref_client_code") ?: unknown
        updateValidity()
        binding.tvActivationStatus.setText(
            when (prefs.getString("status", "pending")) {
                "ok" -> R.string.account_activated
                "skipped" -> R.string.account_activation_skipped
                else -> R.string.account_pending
            }
        )
    }

    private fun updateValidity() {
        binding.tvValidade.text = SubscriptionValidity.display(prefs) ?: getString(R.string.home_validity_unknown)
    }

    private fun showSpeedTest() {
        val dialog = AlertDialog.Builder(this)
            .setTitle(R.string.account_speedtest)
            .setMessage(R.string.speedtest_running)
            .setNegativeButton(R.string.account_close, null)
            .setPositiveButton(R.string.speedtest_repeat, null)
            .create()
        fun start() {
            val test = InternetSpeedTest()
            speedTest = test
            val repeat = dialog.getButton(AlertDialog.BUTTON_POSITIVE)
            repeat.isEnabled = false
            dialog.getButton(AlertDialog.BUTTON_NEGATIVE).requestFocus()
            dialog.setMessage(getString(R.string.speedtest_running))
            Thread {
                val result = runCatching { test.run() }.getOrNull()
                runOnUiThread {
                    if (speedTest !== test || !dialog.isShowing || isFinishing || isDestroyed) return@runOnUiThread
                    speedTest = null
                    dialog.setMessage(if (result == null) getString(R.string.speedtest_error) else
                        getString(R.string.speedtest_result, result.downloadMbps, result.uploadMbps, result.latencyMs))
                    repeat.isEnabled = true
                    repeat.requestFocus()
                }
            }.start()
        }
        dialog.setOnDismissListener {
            speedTest?.cancel()
            speedTest = null
        }
        dialog.show()
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener { start() }
        start()
    }

    private fun openLibrary(page: LibraryPage) {
        startActivity(Intent(this, PersonalLibraryActivity::class.java).putExtra("page", page.name))
    }

    private fun showSupport(title: Int, template: Int) {
        val id = prefs.value("client_id", "pref_client_code") ?: getString(R.string.account_unavailable)
        SupportContact.show(this, title, getString(template, id))
    }

    private fun showHelp() {
        val topics = listOf(
            R.string.help_remote to R.string.help_remote_text,
            R.string.help_favorites to R.string.help_favorites_text,
            R.string.help_downloads to R.string.help_downloads_text,
            R.string.help_catalog to R.string.help_catalog_text
        )
        val labels = topics.map { getString(it.first) } + getString(R.string.help_contact)
        AlertDialog.Builder(this)
            .setTitle(R.string.account_help)
            .setItems(labels.toTypedArray()) { _, index ->
                if (index == topics.size) showSupport(R.string.account_help, R.string.support_help_message)
                else {
                    val (title, answer) = topics[index]
                    AlertDialog.Builder(this).setTitle(title).setMessage(answer)
                        .setPositiveButton(android.R.string.ok) { _, _ -> showHelp() }.show()
                }
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    private fun confirmClearHistory() {
        AlertDialog.Builder(this)
            .setTitle(R.string.account_clear_history)
            .setMessage(R.string.account_clear_history_confirm)
            .setNegativeButton(android.R.string.cancel, null)
            .setPositiveButton(android.R.string.ok) { _, _ ->
                PersonalLibrary(this).clearHistory()
                ProgressManager.clearAll(this)
                Toast.makeText(this, R.string.account_history_cleared, Toast.LENGTH_SHORT).show()
            }
            .show()
    }

    private fun showConnection() {
        val unknown = getString(R.string.account_unavailable)
        val host = prefs.value("pref_host", "host") ?: unknown
        val user = prefs.value("pref_username", "username") ?: unknown
        val password = if (prefs.value("pref_password", "password") == null) unknown else "••••••••"
        AlertDialog.Builder(this)
            .setTitle(R.string.account_connection)
            .setMessage(getString(R.string.account_connection_details, host, user, password))
            .setPositiveButton(android.R.string.ok, null)
            .show()
    }

    private fun confirmClearProgress() {
        AlertDialog.Builder(this)
            .setTitle(R.string.account_clear_progress)
            .setMessage(R.string.account_clear_progress_confirm)
            .setNegativeButton(android.R.string.cancel, null)
            .setPositiveButton(android.R.string.ok) { _, _ ->
                ProgressManager.clearAll(this)
                Toast.makeText(this, R.string.account_progress_cleared, Toast.LENGTH_SHORT).show()
            }
            .show()
    }

    private fun confirmClearImages(button: Button) {
        AlertDialog.Builder(this)
            .setTitle(R.string.account_clear_images)
            .setMessage(R.string.account_clear_images_confirm)
            .setNegativeButton(android.R.string.cancel, null)
            .setPositiveButton(android.R.string.ok) { _, _ ->
                val glide = Glide.get(applicationContext)
                glide.clearMemory()
                button.isEnabled = false
                Thread {
                    val cleared = runCatching { glide.clearDiskCache() }.isSuccess
                    runOnUiThread {
                        if (!isFinishing && !isDestroyed) {
                            button.isEnabled = true
                            if (button.isShown) button.requestFocus()
                            Toast.makeText(this, if (cleared) R.string.account_images_cleared else R.string.account_images_error,
                                Toast.LENGTH_SHORT).show()
                        }
                    }
                }.start()
            }
            .show()
    }

    private fun confirmReactivation(signOut: Boolean = false) {
        AlertDialog.Builder(this)
            .setTitle(if (signOut) R.string.account_sign_out else R.string.account_reactivate)
            .setMessage(if (signOut) R.string.account_sign_out_confirm else R.string.account_reactivate_confirm)
            .setNegativeButton(android.R.string.cancel, null)
            .setPositiveButton(R.string.account_continue) { _, _ ->
                val editor = prefs.edit().putString("status", if (signOut) "signed_out" else "pending")
                if (signOut) {
                    ProgressManager.migrateExisting(this)
                    listOf("pref_host", "pref_username", "pref_password", "pref_client_code",
                        "host", "username", "password", SubscriptionValidity.PANEL_KEY,
                        SubscriptionValidity.PROVIDER_KEY, "m3u_url").forEach(editor::remove)
                }
                editor.apply()
                startActivity(Intent(this, ActivationActivity::class.java).apply {
                    flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK
                })
            }
            .show()
    }
}
