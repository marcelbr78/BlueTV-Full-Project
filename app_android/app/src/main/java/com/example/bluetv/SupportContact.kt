package com.example.bluetv

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Color
import android.net.Uri
import android.widget.ImageView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import com.google.zxing.BarcodeFormat
import com.google.zxing.qrcode.QRCodeWriter

internal object SupportContact {
    private const val WHATSAPP_NUMBER = "5547997193147"

    fun link(message: String): Uri = Uri.Builder().scheme("https").authority("wa.me")
        .appendPath(WHATSAPP_NUMBER).appendQueryParameter("text", message).build()

    fun open(context: Context, link: Uri) {
        try {
            context.startActivity(Intent(Intent.ACTION_VIEW, link))
        } catch (_: ActivityNotFoundException) {
            Toast.makeText(context, R.string.support_scan, Toast.LENGTH_LONG).show()
        }
    }

    fun qr(link: Uri, side: Int): Bitmap {
        val matrix = QRCodeWriter().encode(link.toString(), BarcodeFormat.QR_CODE, side, side)
        val pixels = IntArray(side * side) { i -> if (matrix[i % side, i / side]) Color.BLACK else Color.WHITE }
        return Bitmap.createBitmap(pixels, side, side, Bitmap.Config.ARGB_8888)
    }

    fun show(context: Context, title: Int, message: String) {
        val link = link(message)
        val scan = ImageView(context).apply {
            val padding = (18 * resources.displayMetrics.density).toInt()
            setPadding(padding, padding, padding, padding)
            adjustViewBounds = true
            maxHeight = (200 * resources.displayMetrics.density).toInt()
            scaleType = ImageView.ScaleType.FIT_CENTER
            contentDescription = context.getString(R.string.support_scan)
            setImageBitmap(qr(link, 320))
        }
        AlertDialog.Builder(context)
            .setTitle(title)
            .setMessage(R.string.support_scan)
            .setView(scan)
            .setPositiveButton(R.string.support_whatsapp) { _, _ -> open(context, link) }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }
}
