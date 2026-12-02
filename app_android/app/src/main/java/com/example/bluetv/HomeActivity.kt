package com.example.bluetv

import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import android.view.KeyEvent
import android.view.View
import android.util.JsonReader
import android.util.JsonToken
import android.widget.Button
import android.widget.LinearLayout
import android.widget.Toast
import com.bumptech.glide.Glide
import com.bumptech.glide.request.target.Target
import com.example.bluetv.databinding.ItemBrowseTileBinding
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.constraintlayout.widget.ConstraintSet
import androidx.core.view.doOnNextLayout
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.example.bluetv.databinding.ActivityHomeBinding
import com.google.android.exoplayer2.ExoPlayer
import com.google.android.exoplayer2.MediaItem
import com.google.android.exoplayer2.PlaybackException
import com.google.android.exoplayer2.Player
import com.google.android.exoplayer2.source.DefaultMediaSourceFactory
import com.google.android.exoplayer2.upstream.DefaultHttpDataSource
import okhttp3.*
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.io.Reader
import java.io.Writer
import java.text.SimpleDateFormat
import java.text.Normalizer
import java.util.Date
import java.util.Calendar
import java.util.TimeZone
import java.util.Locale
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

class HomeActivity : AppCompatActivity() {

    private lateinit var binding: ActivityHomeBinding

    private val BACKEND_URL  = BuildConfig.BACKEND_URL
    private val API_KEY      = BuildConfig.APP_API_KEY
    private val PREFS_NAME   = "bluetv_prefs"

    private val client = OkHttpClient.Builder()
        .connectTimeout(30, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .build()

    private val tabs = listOf("LIVE", "FILMES", "SÉRIES", "KIDS", "ANIME", "MATCH")
    private val sectionButtons by lazy(LazyThreadSafetyMode.NONE) {
        listOf(binding.tabLive, binding.tabMovies, binding.tabSeries, binding.tabKids, binding.tabAnime, binding.tabGames)
    }
    private var currentTab = 0
    private val loadFocusedSection = Runnable { startInitialLoad() }
    private var credentialsReady = false
    private var vodStarted = false
    private val afterCredentials = mutableListOf<() -> Unit>()
    private val vodCache by lazy { VodCache(applicationContext) }
    private val categoryRequests = mutableMapOf<VodCache.Key, MutableList<(Map<String, String>?) -> Unit>>()
    private val artworkRequests = mutableMapOf<VodCache.Key, MutableList<(String?) -> Unit>>()
    private val titleRequests = mutableMapOf<VodCache.Key, MutableList<(List<Channel>?) -> Unit>>()
    private val vodCalls = mutableSetOf<Call>()
    private var vodRestore: Bundle? = null
    private var gridRestore: Bundle? = null
    private var openedVodTitle: String? = null
    private val preloadedCovers = mutableListOf<Target<File>>()
    private var lastPrefetchPosition = RecyclerView.NO_POSITION
    private var catalogGeneration = 0
    private var browseCatalogCall: Call? = null
    private var enterVodCategoriesOnLoad = false
    private var previewPlayer: ExoPlayer? = null
    private var previewChannel: Channel? = null
    private var previewChannels = emptyList<Channel>()
    private val guideHandler = Handler(Looper.getMainLooper())
    private var guideCall: Call? = null
    private val refreshGuide = Runnable { loadPreviewGuide() }
    private var exitRequestedAt = -1L
    private var exitHint: Toast? = null
    private var homeResumed = false
    private val playbackPreferences by lazy { PlaybackPreferences(this) }
    private val parental by lazy { ParentalControls(this) }
    private var parentalEnabled = false
    private val accountLauncher = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        if (it.resultCode == RESULT_OK) {
            vodCache.invalidate(CatalogAccess(this).namespace)
            refreshCatalog(preserveVod = true)
        } else refreshFavoriteStars?.invoke()
    }
    private val themedTabs = mapOf(
        "KIDS" to Regex("""(?i)(?<![\p{L}\p{N}])(?:kids?|infanti[ls]|infantis|infantojuvenil|crianças?|children|desenhos?)(?![\p{L}\p{N}])"""),
        "ANIME" to Regex("""(?i)(?<![\p{L}\p{N}])anim[eê]s?(?![\p{L}\p{N}])""")
    )

    private data class ThemedCategory(val tab: String, val id: String, val name: String)
    private data class SearchScope(
        val tab: String,
        val category: String,
        val categoryId: String?,
        val excludeAdult: Boolean,
        val categories: Map<String, String>,
        val allowedCategoryIds: Set<String>? = null
    )

