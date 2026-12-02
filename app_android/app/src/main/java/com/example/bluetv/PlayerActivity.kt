package com.example.bluetv

import android.app.AlertDialog
import android.app.Dialog
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.KeyEvent
import android.view.View
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import com.google.android.exoplayer2.*
import com.google.android.exoplayer2.ui.StyledPlayerView
import com.google.android.exoplayer2.ui.TrackSelectionDialogBuilder
import com.google.android.exoplayer2.source.DefaultMediaSourceFactory
import com.google.android.exoplayer2.upstream.DefaultHttpDataSource

class PlayerActivity : AppCompatActivity() {

    private var player: ExoPlayer? = null
    private lateinit var playerView: StyledPlayerView
    private lateinit var tvChannelName: TextView
    private lateinit var tvQuality: TextView
    private lateinit var tvPlayerEpg: TextView
    private lateinit var tvBuffering: LinearLayout
    private lateinit var layoutControls: View
    private lateinit var btnChannels: Button
    private lateinit var btnVideoQuality: Button
    private lateinit var btnVideoSize: Button
    private lateinit var btnRetry: Button

    private var libraryItem: LibraryItem? = null
    private var recordedKey: String? = null
    private val playbackPreferences by lazy { PlaybackPreferences(this) }

    private val isLive get() = intent.getBooleanExtra("live", false)
    private val usesLiveQueue get() = isLive && intent.getBooleanExtra("live_queue", false)
    private var currentStreamId = ""
    private var currentUrl = ""
    private var retryCount = 0
    private var qualityVariants = emptyList<Pair<String, String>>()
    private var qualityIndex = 0
    private val MAX_RETRIES = 5
    private val retryHandler = Handler(Looper.getMainLooper())
    private val resetRetriesAfterStablePlayback = Runnable { retryCount = 0 }
    private val bufferingTimeout = Runnable {
        if (isLive && player?.playbackState == Player.STATE_BUFFERING) retryPlayback()
    }
    private val controlsTimeout = 6500
    private var optionsPinned = false

