package com.example.bluetv

import android.content.Context
import android.text.InputFilter
import android.text.InputType
import android.util.Base64
import android.view.WindowManager
import android.widget.EditText
import androidx.appcompat.app.AlertDialog
import java.security.MessageDigest
import java.security.SecureRandom
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec

internal class ParentalControls(private val context: Context) {
    private val prefs = context.getSharedPreferences("bluetv_parental", Context.MODE_PRIVATE)
    val enabled: Boolean get() = prefs.contains("pin")

    fun showSettings(onChanged: () -> Unit) {
        if (!enabled) {
            setPin(onChanged)
            return
        }
        AlertDialog.Builder(context)
            .setTitle(R.string.account_parental)
            .setItems(arrayOf(context.getString(R.string.parental_change), context.getString(R.string.parental_disable))) { _, index ->
                promptPin(R.string.parental_current) { pin ->
                    if (!matches(pin)) return@promptPin R.string.parental_wrong_pin
                    if (index == 0) setPin(onChanged) else {
                        prefs.edit().remove("pin").remove("salt").apply()
                        onChanged()
                    }
                    null
                }
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    private fun setPin(onChanged: () -> Unit) {
        promptPin(R.string.parental_new) { chosen ->
            promptPin(R.string.parental_confirm) { confirmed ->
                if (confirmed != chosen) return@promptPin R.string.parental_not_equal
                val salt = ByteArray(16).also(SecureRandom()::nextBytes)
                prefs.edit()
                    .putString("salt", Base64.encodeToString(salt, Base64.NO_WRAP))
                    .putString("pin", Base64.encodeToString(derive(confirmed, salt), Base64.NO_WRAP))
                    .apply()
                onChanged()
                null
            }
            null
        }
    }

    private fun matches(pin: String): Boolean = runCatching {
        val salt = Base64.decode(prefs.getString("salt", null), Base64.NO_WRAP)
        val hash = Base64.decode(prefs.getString("pin", null), Base64.NO_WRAP)
        MessageDigest.isEqual(derive(pin, salt), hash)
    }.getOrDefault(false)

    private fun derive(pin: String, salt: ByteArray): ByteArray {
        val spec = PBEKeySpec(pin.toCharArray(), salt, 60_000, 256)
        return try {
            SecretKeyFactory.getInstance("PBKDF2WithHmacSHA1").generateSecret(spec).encoded
        } finally {
            spec.clearPassword()
        }
    }

    private fun promptPin(title: Int, submit: (String) -> Int?) {
        val input = EditText(context).apply {
            inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_VARIATION_PASSWORD
            filters = arrayOf(InputFilter.LengthFilter(6))
            setHint(R.string.parental_pin_hint)
        }
        val dialog = AlertDialog.Builder(context)
            .setTitle(title)
            .setView(input)
            .setNegativeButton(android.R.string.cancel, null)
            .setPositiveButton(android.R.string.ok, null)
            .create()
        dialog.setOnShowListener {
            input.requestFocus()
            dialog.window?.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_VISIBLE)
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                val value = input.text.toString()
                val error = if (value.length in 4..6 && value.all { it in '0'..'9' }) {
                    submit(value)
                } else R.string.parental_pin_hint
                if (error == null) dialog.dismiss() else input.error = context.getString(error)
            }
        }
        dialog.show()
    }
}
