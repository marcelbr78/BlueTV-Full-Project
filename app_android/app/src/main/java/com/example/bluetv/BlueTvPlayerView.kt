package com.example.bluetv

import android.content.Context
import android.util.AttributeSet
import com.google.android.exoplayer2.ui.AspectRatioFrameLayout
import com.google.android.exoplayer2.ui.StyledPlayerView

class BlueTvPlayerView(context: Context, attrs: AttributeSet?) : StyledPlayerView(context, attrs) {
    private var sourceAspectRatio = 0f

    var fixedAspectRatio: Float? = null
        set(value) {
            field = value
            findViewById<AspectRatioFrameLayout>(com.google.android.exoplayer2.ui.R.id.exo_content_frame)
                ?.setAspectRatio(value ?: sourceAspectRatio)
        }

    override fun onContentAspectRatioChanged(contentFrame: AspectRatioFrameLayout?, aspectRatio: Float) {
        sourceAspectRatio = aspectRatio
        super.onContentAspectRatioChanged(contentFrame, fixedAspectRatio ?: aspectRatio)
    }
}