    // SALVAMENTO DE PROGRESSO
    private val progressHandler = Handler(Looper.getMainLooper())
    private val SAVE_INTERVAL = 10000L // Salva a cada 10 segundos

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_player)

        val insets = WindowCompat.getInsetsController(window, window.decorView)
        insets.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        insets.hide(WindowInsetsCompat.Type.systemBars())
        bindViews()
        
        libraryItem = LibraryItem.fromIntent(intent)
        currentStreamId = intent.getStringExtra("stream_id") ?: ""
        val startPos    = intent.getLongExtra("start_pos", 0L)
        
        tvChannelName.text = intent.getStringExtra("channel_name").orEmpty()
        val epg = intent.getStringExtra("epg_title").orEmpty()
        tvPlayerEpg.text = if (epg.isEmpty()) "" else "Agora: $epg"
        if (usesLiveQueue) prepareLiveQualities(ChannelData.getCurrent())
        initPlayer()
        val initialUrl = qualityVariants.getOrNull(qualityIndex)?.second
            ?: intent.getStringExtra("stream_url").orEmpty()
        playUrl(initialUrl, startPos)

        playerView.showController()
        startProgressSaver()
    }

    private fun bindViews() {
        tvChannelName  = findViewById(R.id.tvChannelName)
        tvQuality      = findViewById(R.id.tvQuality)
        tvPlayerEpg    = findViewById(R.id.tvPlayerEpg)
        tvBuffering    = findViewById(R.id.tvBuffering)
        playerView     = findViewById(R.id.playerView)
        layoutControls = findViewById(R.id.layoutControls)
        btnChannels = findViewById(R.id.btnChannels)
        btnVideoQuality = findViewById(R.id.btnVideoQuality)
        btnVideoSize = findViewById(R.id.btnVideoSize)
        btnRetry = findViewById(R.id.btnRetry)

        btnChannels.visibility = if (usesLiveQueue && ChannelData.currentList.isNotEmpty()) View.VISIBLE else View.GONE
        btnChannels.setOnClickListener { showChannelList() }
        btnVideoQuality.setOnClickListener { showVideoQuality() }
        btnVideoSize.setOnClickListener { showScreenModes() }
        btnRetry.setOnClickListener {
            retryCount = 0
            btnRetry.visibility = View.GONE
            playerView.controllerShowTimeoutMs = if (optionsPinned) 0 else controlsTimeout
            player?.prepare()
            player?.play()
        }
        val horizontal = resources.getDimensionPixelSize(R.dimen.tv_safe_horizontal)
        val vertical = resources.getDimensionPixelSize(R.dimen.tv_safe_vertical)
        playerView.findViewById<View>(com.google.android.exoplayer2.ui.R.id.exo_controller)
            ?.setPadding(horizontal, vertical, horizontal, vertical)
        playerView.setShowRewindButton(!isLive)
        playerView.setShowFastForwardButton(!isLive)
        playerView.setControllerVisibilityListener(StyledPlayerView.ControllerVisibilityListener { visibility ->
            if (visibility != View.VISIBLE && layoutControls.hasFocus()) playerView.requestFocus()
            layoutControls.visibility = visibility
        })

        playbackPreferences.applyScreen(playerView)
    }

    private fun updateUi(ch: Channel) {
        tvChannelName.text = ch.name
        tvPlayerEpg.text = if (ch.epgTitle.isNotEmpty()) "Agora: ${ch.epgTitle}" else "Sem programação disponível"
    }

    private fun initPlayer() {
        val dataSourceFactory = DefaultHttpDataSource.Factory()
            .setAllowCrossProtocolRedirects(true)
            .setConnectTimeoutMs(15000)
            .setReadTimeoutMs(15000)

        player = ExoPlayer.Builder(this)
            .setMediaSourceFactory(DefaultMediaSourceFactory(dataSourceFactory))
            .setSeekBackIncrementMs(10_000)
            .setSeekForwardIncrementMs(30_000)
            .build()
            
        playerView.player = player
        player?.let { playbackPreferences.apply(it, playerView) }
        
        player?.addListener(object : Player.Listener {
            override fun onPlaybackStateChanged(state: Int) {
                when (state) {
                    Player.STATE_BUFFERING -> {
                        tvBuffering.visibility = View.VISIBLE
                        if (isLive) {
                            retryHandler.removeCallbacks(bufferingTimeout)
                            retryHandler.postDelayed(bufferingTimeout, 10_000L)
                        }
                    }
                    Player.STATE_READY -> {
                        retryHandler.removeCallbacks(bufferingTimeout)
                        tvBuffering.visibility = View.GONE
                        btnRetry.visibility = View.GONE
                        playerView.controllerShowTimeoutMs = if (optionsPinned) 0 else controlsTimeout
                        detectQuality()
                    }
                    Player.STATE_ENDED -> {
                        if (isLive) {
                            retryPlayback()
                        } else if (currentStreamId.isNotEmpty()) {
                            ProgressManager.clearProgress(this@PlayerActivity, currentStreamId)
                        }
                    }
                }
            }
            override fun onIsPlayingChanged(isPlaying: Boolean) {
                retryHandler.removeCallbacks(resetRetriesAfterStablePlayback)
                val item = libraryItem
                if (isPlaying && item != null && recordedKey != item.key) {
                    PersonalLibrary(this@PlayerActivity).record(item)
                    recordedKey = item.key
                }
                if (isPlaying && retryCount > 0) {
                    retryHandler.postDelayed(resetRetriesAfterStablePlayback, 15_000L)
                }
            }

            override fun onVideoSizeChanged(videoSize: com.google.android.exoplayer2.video.VideoSize) {
                detectQuality()
            }

            override fun onPlayerError(error: PlaybackException) {
                tvBuffering.visibility = View.VISIBLE
                retryPlayback()
            }
        })
    }

    private fun playUrl(url: String, startPos: Long = 0L) {
        retryHandler.removeCallbacksAndMessages(null)
        retryCount = 0
        btnRetry.visibility = View.GONE
        playerView.controllerShowTimeoutMs = if (optionsPinned) 0 else controlsTimeout
        if (url.isBlank()) {
            Toast.makeText(this, "Endereço da mídia indisponível", Toast.LENGTH_LONG).show()
            return
        }
        currentUrl = url
        qualityVariants.indexOfFirst { it.second == url }.takeIf { it >= 0 }?.let { qualityIndex = it }
        player?.setMediaItem(MediaItem.fromUri(url), startPos)
        player?.prepare()
        player?.play()
    }

    private fun startProgressSaver() {
        progressHandler.postDelayed(object : Runnable {
            override fun run() {
                saveCurrentProgress()
                progressHandler.postDelayed(this, SAVE_INTERVAL)
            }
        }, SAVE_INTERVAL)
    }

    private fun saveCurrentProgress() {
        if (!isLive && currentStreamId.isNotEmpty()) {
            val pos = player?.currentPosition ?: 0L
            val dur = player?.duration ?: 0L
            // Só salva se não estiver no finalzinho do filme
            if (pos > 10000 && (dur - pos) > 60000) { 
                ProgressManager.saveProgress(this, currentStreamId, pos)
            }
        }
    }

    private fun retryPlayback() {
        retryHandler.removeCallbacksAndMessages(null)
        if (isLive && qualityVariants.size > 1 && qualityIndex > 0) {
            qualityIndex--
            retryCount = 0
            playUrl(qualityVariants[qualityIndex].second)
            return
        }
        if (retryCount >= MAX_RETRIES) {
            tvBuffering.visibility = View.GONE
            btnRetry.visibility = View.VISIBLE
            playerView.controllerShowTimeoutMs = 0
            playerView.showController()
            btnRetry.requestFocus()
            Toast.makeText(this, "Não foi possível reproduzir.", Toast.LENGTH_LONG).show()
            return
        }
        retryCount++
        retryHandler.postDelayed({
            if (player?.playbackState == Player.STATE_ENDED) player?.seekToDefaultPosition()
            player?.prepare()
        }, 3000)

    }

    private fun switchChannel(ch: Channel) {
        currentStreamId = ch.id
        libraryItem = LibraryItem.fromChannel(ch, LibraryItem.Kind.LIVE)
        updateUi(ch)
        prepareLiveQualities(ch)
        tvQuality.visibility = View.GONE
        player?.let {
            it.trackSelectionParameters = it.trackSelectionParameters.buildUpon()
                .clearOverridesOfType(C.TRACK_TYPE_VIDEO).build()
        }
        playUrl(qualityVariants.getOrNull(qualityIndex)?.second ?: ch.url)
        playerView.showController()
    }

    private fun prepareLiveQualities(channel: Channel?) {
        qualityVariants = channel?.let(M3UParser::qualityVariantsLowToHigh).orEmpty()
        qualityIndex = channel?.let(M3UParser::preferredHdIndex) ?: 0
    }

    private fun detectQuality() {
        val h = player?.videoSize?.height ?: 0
        tvQuality.text = if (h > 0) "${h}p" else ""
        tvQuality.visibility = if (h > 0) View.VISIBLE else View.GONE
    }

    private fun showChannelList() {
        if (!usesLiveQueue) return
        val channels = ChannelData.currentList
        if (channels.isEmpty()) return
        val dialog = AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
            .setTitle("Canais desta categoria")
            .setSingleChoiceItems(channels.map { it.name }.toTypedArray(), ChannelData.currentIndex) { dialog, index ->
                ChannelData.currentIndex = index
                switchChannel(channels[index])
                dialog.dismiss()
            }
            .create()
        showPlayerDialog(dialog)
    }

    private fun showVideoQuality() {
        val channel = if (usesLiveQueue) ChannelData.getCurrent() else null
        val variants = channel?.let(M3UParser::qualityVariantsLowToHigh).orEmpty().asReversed()
        if (variants.size > 1) {
            val dialog = AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                .setTitle("Qualidade do canal")
                .setSingleChoiceItems(variants.map { it.first }.toTypedArray(), variants.indexOfFirst { it.second == currentUrl }) { dialog, index ->
                    val url = variants[index].second
                    if (url != currentUrl) playUrl(url)
                    dialog.dismiss()
                }
                .create()
            showPlayerDialog(dialog)
            return
        }
        val active = player ?: return
        val hasVideo = active.currentTracks.groups.any { it.type == C.TRACK_TYPE_VIDEO && it.isSupported }
        if (!hasVideo) {
            Toast.makeText(this, "Qualidade disponível após carregar o vídeo.", Toast.LENGTH_SHORT).show()
            return
        }
        val dialog = TrackSelectionDialogBuilder(this, "Qualidade de vídeo", active, C.TRACK_TYPE_VIDEO)
            .setTheme(android.R.style.Theme_DeviceDefault_Dialog_Alert)
            .setShowDisableOption(false)
            .build()
        showPlayerDialog(dialog)
    }

    private fun showScreenModes() {
        playbackPreferences.choose(PlaybackPreferences.Setting.SCREEN) { playbackPreferences.applyScreen(playerView) }
    }

    private fun showPlayerDialog(dialog: Dialog) {
        val timeout = playerView.controllerShowTimeoutMs
        playerView.controllerShowTimeoutMs = 0
        playerView.showController()
        dialog.setOnDismissListener {
            playerView.controllerShowTimeoutMs = if (optionsPinned || btnRetry.visibility == View.VISIBLE) 0 else
                timeout.takeIf { it > 0 } ?: controlsTimeout
            playerView.showController()
        }
        dialog.show()
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (event.action != KeyEvent.ACTION_DOWN) return super.dispatchKeyEvent(event)
        when (event.keyCode) {
            KeyEvent.KEYCODE_MENU, KeyEvent.KEYCODE_INFO -> {
                if (event.repeatCount == 0) {
                    optionsPinned = true
                    playerView.controllerShowTimeoutMs = 0
                    playerView.showController()
                    layoutControls.visibility = View.VISIBLE
                    val firstOption = if (btnChannels.visibility == View.VISIBLE) btnChannels else btnVideoQuality
                    firstOption.requestFocus()
                }
                return true
            }
            KeyEvent.KEYCODE_BACK -> if (optionsPinned) {
                optionsPinned = false
                playerView.controllerShowTimeoutMs = controlsTimeout
                playerView.hideController()
                return true
            }
            KeyEvent.KEYCODE_CHANNEL_UP, KeyEvent.KEYCODE_CHANNEL_DOWN -> if (isLive) {
                if (usesLiveQueue && event.repeatCount == 0) {
                    val channel = if (event.keyCode == KeyEvent.KEYCODE_CHANNEL_UP) ChannelData.getNext()
                        else ChannelData.getPrev()
                    channel?.let(::switchChannel)
                }
                return true
            }
        }
        return super.dispatchKeyEvent(event)
    }

    override fun onPause() {
        super.onPause()
        saveCurrentProgress()
        retryHandler.removeCallbacksAndMessages(null)
        player?.pause()
    }

    override fun onDestroy() {
        super.onDestroy()
        saveCurrentProgress()
        retryHandler.removeCallbacksAndMessages(null)
        progressHandler.removeCallbacksAndMessages(null)
        playerView.player = null
        player?.release()
    }
}