    private val searchableTabs = setOf("FILMES", "SÉRIES", "KIDS", "ANIME")
    private var activeSearchScope: SearchScope? = null
    private var themedSearchScopes = emptyList<SearchScope>()
    private var catalogBrowser: CatalogBrowser? = null
    private val catalogDetailLauncher = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        catalogBrowser?.restoreResultFocus()
    }
    private val vodDetailLauncher = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        val title = openedVodTitle
        openedVodTitle = null
        if (title != null && isVodTab && canReturnToSection && !binding.rvContentList.hasFocus()) {
            val adapter = binding.rvContentList.adapter as? ChannelAdapter
            val index = adapter?.channels?.indexOfFirst { it.id == title } ?: -1
            if (index >= 0) focusListItem(binding.rvContentList, index)
        }
    }
    private val adultCategory = Regex(
        """(?i)(?<![\p{L}\p{N}])(?:adult[oa]?s?|xxx|18\s*\+|\+\s*18)(?![\p{L}\p{N}])"""
    )

    private val categoriesMap = mutableMapOf<String, Map<String, String>>()
    private var refreshFavoriteStars: (() -> Unit)? = null
    
    private var selectedCategory: String? = null

    private var host       = ""
    private var username   = ""
    private var password   = ""
    private var clientId   = ""

    private data class ArtworkSource(val tab: String, val id: String)
    private data class VodCategory(val id: String?, val name: String)
    private data class BrowseTile(
        val label: String,
        val artwork: ArtworkSource? = null,
        val poster: String? = null,
        val opensList: Boolean = true,
        val vodCategory: VodCategory? = null,
        val open: () -> Unit
    )

    private val tileArtwork = mutableMapOf<ArtworkSource, String>()
    private val artworkCalls = mutableListOf<Call>()
    private val artworkClient by lazy {
        client.newBuilder().dispatcher(Dispatcher().apply { maxRequestsPerHost = 2 }).build()
    }
    private data class TileBounds(val x: Int, val y: Int, val width: Int, val height: Int)

    private var browseTiles = emptyList<BrowseTile>()
    private var showingTiles = false
    private var openedTile = 0
    private val isVodTab: Boolean
        get() = tabs[currentTab] == "FILMES" || tabs[currentTab] == "SÉRIES"
    private enum class MatchSection(val title: Int) {
        GUIDE(R.string.matches_guide), ALL(R.string.matches_all),
        CALENDAR(R.string.matches_calendar), STANDINGS(R.string.matches_standings),
        CHANNELS(R.string.matches_configured_channels), SPORTS(R.string.matches_sports_channels)
    }

    private val brasilia = TimeZone.getTimeZone("America/Sao_Paulo")
    private var matchSection = MatchSection.GUIDE
    private data class StandingCompetition(val name: String, val group: String, val hasStandings: Boolean)
    private var standingCompetitions = emptyList<StandingCompetition>()
    private var selectedStandingCompetition = "Brasileirão Série A"
    private var canReturnToSection = false
    private val homeBack = object : OnBackPressedCallback(true) {
        override fun handleOnBackPressed() {
            if (canReturnToSection) {
                returnToSection()
                return
            }
            val now = SystemClock.elapsedRealtime()
            if (exitRequestedAt >= 0 && now - exitRequestedAt <= 3_000) {
                resetExitConfirmation()
                finish()
            } else {
                resetExitConfirmation()
                exitRequestedAt = now
                exitHint = Toast.makeText(this@HomeActivity, R.string.home_exit_hint, Toast.LENGTH_SHORT)
                    .also(Toast::show)
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityHomeBinding.inflate(layoutInflater)
        setContentView(binding.root)

        parentalEnabled = parental.enabled
        updateTime()

        try {
            val prefs = getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            host      = fixHost(prefs.getString("pref_host", "") ?: "")
            username  = prefs.getString("pref_username", "") ?: ""
            password  = prefs.getString("pref_password", "") ?: ""
            clientId  = prefs.getString("pref_client_code", "") ?: ""
            val cachedAccount = CatalogAccess(this).namespace
            val cachedPassword = password
            vodRestore = savedInstanceState?.getBundle("vod")?.takeIf { it.getString("account") == cachedAccount }
            vodRestore?.let { currentTab = it.getInt("tab") }
            setupHome()
            showValidity(prefs)
            
            if (clientId.isNotEmpty()) {
                if (isVodTab) startInitialLoad()
                sendHeartbeat(clientId)
                fetchFreshCredentials(clientId) {
                    if (!isDestroyed && !isFinishing) {
                        credentialsReady = true
                        val accountChanged = cachedAccount != CatalogAccess(this).namespace
                        if (accountChanged || cachedPassword != password) {
                            afterCredentials.clear()
                            if (!accountChanged) vodCache.invalidate(cachedAccount)
                            refreshCatalog(preserveVod = !accountChanged)
                        } else {
                            val waiting = afterCredentials.toList()
                            afterCredentials.clear()
                            waiting.forEach { it() }
                            if (!isVodTab || !vodStarted) startInitialLoad()
                        }
                        loadProviderExpiry(prefs)
                    }
                }
            } else {
                startActivity(Intent(this, ActivationActivity::class.java))
                finish()
            }

        } catch (e: Throwable) {
            Log.e("BlueTV", "Error onCreate", e)
        }
    }

    private fun fetchFreshCredentials(clientId: String, onDone: () -> Unit) {
        val req = Request.Builder()
            .url("$BACKEND_URL/app/status/bluetv/$clientId")
            .addHeader("x-api-key", API_KEY)
            .build()

        client.newCall(req).enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) {
                runOnUiThread { onDone() }
            }

            override fun onResponse(call: Call, response: Response) {
                val credentials = response.use {
                    if (!it.isSuccessful) null else runCatching {
                        JSONObject(it.body?.string().orEmpty())
                            .takeIf { root -> root.optString("status") == "ok" }
                            ?.optJSONObject("xtream")
                    }.getOrNull()
                }
                runOnUiThread {
                    if (isFinishing || isDestroyed) return@runOnUiThread
                    val prefs = getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                    if (prefs.getString("status", "") == "signed_out") return@runOnUiThread
                    if (credentials != null) {
                        val previousHost = host
                        val previousUser = username
                        host = fixHost(credentials.optString("host"))
                        username = credentials.optString("username")
                        password = credentials.optString("password")
                        val editor = prefs.edit()
                            .putString("pref_host", host)
                            .putString("pref_username", username)
                            .putString("pref_password", password)
                            .putString(SubscriptionValidity.PANEL_KEY, credentials.optString("validade"))
                        if (previousHost != host || previousUser != username) {
                            editor.remove(SubscriptionValidity.PROVIDER_KEY)
                        }
                        editor.apply()
                        showValidity(prefs)
                    }
                    onDone()
                }
            }
        })
    }

    private fun playerApiUrl(): HttpUrl? = "$host/player_api.php".toHttpUrlOrNull()?.newBuilder()
        ?.addQueryParameter("username", username)
        ?.addQueryParameter("password", password)
        ?.build()

    private fun showValidity(prefs: SharedPreferences) {
        val date = SubscriptionValidity.display(prefs)
        binding.tvValidadeInfo.text = if (date == null) getString(R.string.home_validity_unknown)
            else getString(R.string.home_validity, date)
    }

    private fun loadProviderExpiry(prefs: SharedPreferences) {
        if (SubscriptionValidity.panel(prefs) != null || host.isBlank() || username.isBlank()) return
        val url = playerApiUrl() ?: return
        fetchRaw(url.toString()) { body ->
            val user = body?.let { runCatching { JSONObject(it).optJSONObject("user_info") }.getOrNull() }
            if (user == null || !user.has("exp_date")) return@fetchRaw
            runOnUiThread {
                if (isDestroyed || isFinishing || playerApiUrl() != url ||
                    prefs.getString("status", "") == "signed_out") return@runOnUiThread
                prefs.edit().putString(SubscriptionValidity.PROVIDER_KEY,
                    SubscriptionValidity.format(user.optString("exp_date"))).apply()
                showValidity(prefs)
            }
        }
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (event.action == KeyEvent.ACTION_DOWN && event.keyCode != KeyEvent.KEYCODE_BACK) {
            resetExitConfirmation()
            if (navigateVodTitles(event.keyCode)) return true
        }
        return super.dispatchKeyEvent(event)
    }

    private fun navigateVodTitles(keyCode: Int): Boolean {
        if (keyCode != KeyEvent.KEYCODE_DPAD_UP && keyCode != KeyEvent.KEYCODE_DPAD_DOWN) return false
        val list = binding.rvContentList
        if (!isVodTab || !canReturnToSection || !list.hasFocus()) return false
        val focused = currentFocus ?: return false
        val position = list.findContainingViewHolder(focused)?.bindingAdapterPosition ?: return false
        if (position == RecyclerView.NO_POSITION) return false
        val columns = (list.layoutManager as? GridLayoutManager)?.spanCount ?: return false
        val last = (list.adapter?.itemCount ?: 0) - 1
        if (keyCode == KeyEvent.KEYCODE_DPAD_UP) {
            if (position < columns) activeSectionButton().requestFocus()
            else focusListItem(list, position - columns)
        } else if (position / columns < last / columns) {
            focusListItem(list, (position + columns).coerceAtMost(last))
        }
        return true
    }

    private fun resetExitConfirmation() {
        exitHint?.cancel()
        exitHint = null
        exitRequestedAt = -1L
    }

    private fun setupHome() {
        binding.rvContentList.addOnScrollListener(object : RecyclerView.OnScrollListener() {
            override fun onScrolled(recyclerView: RecyclerView, dx: Int, dy: Int) = prefetchVodCovers()
        })
        binding.btnConfig.setOnClickListener {
            accountLauncher.launch(Intent(this, SettingsActivity::class.java))
        }
        binding.btnCatalogSearch.setOnClickListener { showCatalogBrowser(filtersEntry = false) }
        binding.btnCatalogFilters.setOnClickListener { showCatalogBrowser(filtersEntry = true) }
        binding.btnLiveCategories.setOnClickListener {
            val groups = categoryNames(categoriesMap["LIVE"].orEmpty())
            androidx.appcompat.app.AlertDialog.Builder(this)
                .setTitle(R.string.live_categories)
                .setSingleChoiceItems(groups.toTypedArray(), groups.indexOf(selectedCategory)) { dialog, index ->
                    selectedCategory = groups[index]
                    loadContentForCategory("LIVE", groups[index])
                    dialog.dismiss()
                }
                .show()
        }
        binding.btnFullscreen.setOnClickListener {
            previewChannel?.let { playChannel(it, previewChannels) }
        }
        onBackPressedDispatcher.addCallback(this, homeBack)
        binding.btnBrowseBack.setOnClickListener { returnToSection() }
        binding.btnSportsFallback.setOnClickListener { openMatchSection(MatchSection.SPORTS) }
        matchMenu().forEach { (button, section) ->
            button.setOnClickListener { openMatchSection(section) }
        }
        setupSectionNavigation()
        updateHomeLayout()
    }

    private fun updateHomeLayout() {
        updateSectionNavigation()
        val live = tabs[currentTab] == "LIVE"
        val match = tabs[currentTab] == "MATCH"
        val sidebar = canReturnToSection && isVodTab
        binding.rvSidebar.visibility = if (sidebar) View.VISIBLE else View.GONE
        binding.rvContentList.visibility = if (showingTiles) View.GONE else View.VISIBLE
        binding.browseTiles.visibility = if (showingTiles) View.VISIBLE else View.GONE
        binding.btnBrowseBack.visibility = if (canReturnToSection) View.VISIBLE else View.GONE
        binding.liveListHeader.visibility = if (live) View.VISIBLE else View.GONE
        binding.livePreview.visibility = if (live) View.VISIBLE else View.GONE
        binding.matchNav.visibility = if (match) View.VISIBLE else View.GONE
        binding.matchHeader.visibility = if (match) View.VISIBLE else View.GONE
        binding.btnBrowseBack.setText(if (match) R.string.matches_guide else R.string.live_categories)

        val constraints = ConstraintSet()
        constraints.clone(binding.layoutMain)
        constraints.connect(R.id.rvContentList, ConstraintSet.START,
            when {
                match -> R.id.matchNav
                sidebar -> R.id.rvSidebar
                else -> ConstraintSet.PARENT_ID
            },
            if (sidebar || match) ConstraintSet.END else ConstraintSet.START,
            if (sidebar || match) binding.rvSidebar.paddingLeft else 0)
        constraints.connect(R.id.rvContentList, ConstraintSet.END,
            if (live) R.id.livePreview else ConstraintSet.PARENT_ID,
            if (live) ConstraintSet.START else ConstraintSet.END, if (live) binding.rvSidebar.paddingLeft else 0)
        constraints.connect(R.id.rvContentList, ConstraintSet.TOP,
            when {
                live -> R.id.liveListHeader
                match -> R.id.matchHeader
                else -> ConstraintSet.PARENT_ID
            },
            if (live || match) ConstraintSet.BOTTOM else ConstraintSet.TOP,
            if (match) binding.rvContentList.paddingTop else 0)
        constraints.applyTo(binding.layoutMain)
    }

    private fun showPreview(channel: Channel?) {
        releasePreview()
        previewChannel = channel
        binding.tvPreviewChannel.text = channel?.name.orEmpty()
        binding.previewDetails.visibility = if (channel == null) View.GONE else View.VISIBLE
        showPreviewGuide(channel)
        binding.btnFullscreen.isEnabled = channel != null
        binding.tvPreviewStatus.setText(R.string.live_select_channel)
        binding.tvPreviewStatus.visibility = if (channel == null) View.VISIBLE else View.GONE
        startPreview()
    }

    private fun startPreview() {
        if (!homeResumed || catalogBrowser != null || previewPlayer != null || tabs[currentTab] != "LIVE") return
        val channel = previewChannel ?: return
        loadPreviewGuide()

        val httpFactory = DefaultHttpDataSource.Factory()
            .setAllowCrossProtocolRedirects(true)
            .setConnectTimeoutMs(15_000)
            .setReadTimeoutMs(15_000)
        val player = ExoPlayer.Builder(this)
            .setMediaSourceFactory(DefaultMediaSourceFactory(httpFactory))
            .build()
        previewPlayer = player
        binding.previewPlayer.player = player
        playbackPreferences.apply(player, binding.previewPlayer)
        binding.tvPreviewStatus.setText(R.string.live_preview_loading)
        binding.tvPreviewStatus.visibility = View.VISIBLE
        player.addListener(object : Player.Listener {
            override fun onRenderedFirstFrame() {
                binding.tvPreviewStatus.visibility = View.GONE
            }

            override fun onPlayerError(error: PlaybackException) {
                binding.tvPreviewStatus.setText(R.string.live_preview_error)
                binding.tvPreviewStatus.visibility = View.VISIBLE
            }
        })
        player.setMediaItem(MediaItem.fromUri(channel.url))
        player.prepare()
        player.play()
    }

    private fun releasePreview() {
        guideCall?.cancel()
        guideCall = null
        guideHandler.removeCallbacks(refreshGuide)
        binding.previewPlayer.player = null
        previewPlayer?.release()
        previewPlayer = null
    }

    private fun showPreviewGuide(channel: Channel?, next: String? = null) {
        val current = channel?.epgTitle.orEmpty()
        val nextTitle = (next ?: channel?.epgNextTitle).orEmpty().takeUnless { it.isBlank() || it == current }
        binding.tvPreviewEpg.text = when {
            current.isNotBlank() -> getString(R.string.live_epg_now, current)
            nextTitle != null -> getString(R.string.live_epg_no_current)
            else -> getString(R.string.live_no_epg)
        }
        binding.tvPreviewNextEpg.visibility = if (nextTitle == null) View.GONE else View.VISIBLE
        binding.tvPreviewNextEpg.text = nextTitle?.let { getString(R.string.live_epg_next, it) }.orEmpty()
    }

    private fun loadPreviewGuide() {
        val channel = previewChannel ?: return
        val url = playerApiUrl()?.newBuilder()
            ?.addQueryParameter("action", "get_short_epg")
            ?.addQueryParameter("stream_id", channel.streamId.ifBlank { channel.id })
            ?.addQueryParameter("limit", "6")
            ?.build() ?: return
        val call = client.newCall(Request.Builder().url(url).build())
        guideCall = call
        call.enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) = update(null)

            override fun onResponse(call: Call, response: Response) {
                val guide = response.use {
                    if (it.isSuccessful) runCatching {
                        LiveProgrammeGuide.read(it.body?.string(), System.currentTimeMillis() / 1_000)
                    }.getOrNull() else null
                }
                update(guide)
            }

            private fun update(guide: LiveProgrammeGuide?) = runOnUiThread {
                if (guideCall !== call || !homeResumed || isDestroyed || isFinishing) return@runOnUiThread
                guideCall = null
                val now = System.currentTimeMillis() / 1_000
                val programme = guide?.current ?: previewProgrammeFallback(channel, now)
                channel.epgTitle = programme?.title.orEmpty()
                channel.epgStart = programme?.start ?: 0
                channel.epgEnd = programme?.end ?: 0
                showPreviewGuide(channel, guide?.next?.title)
                val adapter = binding.rvContentList.adapter as? ChannelAdapter
                val index = adapter?.channels?.indexOfFirst { it.id == channel.id } ?: -1
                if (index >= 0) adapter?.notifyItemChanged(index)
                val boundary = listOfNotNull(programme?.end, guide?.next?.start).filter { it > now }.minOrNull()
                val delay = boundary?.let { ((it - now) * 1_000 + 1_000).coerceIn(5_000, 120_000) } ?: 120_000L
                guideHandler.postDelayed(refreshGuide, delay)
            }
        })
    }

    private fun previewProgrammeFallback(channel: Channel, now: Long): LiveProgramme? =
        channel.epgTitle.takeIf { it.isNotBlank() && (channel.epgEnd == 0L || channel.epgEnd > now) }
            ?.let { LiveProgramme(it, channel.epgStart, channel.epgEnd) }

    override fun onResume() {
        super.onResume()
        BlueTvAppUpdater(this).checkForUpdate()
        BlueTvAppUpdater(this).resumePendingInstallation()
        homeResumed = true
        if (parentalEnabled != parental.enabled) {
            parentalEnabled = parental.enabled
            refreshCatalog()
        }
        startPreview()
        refreshFavoriteStars?.invoke()
        revalidateVisibleVod()
        prefetchVodCovers()
    }

    override fun onDestroy() {
        binding.root.removeCallbacks(loadFocusedSection)
        browseCatalogCall?.cancel()
        vodCalls.forEach(Call::cancel)
        afterCredentials.clear()
        clearVodPreloads()
        catalogBrowser?.dismiss()
        clearBrowseArtwork()
        super.onDestroy()
    }

    override fun onPause() {
        resetExitConfirmation()
        homeResumed = false
        releasePreview()
        clearVodPreloads()
        super.onPause()
    }

    private fun refreshCatalog(preserveVod: Boolean = false) {
        vodRestore = if (preserveVod) captureVodState() else null
        gridRestore = null
        vodStarted = false
        openedVodTitle = null
        catalogBrowser?.dismiss()
        catalogGeneration++
        browseCatalogCall?.cancel()
        clearVodPreloads()
        enterVodCategoriesOnLoad = false
        clearBrowseArtwork()
        tileArtwork.clear()
        categoriesMap.clear()
        selectedCategory = "Todos"
        previewChannels = emptyList()
        activeSearchScope = null
        themedSearchScopes = emptyList()
        showPreview(null)
        browseTiles = emptyList()
        showingTiles = false
        canReturnToSection = false
        binding.btnSportsFallback.visibility = View.GONE
        binding.rvSidebar.adapter = null
        binding.rvContentList.adapter = null
        updateHomeLayout()
        startInitialLoad()
    }

    private fun startInitialLoad() {
        binding.root.removeCallbacks(loadFocusedSection)
        if (!credentialsReady && (!isVodTab || host.isBlank() || username.isBlank())) {
            showLoading(true)
            return
        }
        showLoading(false)
        if (host.isEmpty() || username.isEmpty()) {
            showMessage("Catálogo indisponível para este cliente.")
            return
        }
        val tab = tabs[currentTab]
        if (tab == "MATCH") {
            openMatchSection(MatchSection.GUIDE)
            return
        }
        val filter = themedTabs[tab]
        when {
            isVodTab -> loadVodCategories(tab)
            filter != null -> loadThemedCategories(filter)
            else -> loadLiveCategories()
        }
    }

    private fun <T : Any> loadCachedVod(
        key: VodCache.Key,
        pending: MutableMap<VodCache.Key, MutableList<(T?) -> Unit>>,
        decode: (Reader) -> T,
        encode: (T, Writer) -> Unit,
        wanted: () -> Boolean,
        showSaved: Boolean = true,
        fetch: ((T?) -> Unit) -> Call?,
        display: (T?, Boolean) -> Unit
    ) {
        vodCache.read(key, decode) { saved ->
            if (isDestroyed || isFinishing || !wanted() || CatalogAccess(this).namespace != key.account) return@read
            if (saved != null && showSaved) display(saved.value, false)
            if (saved?.isFresh(vodCache.invalidatedAt(key.account)) == true) return@read

            // A cache hit can be shown while the panel is checking the account.
            val request = request@{
                if (isDestroyed || isFinishing || !wanted() || CatalogAccess(this).namespace != key.account) return@request
                val observers = pending[key]
                val onResult: (T?) -> Unit = { value ->
                    if (saved == null || value != null && value != saved.value) display(value, saved != null)
                }
                if (observers != null) {
                    observers.add(onResult)
                    return@request
                }
                pending[key] = mutableListOf(onResult)
                var call: Call? = null
                call = fetch { result ->
                    binding.root.post {
                        val callbacks = pending.remove(key).orEmpty()
                        call?.let(vodCalls::remove)
                        if (isDestroyed || isFinishing || CatalogAccess(this).namespace != key.account) return@post
                        if (result != null) vodCache.write(key, result, System.currentTimeMillis(), encode)
                        callbacks.forEach { it(result) }
                    }
                }
                call?.let(vodCalls::add)
            }
            if (credentialsReady) request() else afterCredentials.add(request)
        }
    }

    private fun loadThemedCategories(filter: Regex) {
        val generation = ++catalogGeneration
        showLoading(true)
        val sources = mapOf("FILMES" to "get_vod_categories", "SÉRIES" to "get_series_categories")
        val results = mutableMapOf<String, Map<String, String>?>()
        for ((tab, action) in sources) {
            fetchRaw("$host/player_api.php?username=$username&password=$password&action=$action") { body ->
                val categories = parseCategories(body)
                runOnUiThread {
                    if (generation != catalogGeneration || isDestroyed) return@runOnUiThread
                    results[tab] = categories
                    if (results.size != sources.size) return@runOnUiThread

                    val sections = sources.keys.flatMap { source ->
                        results[source].orEmpty().mapNotNull { (id, name) ->
                            if (id.isNotBlank() && filter.containsMatchIn(name) && !adultCategory.containsMatchIn(name)) {
                                ThemedCategory(source, id, name)
                            } else null
                        }.distinctBy { it.name }.sortedBy { it.name.lowercase(Locale.ROOT) }
                    }
                    if (sections.isEmpty()) {
                        showLoading(false)
                        showMessage(if (results.values.any { it == null }) getString(R.string.themed_unavailable)
                            else getString(R.string.themed_empty))
                    } else {
                        showThemedCategories(sections, results.mapValues { it.value.orEmpty() })
                    }
                }
            }
        }
    }

    private fun showThemedCategories(sections: List<ThemedCategory>, categories: Map<String, Map<String, String>>) {
        themedSearchScopes = sections.groupBy { it.tab }.map { (source, options) ->
            SearchScope(source, "Todos", null, true, categories[source].orEmpty(),
                allowedCategoryIds = options.mapTo(mutableSetOf()) { it.id })
        }
        val tiles = sections.map { section ->
            val label = getString(
                if (section.tab == "SÉRIES") R.string.themed_series_category else R.string.themed_movie_category,
                section.name
            )
            BrowseTile(label, ArtworkSource(section.tab, section.id)) {
                loadContentForCategory(section.tab, section.name, section.id, excludeAdult = true,
                    categories = categories[section.tab].orEmpty())
            }
        }
        val remaining = 8 - tiles.size
        if (tabs[currentTab] != "KIDS" || remaining <= 0) {
            showBrowse(tiles)
            return
        }
        val generation = catalogGeneration
        val featured = sections.distinctBy { it.tab }.take(2)
        val results = mutableMapOf<ThemedCategory, List<Channel>>()
        for (section in featured) {
            fetchCatalogChannels(section.tab, section.name, section.id, excludeAdult = true,
                categories = categories[section.tab].orEmpty()) { entries ->
                runOnUiThread {
                    if (generation != catalogGeneration || isDestroyed) return@runOnUiThread
                    results[section] = entries.orEmpty()
                    if (results.size != featured.size) return@runOnUiThread
                    val titles = featured.flatMap { source ->
                        results.getValue(source).map { source.tab to it }
                    }.distinctBy { (tab, entry) -> tab to entry.id }
                        .sortedBy { (_, entry) -> entry.logo.isBlank() }
                        .take(remaining)
                    showBrowse(tiles + titles.map { (tab, entry) ->
                        BrowseTile(entry.name, poster = entry.logo, opensList = false) { openDetail(entry, tab) }
                    })
                }
            }
        }
    }

    private fun showBrowse(tiles: List<BrowseTile>) {
        browseTiles = tiles
        openedTile = 0
        showBrowseTiles()
    }

    private fun showBrowseTiles(restoreFocus: Boolean = false) {
        val enterCategories = restoreFocus || enterVodCategoriesOnLoad && activeSectionButton().hasFocus()
        enterVodCategoriesOnLoad = false
        if (restoreFocus && !binding.root.isInTouchMode) activeSectionButton().requestFocus()
        catalogGeneration++
        showingTiles = true
        activeSearchScope = null
        canReturnToSection = false
        binding.rvSidebar.adapter = null
        binding.rvContentList.adapter = null
        showLoading(false)
        showMessage(null)
        binding.btnSportsFallback.visibility = View.GONE
        clearBrowseArtwork()

        val layout = binding.browseTiles
        val tab = tabs[currentTab]
        val bounds = when (tab) {
            "KIDS" -> kidsTileBounds(browseTiles.size.coerceIn(1, 8))
            "ANIME" -> listOf(
                TileBounds(0, 0, 537, 324), TileBounds(541, 0, 253, 160),
                TileBounds(541, 164, 253, 160), TileBounds(0, 328, 267, 165),
                TileBounds(271, 328, 266, 165), TileBounds(541, 328, 253, 165),
                TileBounds(798, 0, 362, 245), TileBounds(798, 249, 362, 245)
            )
            else -> listOf(
                TileBounds(0, 0, 612, 324), TileBounds(0, 328, 150, 165),
                TileBounds(154, 328, 150, 165), TileBounds(308, 328, 150, 165),
                TileBounds(462, 328, 150, 165), TileBounds(616, 0, 270, 493),
                TileBounds(890, 0, 270, 493)
            )
        }
        val visibleTiles = if (browseTiles.size <= bounds.size) browseTiles else {
            val split = bounds.lastIndex
            val extra = browseTiles.drop(split)
            browseTiles.take(split) + BrowseTile(getString(R.string.browse_more), opensList = false) {
                androidx.appcompat.app.AlertDialog.Builder(this)
                    .setTitle(R.string.browse_more)
                    .setItems(extra.map { it.label }.toTypedArray()) { _, index ->
                        activateBrowseTile(extra[index])
                    }
                    .show()
            }
        }
        val sectionButton = activeSectionButton()
        visibleTiles.forEachIndexed { index, tile ->
            val card = ItemBrowseTileBinding.inflate(layoutInflater, layout, false)
            card.root.id = View.generateViewId()
            if (bounds[index].y == 0) card.root.nextFocusUpId = sectionButton.id
            card.browseTitle.text = tile.label
            card.browseTitle.textSize = if (index == 0) 25f else 16f
            card.root.setOnClickListener {
                openedTile = index
                activateBrowseTile(tile)
            }
            val frame = bounds[index]
            val params = androidx.constraintlayout.widget.ConstraintLayout.LayoutParams(0, 0).apply {
                startToStart = ConstraintSet.PARENT_ID
                endToEnd = ConstraintSet.PARENT_ID
                topToTop = ConstraintSet.PARENT_ID
                bottomToBottom = ConstraintSet.PARENT_ID
                matchConstraintDefaultWidth = ConstraintSet.MATCH_CONSTRAINT_PERCENT
                matchConstraintDefaultHeight = ConstraintSet.MATCH_CONSTRAINT_PERCENT
                matchConstraintPercentWidth = (frame.width - 8) / 1160f
                matchConstraintPercentHeight = (frame.height - 8) / 494f
                horizontalBias = frame.x.toFloat() / (1160 - frame.width + 8)
                verticalBias = frame.y.toFloat() / (494 - frame.height + 8)
            }
            layout.addView(card.root, params)
            tile.artwork?.let { loadBrowseArtwork(it, card) }?.let(artworkCalls::add)
            tile.poster?.takeIf(String::isNotBlank)?.let { Glide.with(this).load(it).into(card.browseArtwork) }
        }
        updateHomeLayout()
        if (enterCategories && visibleTiles.isNotEmpty()) {
            layout.getChildAt(openedTile.coerceAtMost(visibleTiles.lastIndex)).requestFocus()
        }
    }

    private fun kidsTileBounds(count: Int): List<TileBounds> {
        if (count == 1) return listOf(TileBounds(0, 0, 1160, 494))
        val heroWidth = if (count == 2) 580 else 492
        val remaining = count - 1
        val columns = if (remaining <= 3) 1 else 2
        val columnWidth = (1160 - heroWidth) / columns
        return buildList {
            add(TileBounds(0, 0, heroWidth, 494))
            for (column in 0 until columns) {
                val rows = (remaining + columns - 1 - column) / columns
                for (row in 0 until rows) {
                    val top = row * 494 / rows
                    add(TileBounds(heroWidth + column * columnWidth, top, columnWidth, (row + 1) * 494 / rows - top))
                }
            }
        }
    }

    private fun clearBrowseArtwork() {
        artworkCalls.forEach { it.cancel() }
        artworkCalls.clear()
        val layout = binding.browseTiles
        for (index in 0 until layout.childCount) {
            Glide.with(applicationContext).clear(ItemBrowseTileBinding.bind(layout.getChildAt(index)).browseArtwork)
        }
        layout.removeAllViews()
    }

    private fun loadBrowseArtwork(source: ArtworkSource, card: ItemBrowseTileBinding, revalidate: Boolean = false): Call? {
        val generation = catalogGeneration
        val excludeAdult = parentalEnabled || !isVodTab
        val adultIds = categoriesMap[source.tab].orEmpty().filterValues(adultCategory::containsMatchIn).keys
        if (isVodTab) {
            val key = VodCache.Key(CatalogAccess(this).namespace, "artwork", source.tab,
                source.id + "\u0000" + vodAudience(excludeAdult, adultIds))
            if (revalidate && vodCache.isKnownFresh(key)) return null
            loadCachedVod(key, artworkRequests, Reader::readText, { poster, output -> output.write(poster) },
                wanted = { generation == catalogGeneration && showingTiles },
                showSaved = !revalidate,
                fetch = { done -> fetchBrowsePoster(source, excludeAdult, adultIds, done) }
            ) { poster, _ ->
                if (poster != null && generation == catalogGeneration && showingTiles) {
                    Glide.with(this).load(MosaicArtwork.model(this, poster)).into(card.browseArtwork)
                }
            }
            return null
        }
        tileArtwork[source]?.let { url ->
            Glide.with(this).load(MosaicArtwork.model(this, url)).into(card.browseArtwork)
            return null
        }
        return fetchBrowsePoster(source, excludeAdult, adultIds) { poster ->
            if (poster != null) runOnUiThread {
                if (generation != catalogGeneration || !showingTiles || isDestroyed) return@runOnUiThread
                tileArtwork[source] = poster
                Glide.with(this).load(MosaicArtwork.model(this, poster)).into(card.browseArtwork)
            }
        }
    }

    private fun fetchBrowsePoster(
        source: ArtworkSource,
        excludeAdult: Boolean,
        adultIds: Set<String>,
        done: (String?) -> Unit
    ): Call? {
        val series = source.tab == "SÉRIES"
        val action = if (series) "get_series" else "get_vod_streams"
        val url = playerApiUrl()?.newBuilder()
            ?.addQueryParameter("action", action)
            ?.addQueryParameter("category_id", source.id)
            ?.build() ?: run { done(null); return null }
        val call = artworkClient.newCall(Request.Builder().url(url).build())
        val base = url.newBuilder().query(null).build()
        val categoryIds = setOf(source.id)
        call.enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) = done(null)

            override fun onResponse(call: Call, response: Response) {
                val poster = response.use {
                    val body = it.body ?: return@use null
                    if (!it.isSuccessful) return@use null
                    runCatching {
                        firstBrowsePoster(JsonReader(body.charStream()), base, series) { row ->
                            (!rowHasCatalogCategory(row) || hasCatalogCategory(row, categoryIds)) &&
                                (!excludeAdult || !isAdultCatalogRow(row, adultIds))
                        }
                    }.getOrNull()
                }
                done(poster.takeUnless { call.isCanceled() })
            }
        })
        return call
    }

    private fun firstBrowsePoster(
        reader: JsonReader,
        base: HttpUrl,
        series: Boolean,
        allows: (JSONObject) -> Boolean
    ): String? {
        reader.beginArray()
        while (reader.hasNext()) {
            if (reader.peek() != JsonToken.BEGIN_OBJECT) {
                reader.skipValue()
                continue
            }
            val row = readCatalogObject(reader)
            if (allows(row)) catalogArtworkUrl(base, row, series)?.let { return it }
        }
        return null
    }

    private val movieArtworkFields = listOf("stream_icon", "cover", "cover_big")
    private val seriesArtworkFields = listOf("cover", "cover_big", "stream_icon")

    private fun catalogArtworkUrl(base: HttpUrl, row: JSONObject, series: Boolean): String? =
        (if (series) seriesArtworkFields else movieArtworkFields).firstNotNullOfOrNull { field ->
            val path = row.optString(field).trim()
            if (path.isEmpty() || path.equals("null", true) || path.startsWith("?") || path.startsWith("#")) null
            else base.resolve(path)?.toString()
        }

    private fun activateBrowseTile(tile: BrowseTile) {
        if (!tile.opensList) {
            tile.open()
            return
        }
        if (!binding.root.isInTouchMode) activeSectionButton().requestFocus()
        clearBrowseArtwork()
        showingTiles = false
        canReturnToSection = true
        updateHomeLayout()
        tile.open()
    }

    private fun vodAudience(excludeAdult: Boolean, adultIds: Set<String>): String =
        if (excludeAdult) "restricted:" + adultIds.sorted().joinToString(",") else "all"

    private fun loadVodCategories(tab: String, keepVisible: Boolean = false) {
        val key = VodCache.Key(CatalogAccess(this).namespace, "categories", tab)
        if (keepVisible && vodCache.isKnownFresh(key)) return
        vodStarted = true
        var generation = if (keepVisible) catalogGeneration else ++catalogGeneration
        if (!keepVisible) showLoading(true)
        loadCachedVod(key, categoryRequests, { input ->
            val objectMap = JSONObject(input.readText())
            objectMap.keys().asSequence().associateWith(objectMap::getString)
        }, { categories, output -> output.write(JSONObject(categories).toString()) },
            wanted = { tabs[currentTab] == tab },
            showSaved = !keepVisible,
            fetch = { done ->
                val action = if (tab == "SÉRIES") "get_series_categories" else "get_vod_categories"
                val url = playerApiUrl()?.newBuilder()?.addQueryParameter("action", action)?.build()
                if (url == null) { done(null); null }
                else fetchRaw(url.toString()) { body -> done(parseCategories(body)) }
            }
        ) { categories, refreshed ->
            if (generation != catalogGeneration) return@loadCachedVod
            val background = refreshed || keepVisible
            if (background && (categories == null || !showingTiles || !canUpdateVodView())) return@loadCachedVod
            if (categories == null) {
                showLoading(false)
                showMessage(getString(R.string.catalog_categories_error))
            } else {
                val restore = if (background) captureVodState() else vodRestore
                vodRestore = null
                categoriesMap[tab] = categories
                showVodCategories(tab, categories, restore)
                generation = catalogGeneration
            }
        }
    }

    private fun loadLiveCategories() {
        val generation = ++catalogGeneration
        showLoading(true)
        val url = playerApiUrl()?.newBuilder()?.addQueryParameter("action", "get_live_categories")?.build()
        if (url == null) {
            showLoading(false)
            showMessage(getString(R.string.catalog_categories_error))
            return
        }
        fetchRaw(url.toString()) { body ->
            val categories = parseCategories(body)
            runOnUiThread {
                if (generation != catalogGeneration || isDestroyed) return@runOnUiThread
                categoriesMap["LIVE"] = categories.orEmpty()
                loadContentForCategory("LIVE", selectedCategory ?: "Todos")
            }
        }
    }

    private fun showVodCategories(tab: String, categories: Map<String, String>, restore: Bundle? = null) {
        val (restricted, standard) = categories.entries.partition { adultCategory.containsMatchIn(it.value) }
        val visible = standard.sortedBy { it.value } + restricted.filterNot { parentalEnabled }
        val options = listOf(VodCategory(null, getString(R.string.catalog_all))) +
            visible.map { (id, name) -> VodCategory(id, name) }
        val firstStandard = standard.firstOrNull()?.key
        browseTiles = options.mapIndexed { position, category ->
            val source = (category.id ?: firstStandard)?.let { ArtworkSource(tab, it) }
            BrowseTile(category.name, source, vodCategory = category) {
                fun load(position: Int) {
                    openedTile = position
                    val (id, name) = options[position]
                    loadContentForCategory(tab, name, id, categories = categories)
                }
                binding.rvSidebar.layoutManager = LinearLayoutManager(this)
                binding.rvSidebar.adapter = GroupAdapter(options.map(VodCategory::name), position, ::load)
                load(position)
            }
        }
        val savedId = restore?.getString("category")
        val matching = options.indexOfFirst { it.id == savedId }
        openedTile = if (restore?.getBoolean("more") == true) {
            restore.getInt("tile").coerceIn(0, options.lastIndex)
        } else matching.coerceAtLeast(0)
        if (restore?.getBoolean("in_grid") == true && matching >= 0) {
            gridRestore = restore
            activateBrowseTile(browseTiles[matching])
        } else {
            showBrowseTiles(restoreFocus = restore?.getBoolean("focus_tile") == true)
        }
    }

    private fun matchMenu() = listOf(
        binding.btnMatchGuide to MatchSection.GUIDE,
        binding.btnMatchAll to MatchSection.ALL,
        binding.btnMatchCalendar to MatchSection.CALENDAR,
        binding.btnMatchStandings to MatchSection.STANDINGS,
        binding.btnMatchChannels to MatchSection.CHANNELS,
        binding.btnMatchSports to MatchSection.SPORTS
    )

    private fun returnToSection() {
        if (tabs[currentTab] == "MATCH") {
            openMatchSection(MatchSection.GUIDE)
            binding.btnMatchGuide.requestFocus()
        } else {
            clearVodPreloads()
            gridRestore = null
            openedVodTitle = null
            showBrowseTiles(restoreFocus = true)
        }
    }

    private fun matchDay(offset: Int = 0): Calendar =
        Calendar.getInstance(brasilia).apply { add(Calendar.DAY_OF_MONTH, offset) }

    private fun matchDateKey(date: Calendar): String =
        SimpleDateFormat("yyyy-MM-dd", Locale.ROOT).apply { timeZone = brasilia }.format(date.time)

    private fun openMatchSection(section: MatchSection) {
        if (tabs[currentTab] != "MATCH") return
        catalogGeneration++
        matchSection = section
        showingTiles = false
        canReturnToSection = section != MatchSection.GUIDE
        binding.rvContentList.adapter = null
        binding.btnSportsFallback.visibility = View.GONE
        matchMenu().forEach { (button, entry) -> button.isSelected = section == entry }
        binding.tvMatchHeader.setText(section.title)
        binding.matchDateBar.visibility = if (section == MatchSection.CALENDAR) View.VISIBLE else View.GONE
        binding.btnStandingCompetition.visibility = if (section == MatchSection.STANDINGS) View.VISIBLE else View.GONE
        binding.tvStandingAttribution.visibility = View.GONE
        updateHomeLayout()

        when (section) {
            MatchSection.GUIDE, MatchSection.ALL -> loadMatchesFromBackend(matchDateKey(matchDay()))
            MatchSection.CALENDAR -> {
                val today = matchDateKey(matchDay())
                selectMatchDate(today)
                populateMatchDates(today)
            }
            MatchSection.STANDINGS -> loadStandings()
            MatchSection.CHANNELS -> loadConfiguredGameChannels()
            MatchSection.SPORTS -> showSportsChannels()
        }
    }

    private fun populateMatchDates(active: String) {
        val dateFormat = SimpleDateFormat("EEE dd/MM", Locale("pt", "BR")).apply { timeZone = brasilia }
        val density = resources.displayMetrics.density
        binding.matchDates.removeAllViews()
        repeat(7) { offset ->
            val day = matchDay(offset)
            val date = matchDateKey(day)
            val button = Button(android.view.ContextThemeWrapper(this, R.style.BlueTvHomeAction)).apply {
                id = View.generateViewId()
                text = when (offset) {
                    0 -> getString(R.string.matches_date_today)
                    1 -> getString(R.string.matches_date_tomorrow)
                    else -> dateFormat.format(day.time)
                }
                setTextColor(getColor(R.color.text_white))
                isAllCaps = false
                isSelected = date == active
                setBackgroundResource(R.drawable.bg_match_nav)
                setOnClickListener {
                    for (index in 0 until binding.matchDates.childCount) {
                        binding.matchDates.getChildAt(index).isSelected = binding.matchDates.getChildAt(index) === this
                    }
                    selectMatchDate(date)
                }
            }
            val size = LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, (42 * density).toInt())
            size.marginEnd = (8 * density).toInt()
            binding.matchDates.addView(button, size)
        }
    }

    private fun selectMatchDate(date: String) {
        loadMatchesFromBackend(date)
    }

    private fun loadStandings() {
        val generation = ++catalogGeneration
        binding.rvContentList.adapter = null
        binding.btnStandingCompetition.visibility = View.VISIBLE
        binding.tvStandingAttribution.visibility = View.GONE
        showLoading(true)
        val request = Request.Builder().url("$BACKEND_URL/app/sports/competitions")
            .addHeader("x-api-key", API_KEY).build()
        fetchRaw(request) { body ->
            val competitions = runCatching {
                val values = JSONObject(body.orEmpty()).getJSONArray("competitions")
                (0 until values.length()).mapNotNull { index ->
                    val value = values.optJSONObject(index) ?: return@mapNotNull null
                    val name = value.optString("name").takeIf(String::isNotBlank) ?: return@mapNotNull null
                    StandingCompetition(name, value.optString("group"), value.optBoolean("hasStandings"))
                }
            }.getOrDefault(emptyList())
            runOnUiThread {
                if (generation != catalogGeneration || isDestroyed) return@runOnUiThread
                if (competitions.isEmpty()) {
                    showLoading(false)
                    showMessage(getString(R.string.matches_standings_no_data))
                } else {
                    standingCompetitions = competitions
                    if (standingCompetitions.none { it.name == selectedStandingCompetition }) {
                        selectedStandingCompetition = standingCompetitions.firstOrNull { it.name == "Brasileirão Série A" }?.name
                            ?: standingCompetitions.first().name
                    }
                    binding.btnStandingCompetition.setOnClickListener { showStandingCompetitionPicker() }
                    loadStandingCompetition(generation, selectedStandingCompetition)
                }
            }
        }
    }

    private fun showStandingCompetitionPicker() {
        if (standingCompetitions.isEmpty()) return
        androidx.appcompat.app.AlertDialog.Builder(this)
            .setTitle(R.string.matches_standings_select)
            .setItems(standingCompetitions.map { it.name }.toTypedArray()) { _, index ->
                val competition = standingCompetitions[index]
                selectedStandingCompetition = competition.name
                loadStandingCompetition(++catalogGeneration, competition.name)
            }
            .show()
    }

    private fun loadStandingCompetition(generation: Int, name: String) {
        val competition = standingCompetitions.firstOrNull { it.name == name }
        binding.tvMatchHeader.text = "Classificação · $name"
        binding.btnStandingCompetition.text = getString(R.string.matches_standings_choose, name)
        binding.tvStandingAttribution.visibility = View.GONE
        showMessage(null)
        binding.rvContentList.adapter = null
        if (competition?.hasStandings == false) {
            showLoading(false)
            showMessage(getString(R.string.matches_standings_knockout))
            return
        }
        showLoading(true)
        val url = "$BACKEND_URL/app/sports/standings".toHttpUrlOrNull()?.newBuilder()
            ?.addQueryParameter("competition", name)?.build()
        if (url == null) {
            showLoading(false)
            showMessage(getString(R.string.matches_standings_no_data))
            return
        }
        val request = Request.Builder().url(url).addHeader("x-api-key", API_KEY).build()
        fetchRaw(request) { body ->
            val data = runCatching { JSONObject(body.orEmpty()) }.getOrNull()
            val rows = runCatching {
                if (data?.optBoolean("available", true) == false) return@runCatching emptyList()
                val table = data?.getJSONArray("teams") ?: return@runCatching emptyList()
                (0 until table.length()).mapNotNull { index ->
                    val row = table.optJSONObject(index) ?: return@mapNotNull null
                    val club = row.optString("club").takeIf(String::isNotBlank) ?: return@mapNotNull null
                    StandingAdapter.Row(row.optInt("position"), club, row.optString("logo"), row.optInt("points"),
                        row.optInt("played"), row.optInt("won"), row.optInt("drawn"), row.optInt("lost"),
                        row.optInt("difference"), row.optString("group"))
                }
            }.getOrDefault(emptyList())
            runOnUiThread {
                if (generation != catalogGeneration || isDestroyed) return@runOnUiThread
                showLoading(false)
                if (rows.isEmpty()) {
                    val message = if (data?.optString("reason") == "knockout")
                        R.string.matches_standings_knockout else R.string.matches_standings_no_data
                    showMessage(getString(message))
                    return@runOnUiThread
                }
                binding.rvContentList.layoutManager = LinearLayoutManager(this)
                binding.rvContentList.adapter = StandingAdapter(rows)
                if (data?.optString("source") == "SportScore") {
                    binding.tvStandingAttribution.visibility = View.VISIBLE
                    binding.tvStandingAttribution.setOnClickListener {
                        runCatching { startActivity(Intent(Intent.ACTION_VIEW, android.net.Uri.parse("https://sportscore.com/"))) }
                    }
                }
            }
        }
    }

    private fun loadConfiguredGameChannels() {
        val generation = ++catalogGeneration
        val restricted = parentalEnabled
        val knownGroups = categoriesMap["LIVE"].orEmpty()
        showLoading(true)
        val request = Request.Builder().url("$BACKEND_URL/app/sports/channels")
            .addHeader("x-api-key", API_KEY).build()

        fun finish(channels: List<Channel>?, message: Int) {
            runOnUiThread {
                if (generation != catalogGeneration || isDestroyed) return@runOnUiThread
                showLoading(false)
                if (channels.isNullOrEmpty()) showMessage(getString(message))
                else {
                    renderContentList("ESPORTES", channels)
                    binding.rvContentList.requestFocus()
                }
            }
        }

        fetchRaw(request) { body ->
            val names = runCatching {
                JSONObject(body.orEmpty()).getJSONArray("channels").let { rows ->
                    (0 until rows.length()).mapNotNull { index ->
                        (rows.opt(index) as? String)?.trim()?.takeIf(String::isNotEmpty)
                    }
                }
            }.getOrNull()
            when {
                names == null -> finish(null, R.string.matches_configured_error)
                names.isEmpty() -> finish(emptyList(), R.string.matches_configured_empty)
                else -> fetchMatchCatalog(restricted, knownGroups) { catalog ->
                    val channels = catalog?.let {
                        MatchChannelResolver(it).configuredChannels(names)
                    }
                    finish(channels, if (channels == null) R.string.matches_channels_error else R.string.matches_configured_missing)
                }
            }
        }
    }

    private fun showSportsChannels() {
        val generation = ++catalogGeneration
        binding.rvContentList.adapter = null
        showLoading(true)
        val sports = Regex("""(?i)(?<![\p{L}\p{N}])(?:esport[es]s?|desportos?|sports?|futebol|football)(?![\p{L}\p{N}])""")
        fetchRaw("$host/player_api.php?username=$username&password=$password&action=get_live_categories") { body ->
            val groups = buildCategoryMap(body?.trim()).entries.filter {
                it.key.isNotBlank() && sports.containsMatchIn(it.value) && !adultCategory.containsMatchIn(it.value)
            }
            runOnUiThread {
                if (generation != catalogGeneration || isDestroyed) return@runOnUiThread
                showLoading(false)
                if (groups.isEmpty()) {
                    showMessage(getString(if (body == null) R.string.matches_channels_error else R.string.matches_no_sports_groups))
                    return@runOnUiThread
                }
                if (groups.size == 1) {
                    val group = groups.first()
                    loadContentForCategory("ESPORTES", group.value, group.key)
                    return@runOnUiThread
                }
                androidx.appcompat.app.AlertDialog.Builder(this)
                    .setTitle(R.string.matches_sports_channels)
                    .setItems(groups.map { it.value }.toTypedArray()) { _, index ->
                        val group = groups[index]
                        loadContentForCategory("ESPORTES", group.value, group.key)
                    }
                    .setOnCancelListener { returnToSection() }
                    .show()
            }
        }
    }

    private fun loadMatchesFromBackend(date: String) {
        val generation = ++catalogGeneration
        binding.rvContentList.adapter = null
        showLoading(true)
        val today = date == matchDateKey(matchDay())

        fun finishLoad(matches: List<Channel>?) {
            runOnUiThread {
                if (generation != catalogGeneration || isDestroyed) return@runOnUiThread
                showLoading(false)
                if (matches.isNullOrEmpty()) {
                    val message = when {
                        matches == null -> R.string.matches_error
                        today -> R.string.matches_empty_today
                        else -> R.string.matches_empty_date
                    }
                    showMessage(getString(message))
                    binding.btnSportsFallback.visibility = View.VISIBLE
                    if (canFocusMatchContent()) binding.btnSportsFallback.requestFocus()
                } else {
                    val ordered = if (matchSection == MatchSection.GUIDE) {
                        matches.sortedBy { it.group != "Brasileirão Série A" }
                    } else matches
                    if (matchSection == MatchSection.GUIDE && ordered.any { isBrasileiraoMatch(it) }) {
                        loadGuideStandings(generation, ordered)
                    } else renderMatchList(ordered)
                }
            }
        }

        val protected = parentalEnabled
        val knownGroups = categoriesMap["LIVE"].orEmpty()
        val path = when (date) {
            matchDateKey(matchDay()) -> "/matches/today"
            matchDateKey(matchDay(1)) -> "/matches/tomorrow"
            else -> "/app/sports/calendar/$date"
        }
        val request = Request.Builder().url("$BACKEND_URL$path").addHeader("x-api-key", API_KEY).build()
        client.newCall(request).enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) {
                if (today) loadProviderEventFallback(protected, knownGroups) { matches -> finishLoad(matches) }
                else finishLoad(null)
            }

            override fun onResponse(call: Call, response: Response) {
                val rows = response.use {
                    if (!it.isSuccessful) null
                    else runCatching { JSONArray(it.body?.string() ?: "[]") }.getOrNull()
                }
                if (rows == null || rows.length() == 0) {
                    if (today) loadProviderEventFallback(protected, knownGroups) { local ->
                        finishLoad(if (local.isNullOrEmpty() && rows == null) null else local.orEmpty())
                    } else finishLoad(if (rows == null) null else emptyList())
                    return
                }
                fetchMatchCatalog(protected, knownGroups) { channels ->
                    val matches = buildMatches(rows, channels.orEmpty(), today).toMutableList()
                    if (today) {
                        val keys = matches.mapTo(mutableSetOf()) { matchKey(it) }
                        MatchChannelResolver(channels.orEmpty()).discoveredMatches()
                            .filter { keys.add(matchKey(it)) }
                            .forEach(matches::add)
                    }
                    finishLoad(matches.sortedBy { it.matchTime })
                }
            }
        })
    }

    private fun loadProviderEventFallback(
        restricted: Boolean,
        knownGroups: Map<String, String>,
        onMatches: (List<Channel>?) -> Unit
    ) {
        fetchMatchCatalog(restricted, knownGroups) { channels ->
            onMatches(channels?.let { MatchChannelResolver(it).discoveredMatches() })
        }
    }

    private fun matchKey(match: Channel): String = listOf(
        match.teamA.trim().lowercase(Locale.ROOT),
        match.teamB.trim().lowercase(Locale.ROOT),
        match.matchTime.trim()
    ).joinToString("|")

    private fun fetchMatchCatalog(
        restricted: Boolean,
        knownGroups: Map<String, String>,
        onChannels: (List<Channel>?) -> Unit
    ) {
        fun load(groups: Map<String, String>) {
            fetchRaw("$host/player_api.php?username=$username&password=$password&action=get_live_streams") { body ->
                onChannels(readMatchCatalog(body, groups, restricted))
            }
        }

        if (restricted) {
            fetchRaw("$host/player_api.php?username=$username&password=$password&action=get_live_categories") { body ->
                val groups = buildCategoryMap(body)
                if (groups.isEmpty()) onChannels(null) else load(groups)
            }
        } else load(knownGroups)
    }

    private fun readMatchCatalog(
        body: String?,
        groups: Map<String, String>,
        restricted: Boolean
    ): List<Channel>? {
        val rows = runCatching { JSONArray(body.orEmpty()) }.getOrNull() ?: return null
        val adultIds = groups.filterValues(adultCategory::containsMatchIn).keys
        val access = CatalogAccess(this)
        return (0 until rows.length()).mapNotNull { index ->
            val row = rows.optJSONObject(index) ?: return@mapNotNull null
            if (restricted && isAdultCatalogRow(row, adultIds)) return@mapNotNull null
            val id = row.optString("stream_id").takeIf { it.isNotBlank() } ?: return@mapNotNull null
            val label = row.optString("name").takeIf { it.isNotBlank() } ?: return@mapNotNull null
            val localItem = LibraryItem(LibraryItem.Kind.LIVE, id, label)
            val url = access.streamUrl(localItem) ?: return@mapNotNull null
            val category = groups[row.optString("category_id")].orEmpty()
            val unrestricted = category.isNotBlank() && !isAdultCatalogRow(row, adultIds)
            Channel(id, label, url, row.optString("stream_icon"), category, id, unrestricted = unrestricted)
        }
    }

    private fun buildMatches(rows: JSONArray, channels: List<Channel>, today: Boolean): List<Channel> {
        val resolver = MatchChannelResolver(channels)
        return (0 until rows.length()).mapNotNull { index ->
            val row = rows.optJSONObject(index) ?: return@mapNotNull null
            val name = row.optString("match").takeIf { it.isNotBlank() } ?: return@mapNotNull null
            val pair = name.split(Regex("""\s+(?:x|vs\.?|×)\s+""", RegexOption.IGNORE_CASE), limit = 2)
            val home = row.optString("home").ifBlank { pair.first().trim() }.trimEnd(' ', '~', '—')
            val away = row.optString("away").ifBlank { pair.getOrNull(1).orEmpty().trim() }.trimEnd(' ', '~', '—')
            val broadcasts = row.optJSONArray("channels")?.let {
                (0 until it.length()).mapNotNull { number ->
                    when (val value = it.opt(number)) {
                        is String -> MatchChannelResolver.Broadcast(value)
                        is JSONObject -> MatchChannelResolver.Broadcast(
                            value.optString("name"), value.optString("streamId", value.optString("stream_id"))
                        )
                        else -> null
                    }
                }.filter { it.label.isNotBlank() }
            }.orEmpty()
            val time = row.optString("time")
            val matched = resolver.resolve(home, away, time, broadcasts, includeEventFeeds = today)
            val score = row.optJSONObject("score")?.let {
                val left = it.optInt("home", -1)
                val right = it.optInt("away", -1)
                if (left >= 0 && right >= 0) "$left × $right" else ""
            }.orEmpty()
            Channel(
                row.optString("id", index.toString()), name, matched.firstOrNull()?.url.orEmpty(),
                "", row.optString("league").trim(' ', '@', '&', '®', '~', '—'),
                isMatch = true, teamA = home, teamB = away, matchTime = time,
                tournamentLogo = row.optString("leagueLogo"), matchChannels = matched,
                matchBroadcasts = broadcasts.map { it.label }.filterNot { it.matches(Regex("""\(\d+\)""")) }.distinct(),
                homeLogo = row.optString("homeLogo"), awayLogo = row.optString("awayLogo"),
                matchStatus = row.optString("status"), matchScore = score
            )
        }
    }

    private fun canFocusMatchContent(): Boolean = currentFocus == null || binding.layoutMain.hasFocus()

    private fun renderMatchList(list: List<Channel>) {
        renderMatchList(list, emptyMap())
    }

    private fun renderMatchList(list: List<Channel>, standings: Map<String, String>) {
        showMessage(if (list.isEmpty()) "Nenhum evento disponível" else null)
        binding.rvContentList.layoutManager = LinearLayoutManager(this)
        binding.rvContentList.adapter = MatchAdapter(list, standings) { match ->
            val options = match.matchChannels
            when (options.size) {
                0 -> androidx.appcompat.app.AlertDialog.Builder(this)
                    .setTitle(match.name)
                    .setMessage(if (match.matchBroadcasts.isEmpty()) getString(R.string.matches_no_channel)
                        else getString(R.string.matches_unavailable_broadcasts, match.matchBroadcasts.joinToString(" · ")))
                    .setPositiveButton(android.R.string.ok, null)
                    .show()
                1 -> playChannel(options.first())
                else -> showChannelSelector(match, options)
            }
        }
        if (list.isNotEmpty() && matchSection == MatchSection.GUIDE &&
            canFocusMatchContent() && !binding.matchNav.hasFocus()) {
            binding.rvContentList.requestFocus()
        }
    }

    private fun isBrasileiraoMatch(match: Channel): Boolean =
        match.group.contains("série a", ignoreCase = true) ||
            match.group.contains("brasileirão", ignoreCase = true) || match.group.contains("brasileirao", ignoreCase = true)

    private fun normalizeStandingTeam(value: String): String = Normalizer
        .normalize(value.lowercase(Locale.ROOT), Normalizer.Form.NFD)
        .replace(Regex("\\p{Mn}+"), "")
        .replace(Regex("[^a-z0-9]"), "")

    private fun loadGuideStandings(generation: Int, matches: List<Channel>) {
        val request = Request.Builder().url("$BACKEND_URL/app/sports/standings")
            .addHeader("x-api-key", API_KEY).build()
        fetchRaw(request) { body ->
            val data = runCatching { JSONObject(body.orEmpty()) }.getOrNull()
            val standings = runCatching {
                val teams = data?.getJSONArray("teams") ?: return@runCatching emptyMap()
                buildMap {
                    for (index in 0 until teams.length()) {
                        val row = teams.optJSONObject(index) ?: continue
                        val club = row.optString("club").takeIf(String::isNotBlank) ?: continue
                        val position = row.optInt("position")
                        val points = row.optInt("points")
                        if (position > 0) put(normalizeStandingTeam(club), "${position}º · $points pts")
                    }
                }
            }.getOrDefault(emptyMap())
            val suffix = if (data?.optBoolean("stale") == true) " · tabela em cache" else ""
            val labeled = if (suffix.isBlank()) standings else standings.mapValues { (_, text) -> text + suffix }
            runOnUiThread {
                if (generation != catalogGeneration || isDestroyed) return@runOnUiThread
                renderMatchList(matches, labeled)
            }
        }
    }

    private fun showChannelSelector(match: Channel, options: List<Channel>) {
        androidx.appcompat.app.AlertDialog.Builder(this)
            .setTitle(getString(R.string.matches_choose_for, match.name))
            .setItems(options.map { it.name }.toTypedArray()) { _, which ->
                playChannel(options[which], options)
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    private fun categoryNames(catMap: Map<String, String>): List<String> {
        val (adultGroups, standardGroups) = catMap.values.distinct().partition(adultCategory::containsMatchIn)
        return (listOf("Todos") + standardGroups.sorted() + adultGroups.filterNot { parentalEnabled }).distinct()
    }

    private fun loadContentForCategory(
        tab: String,
        category: String,
        categoryId: String? = null,
        excludeAdult: Boolean = parentalEnabled,
        categories: Map<String, String> = categoriesMap[tab].orEmpty()
    ) {
        if (excludeAdult && adultCategory.containsMatchIn(category)) return
        if (tab in searchableTabs) activeSearchScope = SearchScope(tab, category, categoryId, excludeAdult, categories)
        if (isVodTab) {
            loadVodTitles(tab, category, categoryId, excludeAdult, categories)
            return
        }
        val vod = tab in searchableTabs
        if (vod) browseCatalogCall?.cancel()
        val generation = ++catalogGeneration
        if (tab == "LIVE") binding.tvLiveCategory.text = category
        binding.rvContentList.adapter = null
        showLoading(true)
        val call = fetchCatalogChannels(tab, category, categoryId, excludeAdult, categories) { list ->
            runOnUiThread {
                if (generation != catalogGeneration || isDestroyed) return@runOnUiThread
                showLoading(false)
                if (list != null) {
                    renderContentList(tab, list)
                    if (vod && list.isNotEmpty() && !binding.root.isInTouchMode &&
                        (activeSectionButton().hasFocus() || binding.rvSidebar.hasFocus() ||
                            binding.rvContentList.hasFocus())) {
                        focusListItem(binding.rvContentList, 0)
                    }
                } else {
                    if (tab == "LIVE") {
                        previewChannels = emptyList()
                        showPreview(null)
                    }
                    showMessage("Não foi possível carregar o catálogo.")
                }
            }
        }
        if (vod) browseCatalogCall = call
    }

    private fun loadVodTitles(
        tab: String,
        category: String,
        categoryId: String?,
        excludeAdult: Boolean,
        categories: Map<String, String>,
        keepVisible: Boolean = false
    ) {
        val access = CatalogAccess(this)
        val adultIds = categories.filterValues(adultCategory::containsMatchIn).keys
        val scope = listOf(categoryId?.let { "id:$it" } ?: "all", vodAudience(excludeAdult, adultIds))
            .joinToString("\u0000")
        val key = VodCache.Key(access.namespace, "titles", tab, scope)
        if (keepVisible && vodCache.isKnownFresh(key)) return
        val generation = if (keepVisible) catalogGeneration else ++catalogGeneration
        val restore = if (keepVisible) null else gridRestore?.takeIf { it.getString("category") == categoryId }
        if (!keepVisible) {
            clearVodPreloads()
            gridRestore = restore
            openedVodTitle = restore?.getString("title")
            binding.rvContentList.adapter = null
            showLoading(true)
        }
        loadCachedVod(key, titleRequests,
            { VodCache.decodeTitles(it, access, category, tab == "SÉRIES") },
            VodCache::encodeTitles,
            wanted = { generation == catalogGeneration },
            showSaved = !keepVisible,
            fetch = { done -> fetchCatalogChannels(tab, category, categoryId, excludeAdult, categories, onDone = done) }
        ) { list, refreshed ->
            if (generation != catalogGeneration) return@loadCachedVod
            val background = refreshed || keepVisible
            if (background && (list == null || !canUpdateVodView())) return@loadCachedVod
            gridRestore = null
            showLoading(false)
            if (list == null) {
                showMessage("Não foi possível carregar o catálogo.")
                return@loadCachedVod
            }
            val position = if (background) captureVodState() else restore
            val shouldFocus = !binding.root.isInTouchMode &&
                (activeSectionButton().hasFocus() || binding.rvSidebar.hasFocus() || binding.rvContentList.hasFocus())
            renderContentList(tab, list)
            if (list.isNotEmpty()) {
                if (position != null) restoreGridPosition(position, list, generation)
                else if (shouldFocus) focusListItem(binding.rvContentList, 0)
            }
        }
    }

    private fun canUpdateVodView(): Boolean = homeResumed && catalogBrowser == null && hasWindowFocus()

    private fun revalidateVisibleVod() {
        if (!credentialsReady || !isVodTab) return
        val scope = activeSearchScope
        if (scope != null && canReturnToSection && binding.rvContentList.adapter is ChannelAdapter) {
            loadVodTitles(scope.tab, scope.category, scope.categoryId, scope.excludeAdult, scope.categories, keepVisible = true)
        } else if (showingTiles) {
            loadVodCategories(tabs[currentTab], keepVisible = true)
            val layout = binding.browseTiles
            val withArtwork = if (browseTiles.size > layout.childCount) layout.childCount - 1 else layout.childCount
            for (index in 0 until withArtwork) {
                val source = browseTiles[index].artwork ?: continue
                loadBrowseArtwork(source, ItemBrowseTileBinding.bind(layout.getChildAt(index)), revalidate = true)
            }
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        (vodRestore ?: gridRestore ?: captureVodState())?.let { outState.putBundle("vod", it) }
    }

    private fun captureVodState(): Bundle? {
        if (!isVodTab) return null
        val scope = activeSearchScope
        val grid = binding.rvContentList
        val tiles = binding.browseTiles
        val focus = tiles.indexOfChild(currentFocus)
        val tile = if (focus >= 0) focus else openedTile
        return Bundle().apply {
            putString("account", CatalogAccess(this@HomeActivity).namespace)
            putInt("tab", currentTab)
            putInt("tile", tile)
            putBoolean("more", tiles.childCount > 0 && tile == tiles.childCount - 1 && browseTiles.size > tiles.childCount)
            putBoolean("focus_tile", focus >= 0)
            putBoolean("in_grid", scope != null && canReturnToSection)
            putString("category", if (scope != null) scope.categoryId else browseTiles.getOrNull(tile)?.vodCategory?.id)

            val adapter = grid.adapter as? ChannelAdapter
            val layout = grid.layoutManager as? GridLayoutManager
            if (adapter != null && layout != null) {
                val first = layout.findFirstVisibleItemPosition()
                val focused = grid.findFocus()?.let(grid::findContainingViewHolder)?.bindingAdapterPosition
                putString("title", focused?.let { adapter.channels.getOrNull(it)?.id } ?: openedVodTitle)
                putInt("anchor", first.coerceAtLeast(0))
                putString("anchor_id", adapter.channels.getOrNull(first)?.id)
                putInt("offset", layout.findViewByPosition(first)?.let {
                    layout.getDecoratedTop(it) - grid.paddingTop
                } ?: 0)
            }
        }
    }

    private fun restoreGridPosition(state: Bundle, titles: List<Channel>, generation: Int) {
        val grid = binding.rvContentList
        val layout = grid.layoutManager as GridLayoutManager
        val anchor = titles.indexOfFirst { it.id == state.getString("anchor_id") }
            .takeIf { it >= 0 } ?: state.getInt("anchor").coerceAtMost(titles.lastIndex)
        layout.scrollToPositionWithOffset(anchor, state.getInt("offset"))
        val selected = state.getString("title") ?: return
        val focus = titles.indexOfFirst { it.id == selected }.takeIf { it >= 0 } ?: anchor
        grid.doOnNextLayout {
            if (generation == catalogGeneration && grid.isShown && !grid.isInTouchMode) focusListItem(grid, focus)
        }
    }

    private fun fetchCatalogChannels(
        tab: String,
        category: String,
        categoryId: String?,
        excludeAdult: Boolean,
        categories: Map<String, String>,
        fullCatalog: Boolean = false,
        allowedCategoryIds: Set<String>? = null,
        onDone: (List<Channel>?) -> Unit
    ): Call? {
        val live = tab == "LIVE" || tab == "ESPORTES"
        val series = tab == "SÉRIES"
        val action = when {
            live -> "get_live_streams"
            series -> "get_series"
            else -> "get_vod_streams"
        }
        val all = categoryId == null && category == getString(R.string.catalog_all)
        val catId = categoryId ?: if (all && !live) ""
            else categories.entries.firstOrNull { it.value == category }?.key.orEmpty()
        val request = playerApiUrl()?.newBuilder()?.addQueryParameter("action", action)?.apply {
            if (catId.isNotEmpty()) addQueryParameter("category_id", catId)
        }?.build()
        val streamBase = host.toHttpUrlOrNull()
        if (request == null || streamBase == null) {
            onDone(null)
            return null
        }
        val streamUser = username
        val streamPassword = password
        val adultIds = categories.filterValues(adultCategory::containsMatchIn).keys
        val requestedCategory = if ((!live || fullCatalog) && catId.isNotEmpty()) setOf(catId) else emptySet()
        val limit = if (live && !fullCatalog && all) 200 else Int.MAX_VALUE
        val call = client.newCall(Request.Builder().url(request).build())
        call.enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) = onDone(null)

            override fun onResponse(call: Call, response: Response) {
                val list = response.use {
                    val body = it.body
                    if (!it.isSuccessful || body == null) return@use null
                    runCatching {
                        if (live) {
                            val rows = JSONArray(body.string())
                            val channels = (0 until minOf(rows.length(), limit)).mapNotNull { index ->
                                rows.optJSONObject(index)?.let(::channel)
                            }
                            M3UParser.fuseChannels(channels)
                        } else {
                            JsonReader(body.charStream()).use { reader ->
                                buildList {
                                    reader.beginArray()
                                    while (!call.isCanceled() && reader.hasNext()) {
                                        if (reader.peek() == JsonToken.BEGIN_OBJECT) {
                                            channel(readCatalogObject(reader))?.let(::add)
                                        } else reader.skipValue()
                                    }
                                    reader.endArray()
                                }
                            }
                        }
                    }.getOrNull()
                }
                onDone(list)
            }

            private fun channel(row: JSONObject): Channel? {
                val id = row.optString(if (series) "series_id" else "stream_id").trim()
                val name = row.optString("name").trim()
                if (id.isBlank() || name.isBlank() || excludeAdult && isAdultCatalogRow(row, adultIds)) return null
                if (allowedCategoryIds != null && !hasCatalogCategory(row, allowedCategoryIds)) return null
                if (requestedCategory.isNotEmpty() && rowHasCatalogCategory(row) &&
                    !hasCatalogCategory(row, requestedCategory)) return null
                val logo = if (live) row.optString("stream_icon")
                    else catalogArtworkUrl(streamBase, row, series).orEmpty()
                val extension = if (live) "ts" else row.optString("container_extension", "mp4")
                val url = if (series) "" else streamBase.newBuilder().apply {
                    addPathSegment(if (live) "live" else "movie")
                    addPathSegment(streamUser)
                    addPathSegment(streamPassword)
                    addPathSegment("$id.$extension")
                }.build().toString()
                val categoryName = row.optString("category_name").takeUnless {
                    it.isBlank() || it.equals("null", true)
                } ?: categories[row.optString("category_id")].orEmpty()
                val labels = row.optJSONArray("category_ids")
                val recognizedLabels = if (labels == null) emptyList() else (0 until labels.length())
                    .mapNotNull { categories[labels.optString(it)] }
                val knownGroups = listOf(if (all) "" else category, categoryName) + recognizedLabels
                val unrestricted = knownGroups.any(String::isNotBlank) && knownGroups.none(adultCategory::containsMatchIn)
                if (fullCatalog && excludeAdult && !unrestricted) return null
                return Channel(id, name, url, logo, category, id,
                    epgTitle = if (live) row.optString("now_playing").takeUnless { it == "null" }.orEmpty() else "",
                    year = if (live) "" else CatalogFields.year(row, name),
                    unrestricted = unrestricted,
                    epgNextTitle = if (live) LiveProgrammeGuide.decodeTitle(row.optString("epg_next_event_title")) else "",
                    catalogMetadata = if (fullCatalog) CatalogFields.metadata(row, knownGroups) else null)
            }
        })
        return call
    }

    private fun readCatalogObject(reader: JsonReader): JSONObject = JSONObject().apply {
        reader.beginObject()
        while (reader.hasNext()) put(reader.nextName(), readCatalogValue(reader))
        reader.endObject()
    }

    private fun readCatalogValue(reader: JsonReader): Any = when (reader.peek()) {
        JsonToken.BEGIN_OBJECT -> readCatalogObject(reader)
        JsonToken.BEGIN_ARRAY -> JSONArray().apply {
            reader.beginArray()
            while (reader.hasNext()) put(readCatalogValue(reader))
            reader.endArray()
        }
        JsonToken.STRING, JsonToken.NUMBER -> reader.nextString()
        JsonToken.BOOLEAN -> reader.nextBoolean()
        JsonToken.NULL -> {
            reader.nextNull()
            JSONObject.NULL
        }
        else -> throw IOException("Valor inesperado no catálogo.")
    }

    private fun rowHasCatalogCategory(row: JSONObject): Boolean =
        row.optString("category_id") !in setOf("", "0", "null") ||
            (row.optJSONArray("category_ids")?.length() ?: 0) > 0

    private fun isAdultCatalogRow(row: JSONObject, adultIds: Set<String>): Boolean {
        return adultCategory.containsMatchIn(row.optString("category_name")) || hasCatalogCategory(row, adultIds)
    }

    private fun hasCatalogCategory(row: JSONObject, ids: Set<String>): Boolean {
        if (ids.isEmpty()) return false
        if (row.optString("category_id") in ids) return true
        val categoryIds = row.optJSONArray("category_ids") ?: return false
        return (0 until categoryIds.length()).any { categoryIds.optString(it) in ids }
    }

    private fun renderContentList(tab: String, list: List<Channel>) {
        clearVodPreloads()
        val isLive = tab == "LIVE" || tab == "ESPORTES" || tab == "MATCH"
        showMessage(if (list.isEmpty()) "Nenhum conteúdo disponível" else null)

        binding.rvContentList.layoutManager = if (isLive) LinearLayoutManager(this) else GridLayoutManager(this, 6)
        
        if (tab == "LIVE") {
            previewChannels = list
            val selected = list.firstOrNull { it.id == previewChannel?.id }
            if (selected != previewChannel || previewPlayer == null) showPreview(selected)
        }

        val kind = when {
            isLive -> LibraryItem.Kind.LIVE
            tab == "SÉRIES" -> LibraryItem.Kind.SERIES
            else -> LibraryItem.Kind.MOVIE
        }
        val library = PersonalLibrary(this)
        val favoriteIds = library.recoverFavorites(list, kind).toMutableSet()
        val adapter = ChannelAdapter(
            channels = list,
            displayMode = if (isLive) ChannelAdapter.MODE_LIVE else ChannelAdapter.MODE_GRID,
            selectedChannelId = if (tab == "LIVE") previewChannel?.id else null,
            favoriteIds = favoriteIds,
            onFavoriteToggle = { channel ->
                if (library.toggleFavorite(LibraryItem.fromChannel(channel, kind))) favoriteIds.add(channel.id)
                else favoriteIds.remove(channel.id)
            },
            onClick = { ch ->
                when {
                    tab == "LIVE" && ch.id == previewChannel?.id && previewPlayer?.playbackState == Player.STATE_READY ->
                        playChannel(ch, list)
                    tab == "LIVE" -> showPreview(ch)
                    isLive -> playChannel(ch, list)
                    else -> openDetail(ch, tab)
                }
            }
        )
        binding.rvContentList.adapter = adapter
        if (isVodTab) binding.rvContentList.doOnNextLayout { prefetchVodCovers() }
        refreshFavoriteStars = {
            if (binding.rvContentList.adapter === adapter) {
                favoriteIds.clear()
                favoriteIds.addAll(PersonalLibrary(this).recoverFavorites(list, kind))
                adapter.notifyItemRangeChanged(0, adapter.itemCount)
            }
        }
    }

    private fun prefetchVodCovers() {
        val grid = binding.rvContentList
        if (!homeResumed || !isVodTab || !canReturnToSection || !grid.isShown) return
        val layout = grid.layoutManager as? GridLayoutManager ?: return
        val titles = (grid.adapter as? ChannelAdapter)?.channels ?: return
        val lastVisible = layout.findLastVisibleItemPosition()
        if (lastVisible == RecyclerView.NO_POSITION) return
        val start = (lastVisible / layout.spanCount + 1) * layout.spanCount
        if (start == lastPrefetchPosition) return
        clearVodPreloads()
        lastPrefetchPosition = start
        if (start >= titles.size) return
        val nextRow = titles.subList(start, (start + layout.spanCount).coerceAtMost(titles.size))
        for (cover in nextRow.map(Channel::logo).filter(String::isNotBlank).distinct()) {
            preloadedCovers.add(Glide.with(this).downloadOnly()
                .load(MosaicArtwork.model(this, cover)).preload())
        }
    }

    private fun clearVodPreloads() {
        preloadedCovers.forEach { Glide.with(applicationContext).clear(it) }
        preloadedCovers.clear()
        lastPrefetchPosition = RecyclerView.NO_POSITION
    }

    private fun setupSectionNavigation() {
        sectionButtons.forEachIndexed { index, button ->
            button.setOnKeyListener { _, keyCode, event ->
                if (event.action != KeyEvent.ACTION_DOWN) return@setOnKeyListener false
                val next = when (keyCode) {
                    KeyEvent.KEYCODE_DPAD_LEFT -> index - 1
                    KeyEvent.KEYCODE_DPAD_RIGHT -> index + 1
                    KeyEvent.KEYCODE_DPAD_DOWN -> {
                        if (!isVodTab || index != currentTab || canReturnToSection) return@setOnKeyListener false
                        if (showingTiles) binding.browseTiles.getChildAt(0)?.requestFocus()
                        else enterVodCategoriesOnLoad = true
                        return@setOnKeyListener true
                    }
                    else -> return@setOnKeyListener false
                }
                val target = sectionButtons.getOrNull(next) ?: return@setOnKeyListener false
                if (!target.requestFocus()) return@setOnKeyListener false
                selectSection(next, deferLoad = true)
                true
            }
            button.setOnClickListener { selectSection(index) }
        }
    }

    private fun focusListItem(list: RecyclerView, position: Int) {
        if (list.findViewHolderForAdapterPosition(position)?.itemView?.requestFocus() == true) return
        val generation = catalogGeneration
        list.scrollToPosition(position)
        list.doOnNextLayout {
            if (generation == catalogGeneration && list.isShown && !list.isInTouchMode) {
                list.findViewHolderForAdapterPosition(position)?.itemView?.requestFocus()
            }
        }
    }

    private fun activeSectionButton(): Button = sectionButtons[currentTab]

    private fun updateSectionNavigation() {
        val selected = activeSectionButton()
        sectionButtons.forEach { it.isSelected = it === selected }
        for (action in listOf(binding.btnConfig, binding.btnCatalogSearch, binding.btnCatalogFilters, binding.btnBrowseBack)) {
            action.nextFocusDownId = selected.id
        }
        binding.rvSidebar.nextFocusUpId = selected.id
        binding.rvContentList.nextFocusUpId = selected.id
        binding.btnLiveCategories.nextFocusUpId = binding.tabLive.id
    }

    private fun selectSection(next: Int, deferLoad: Boolean = false) {
        if (next == currentTab) {
            if (!deferLoad && isVodTab && browseTiles.isEmpty() && binding.pbLoading.visibility != View.VISIBLE) {
                startInitialLoad()
            }
            return
        }
        binding.root.removeCallbacks(loadFocusedSection)
        browseCatalogCall?.cancel()
        clearVodPreloads()
        vodStarted = false
        vodRestore = null
        gridRestore = null
        openedVodTitle = null
        enterVodCategoriesOnLoad = false
        currentTab = next
        activeSearchScope = null
        themedSearchScopes = emptyList()
        selectedCategory = "Todos"
        catalogGeneration++
        showingTiles = false
        browseTiles = emptyList()
        canReturnToSection = false
        clearBrowseArtwork()
        binding.btnSportsFallback.visibility = View.GONE
        binding.rvContentList.adapter = null
        binding.rvSidebar.adapter = null
        previewChannels = emptyList()
        showPreview(null)
        updateHomeLayout()
        if (deferLoad) {
            showLoading(true)
            binding.root.postDelayed(loadFocusedSection, 120L)
        } else {
            startInitialLoad()
        }
    }

    private fun showCatalogBrowser(filtersEntry: Boolean) {
        if (catalogBrowser != null) return
        if (!credentialsReady || playerApiUrl() == null || username.isBlank()) {
            Toast.makeText(this, R.string.catalog_search_unavailable, Toast.LENGTH_SHORT).show()
            return
        }
        val movies = SearchScope("FILMES", "Todos", null, parentalEnabled, categoriesMap["FILMES"].orEmpty())
        val series = SearchScope("SÉRIES", "Todos", null, parentalEnabled, categoriesMap["SÉRIES"].orEmpty())
        val choices = mutableListOf(listOf(movies, series), listOf(movies), listOf(series))
        val names = mutableListOf(
            getString(R.string.catalog_all_media), getString(R.string.catalog_movies), getString(R.string.catalog_series)
        )
        val tab = tabs[currentTab]
        val local = activeSearchScope?.takeUnless {
            it.categoryId == null && it.category == getString(R.string.catalog_all)
        }
        val localSources = if (local != null) listOf(local) else if (tab in themedTabs) {
            themedSearchScopes
        } else emptyList()
        if (localSources.isNotEmpty()) {
            choices.add(localSources)
            names.add(if (local != null && filtersEntry) {
                val kind = if (local.tab == "SÉRIES") R.string.catalog_series else R.string.catalog_movies
                getString(R.string.catalog_scoped_category, getString(kind), local.category)
            } else {
                local?.category ?: tab.lowercase(Locale.ROOT).replaceFirstChar { it.titlecase(Locale.ROOT) }
            })
        }
        val initial = when {
            localSources.isNotEmpty() -> choices.lastIndex
            filtersEntry && tab == "FILMES" -> 1
            filtersEntry && tab == "SÉRIES" -> 2
            else -> 0
        }
        val cache = mutableMapOf<SearchScope, List<CatalogEntry>>()
        val browser = CatalogBrowser(
            this, names, initial, filtersEntry,
            load = { index, complete ->
                val scopes = choices[index]
                val responses = mutableMapOf<SearchScope, List<CatalogEntry>?>()
                fun collect(scope: SearchScope, result: List<CatalogEntry>?) {
                    if (result != null) cache[scope] = result
                    responses[scope] = result
                    if (responses.size == scopes.size) {
                        val entries = scopes.flatMap { responses[it].orEmpty() }
                        complete(CatalogLoad(entries, responses.values.count { it == null }))
                    }
                }
                for (scope in scopes) {
                    val cached = cache[scope]
                    if (cached != null) collect(scope, cached)
                    else loadCatalogSource(scope) { collect(scope, it) }
                }
            },
            openEntry = { catalogDetailLauncher.launch(detailIntent(it.channel, it.tab)) },
            onDismiss = {
                catalogBrowser = null
                if (!isFinishing && !isDestroyed) startPreview()
            }
        )
        catalogBrowser = browser
        releasePreview()
        browser.show()
    }

    private fun loadCatalogSource(scope: SearchScope, done: (List<CatalogEntry>?) -> Unit) {
        fun fetchEntries(categories: Map<String, String>) {
            fetchCatalogChannels(scope.tab, scope.category, scope.categoryId, scope.excludeAdult, categories,
                fullCatalog = true, allowedCategoryIds = scope.allowedCategoryIds) { channels ->
                val entries = channels?.distinctBy { it.id }?.map { CatalogEntry(scope.tab, it) }
                runOnUiThread { if (!isDestroyed) done(entries) }
            }
        }
        if (scope.categories.isNotEmpty()) {
            fetchEntries(scope.categories)
            return
        }
        val action = if (scope.tab == "SÉRIES") "get_series_categories" else "get_vod_categories"
        val request = playerApiUrl()?.newBuilder()?.addQueryParameter("action", action)?.build()
        if (request == null) {
            done(null)
            return
        }
        fetchRaw(request.toString()) { body ->
            val categories = parseCategories(body)
            if (categories == null && scope.excludeAdult) {
                runOnUiThread { if (!isDestroyed) done(null) }
            } else {
                fetchEntries(categories.orEmpty())
            }
        }
    }

    private fun updateTime() {
        val sdf = SimpleDateFormat("HH:mm", Locale.getDefault())
        binding.tvTime.text = sdf.format(Date())
    }

    private fun sendLog(clientCode: String, type: String, message: String) {
        if (clientCode.isEmpty()) return
        val body = JSONObject().apply {
            put("client_code", clientCode); put("type", type)
            put("message", message); put("timestamp", System.currentTimeMillis())
        }.toString().toRequestBody("application/json".toMediaType())
        client.newCall(Request.Builder().url("$BACKEND_URL/app/log").post(body).addHeader("x-api-key", API_KEY).build()).enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) {}
            override fun onResponse(call: Call, response: Response) { response.close() }
        })
    }

    private fun playChannel(ch: Channel, channels: List<Channel> = listOf(ch)) {
        releasePreview()
        ChannelData.currentList = channels
        ChannelData.currentIndex = channels.indexOf(ch)
        startActivity(Intent(this, PlayerActivity::class.java).apply {
            putExtra("live", true)
            putExtra("live_queue", true)
            putExtra("stream_url", ch.url)
            putExtra("channel_name", ch.name)
            putExtra("stream_id", ch.id)
            putExtra("epg_title", ch.epgTitle)
            LibraryItem.fromChannel(ch, LibraryItem.Kind.LIVE).putInto(this)
        })
    }

    private fun openDetail(ch: Channel, tab: String) {
        val intent = detailIntent(ch, tab)
        if (isVodTab && canReturnToSection) {
            openedVodTitle = ch.id
            vodDetailLauncher.launch(intent)
        } else startActivity(intent)
    }

    private fun detailIntent(ch: Channel, tab: String): Intent =
        Intent(this, DetailActivity::class.java).apply {
            putExtra("stream_url", ch.url); putExtra("channel_name", ch.name)
            putExtra("channel_logo", ch.logo); putExtra("channel_group", ch.group)
            putExtra("stream_id", ch.id)
            putExtra("is_series", tab == "SÉRIES")
            LibraryItem.fromChannel(ch, if (tab == "SÉRIES") LibraryItem.Kind.SERIES else LibraryItem.Kind.MOVIE).putInto(this)
        }

    private fun buildCategoryMap(body: String?): Map<String, String> = parseCategories(body).orEmpty()

    private fun parseCategories(body: String?): Map<String, String>? {
        val rows = body?.let { runCatching { JSONArray(it.trimStart('\uFEFF')) }.getOrNull() } ?: return null
        return buildMap {
            for (index in 0 until rows.length()) {
                val row = rows.optJSONObject(index) ?: continue
                val id = row.optString("category_id").trim()
                val name = row.optString("category_name").trim()
                if (id.isNotEmpty() && id != "null" && name.isNotEmpty() && name != "null") put(id, name)
            }
        }
    }

    private fun fetchRaw(url: String, onDone: (String?) -> Unit): Call =
        fetchRaw(Request.Builder().url(url).build(), onDone)

    private fun fetchRaw(request: Request, onDone: (String?) -> Unit): Call {
        val call = client.newCall(request)
        call.enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) { onDone(null) }
            override fun onResponse(call: Call, response: Response) { 
                val body = response.use {
                    if (it.isSuccessful) runCatching { it.body?.string() }.getOrNull() else null
                }
                onDone(body)
            }
        })
        return call
    }

    private fun showLoading(v: Boolean) { 
        runOnUiThread {
            binding.pbLoading.visibility = if (v) View.VISIBLE else View.GONE
            if (v) showMessage(null)
        }
    }

    private fun fixHost(h: String): String {
        if (h.isEmpty()) return h
        return if (h.startsWith("http")) h.trimEnd('/') else "http://${h.trimEnd('/')}"
    }

    private fun sendHeartbeat(clientId: String) {
        val body = JSONObject().apply { 
            put("client_code", clientId); put("apk_version", BuildConfig.VERSION_NAME) 
        }.toString().toRequestBody("application/json".toMediaType())
        client.newCall(Request.Builder().url("$BACKEND_URL/app/heartbeat").post(body).addHeader("x-api-key", API_KEY).build()).enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) {}
            override fun onResponse(call: Call, response: Response) { response.close() }
        })
    }

    private fun showMessage(message: String?) {
        binding.tvListTitle.text = message
        binding.tvListTitle.visibility = if (message == null) View.GONE else View.VISIBLE
    }
}
