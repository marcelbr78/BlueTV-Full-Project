package com.example.bluetv

import android.content.Context
import android.graphics.Color
import androidx.appcompat.app.AlertDialog
import com.google.android.exoplayer2.C
import com.google.android.exoplayer2.Player
import com.google.android.exoplayer2.ui.AspectRatioFrameLayout
import com.google.android.exoplayer2.ui.CaptionStyleCompat
import com.google.android.exoplayer2.ui.StyledPlayerView

internal class PlaybackPreferences(private val context: Context) {
    // Preserve the file and key used by the previous fullscreen player.
    private val preferences = context.getSharedPreferences("PlayerActivity", Context.MODE_PRIVATE)

    enum class Setting(val key: String, val title: Int, val options: List<Pair<String, Int>>) {
        SCREEN("resize_mode", R.string.account_playback, listOf(
            AspectRatioFrameLayout.RESIZE_MODE_FIT.toString() to R.string.screen_original,
            AspectRatioFrameLayout.RESIZE_MODE_ZOOM.toString() to R.string.screen_zoom,
            AspectRatioFrameLayout.RESIZE_MODE_FILL.toString() to R.string.screen_fill,
            "4:3" to R.string.screen_4_3, "16:9" to R.string.screen_16_9
        )),
        AUDIO("audio_language", R.string.account_audio, listOf(
            "auto" to R.string.account_automatic, "pt" to R.string.language_pt,
            "en" to R.string.language_en, "es" to R.string.language_es
        )),
        SUBTITLES("subtitle_language", R.string.account_subtitles, listOf(
            "auto" to R.string.account_automatic, "off" to R.string.account_off,
            "pt" to R.string.language_pt, "en" to R.string.language_en, "es" to R.string.language_es
        )),
        SIZE("caption_size", R.string.account_caption_size, listOf(
            "normal" to R.string.account_normal, "small" to R.string.account_small, "large" to R.string.account_large
        )),
        COLOR("caption_color", R.string.account_caption_color, listOf(
            "white" to R.string.account_white, "yellow" to R.string.account_yellow, "black" to R.string.account_black
        ))
    }

    private fun selected(setting: Setting): Pair<String, Int> {
        val value = preferences.all[setting.key]?.toString()
        return setting.options.firstOrNull { it.first == value } ?: setting.options.first()
    }

    fun summary(setting: Setting): String =
        context.getString(R.string.account_setting_summary, context.getString(setting.title), context.getString(selected(setting).second))

    fun choose(setting: Setting, onSelected: () -> Unit) {
        AlertDialog.Builder(context)
            .setTitle(setting.title)
            .setSingleChoiceItems(
                setting.options.map { context.getString(it.second) }.toTypedArray(),
                setting.options.indexOf(selected(setting))
            ) { dialog, index ->
                val value = setting.options[index].first
                val editor = preferences.edit()
                val resizeMode = value.toIntOrNull()
                if (setting == Setting.SCREEN && resizeMode != null) editor.putInt(setting.key, resizeMode)
                else editor.putString(setting.key, value)
                editor.apply()
                dialog.dismiss()
                onSelected()
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    fun applyScreen(view: StyledPlayerView) {
        val mode = selected(Setting.SCREEN).first
        view.resizeMode = mode.toIntOrNull() ?: AspectRatioFrameLayout.RESIZE_MODE_FIT
        (view as? BlueTvPlayerView)?.fixedAspectRatio = when (mode) {
            "4:3" -> 4f / 3
            "16:9" -> 16f / 9
            else -> null
        }
    }

    fun apply(player: Player, view: StyledPlayerView) {
        applyScreen(view)
        val audio = selected(Setting.AUDIO).first
        val subtitles = selected(Setting.SUBTITLES).first
        player.trackSelectionParameters = player.trackSelectionParameters.buildUpon()
            .setPreferredAudioLanguage(audio.takeUnless { it == "auto" })
            .setPreferredTextLanguage(subtitles.takeUnless { it == "auto" || it == "off" })
            .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, subtitles == "off")
            .build()

        val (text, background) = when (selected(Setting.COLOR).first) {
            "yellow" -> Color.YELLOW to Color.BLACK
            "black" -> Color.BLACK to Color.WHITE
            else -> Color.WHITE to Color.BLACK
        }
        view.subtitleView?.setApplyEmbeddedStyles(false)
        view.subtitleView?.setStyle(CaptionStyleCompat(
            text, background, Color.TRANSPARENT, CaptionStyleCompat.EDGE_TYPE_NONE, Color.BLACK, null
        ))
        view.subtitleView?.setFractionalTextSize(when (selected(Setting.SIZE).first) {
            "small" -> 0.042f
            "large" -> 0.072f
            else -> 0.0533f
        })
    }
}
