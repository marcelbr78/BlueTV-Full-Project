package com.example.bluetv

import android.app.Dialog
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.Button
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.doOnNextLayout
import androidx.core.view.isVisible
import androidx.recyclerview.widget.GridLayoutManager
import com.example.bluetv.databinding.DialogCatalogSearchBinding

internal data class CatalogEntry(val tab: String, val channel: Channel) {
    val searchTitle = CatalogFields.normalize(channel.name)
}

internal data class CatalogLoad(val entries: List<CatalogEntry>, val missingSources: Int = 0)

internal class CatalogBrowser(
    private val activity: AppCompatActivity,
    private val sources: List<String>,
    private var sourceIndex: Int,
    private val filtersEntry: Boolean,
    private val load: (Int, (CatalogLoad) -> Unit) -> Unit,
    private val openEntry: (CatalogEntry) -> Unit,
    onDismiss: () -> Unit
) {
    private enum class Filter(val label: Int) {
        CATEGORY(R.string.catalog_category),
        GENRE(R.string.catalog_genre),
        YEAR(R.string.catalog_year),
        COUNTRY(R.string.catalog_country),
        AUDIO(R.string.catalog_audio),
        RATING(R.string.catalog_rating);

        fun values(entry: CatalogEntry): List<String> {
            val channel = entry.channel
            val data = channel.catalogMetadata
            return when (this) {
                CATEGORY -> data?.categories.orEmpty()
                GENRE -> data?.genres.orEmpty()
                YEAR -> listOfNotNull(channel.year.takeIf(String::isNotBlank))
                COUNTRY -> data?.countries.orEmpty()
                AUDIO -> data?.audio.orEmpty()
                RATING -> emptyList()
            }
        }

        fun options(entries: List<CatalogEntry>): List<String> = when (this) {
            RATING -> if (entries.any { it.channel.catalogMetadata?.rating != null }) {
                listOf("5", "6", "7", "8", "9")
            } else emptyList()
            YEAR -> entries.flatMap { values(it) }.distinct().sortedDescending()
            else -> entries.flatMap { values(it) }
                .distinctBy(CatalogFields::normalize).sortedBy(CatalogFields::normalize)
        }

        fun matches(entry: CatalogEntry, selected: String): Boolean = if (this == RATING) {
            val rating = entry.channel.catalogMetadata?.rating
            rating != null && rating >= selected.toInt()
        } else {
            values(entry).any { CatalogFields.normalize(it) == selected }
        }
    }

    private val binding = DialogCatalogSearchBinding.inflate(activity.layoutInflater)
    private val dialog = Dialog(activity, R.style.Theme_BlueTV)
    private val selectionsBySource = mutableMapOf<Int, MutableMap<Filter, String>>()
    private val selected: MutableMap<Filter, String>
        get() = selectionsBySource.getOrPut(sourceIndex) { mutableMapOf() }
    private val options = mutableMapOf<Filter, List<String>>()
    private val filterButtons = mutableMapOf<Filter, Button>()
    private var requestedLoad = 0
    private var loading = false
    private var catalog = CatalogLoad(emptyList())
    private var submitted = ""
    private val queryWords = Regex("\\s+")
    private var returnPosition: Int? = null

    init {
        dialog.setContentView(binding.root)
        dialog.setOnDismissListener { onDismiss() }
        binding.root.viewTreeObserver.addOnWindowFocusChangeListener { hasFocus ->
            if (hasFocus) restoreResultFocus()
        }
        binding.catalogHeading.setText(if (filtersEntry) R.string.catalog_filters else R.string.catalog_search)
        binding.catalogKeyboardPanel.isVisible = !filtersEntry
        binding.catalogClose.setOnClickListener { dialog.dismiss() }
        binding.catalogScope.setOnClickListener {
            choose(binding.catalogScope, R.string.catalog_scope, sources, sourceIndex) { index ->
                if (sourceIndex != index) {
                    sourceIndex = index
                    loadSource()
                }
            }
        }
        binding.catalogClearFilters.setOnClickListener {
            selected.clear()
            render()
            firstFilter().requestFocus()
        }

        Filter.entries.forEach { filter ->
            val button = activity.layoutInflater.inflate(R.layout.item_catalog_filter, binding.catalogFacetBar, false) as Button
            button.id = View.generateViewId()
            button.isVisible = false
            button.setOnClickListener { chooseFilter(filter) }
            binding.catalogFacetBar.addView(button)
            filterButtons[filter] = button
        }

        if (!filtersEntry) {
            val keyboard = KeyboardAdapter(::typeKey)
            binding.catalogKeyboard.layoutManager = GridLayoutManager(activity, 6).apply {
                spanSizeLookup = object : GridLayoutManager.SpanSizeLookup() {
                    override fun getSpanSize(position: Int) = if (position >= keyboard.itemCount - 3) 2 else 1
                }
            }
            binding.catalogKeyboard.itemAnimator = null
            binding.catalogKeyboard.adapter = keyboard
        } else {
            binding.catalogSearchResults.nextFocusLeftId = View.NO_ID
        }
        val screenWidth = activity.resources.configuration.screenWidthDp
        val columns = when {
            filtersEntry -> ((screenWidth - 96) / 150).coerceIn(2, 5)
            screenWidth >= 800 -> 3
            else -> 2
        }
        binding.catalogSearchResults.layoutManager = GridLayoutManager(activity, columns)
        binding.catalogSearchResults.itemAnimator = null
        binding.catalogSearchSubmit.setOnClickListener { submit() }
        binding.catalogSearchInput.setOnEditorActionListener { _, action, _ ->
            if (action != EditorInfo.IME_ACTION_SEARCH) return@setOnEditorActionListener false
            submit()
            true
        }
    }

    fun show() {
        dialog.window?.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN or
            WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
        dialog.show()
        dialog.window?.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        if (filtersEntry) binding.catalogScope.requestFocus()
        else binding.catalogKeyboard.doOnNextLayout { it.requestFocus() }
        loadSource()
    }

    fun dismiss() = dialog.dismiss()

    private fun typeKey(key: String) {
        val input = binding.catalogSearchInput
        val text = input.text
        val start = minOf(input.selectionStart, input.selectionEnd).takeIf { it >= 0 } ?: text.length
        val end = maxOf(input.selectionStart, input.selectionEnd).coerceAtLeast(start)
        val cursor = when (key) {
            "CLEAR" -> {
                text.clear()
                0
            }
            "BACKSPACE" -> {
                val deleteFrom = if (start == end && start > 0) {
                    start - Character.charCount(Character.codePointBefore(text, start))
                } else start
                text.delete(deleteFrom, end)
                deleteFrom
            }
            else -> {
                text.replace(start, end, key)
                start + key.length
            }
        }
        input.setSelection(cursor.coerceAtMost(text.length))
    }

    private fun choose(anchor: Button, title: Int, values: List<String>, current: Int, select: (Int) -> Unit) {
        AlertDialog.Builder(activity)
            .setTitle(title)
            .setSingleChoiceItems(values.toTypedArray(), current) { chooser, index ->
                chooser.dismiss()
                select(index)
            }
            .setNegativeButton(R.string.account_close, null)
            .setOnDismissListener { if (anchor.isVisible) anchor.requestFocus() }
            .show()
    }

    private fun chooseFilter(filter: Filter) {
        val values = options[filter].orEmpty()
        val choices = listOf(activity.getString(R.string.catalog_all)) + values.map { filterValue(filter, it) }
        val current = values.indexOf(selected[filter].orEmpty()) + 1
        choose(filterButtons.getValue(filter), filter.label, choices, current) { index ->
            if (index == 0) selected.remove(filter) else selected[filter] = values[index - 1]
            render()
        }
    }

    private fun filterValue(filter: Filter, value: String): String =
        if (filter == Filter.RATING) activity.getString(R.string.catalog_minimum_rating, value) else value

    private fun loadSource() {
        val request = ++requestedLoad
        loading = true
        binding.catalogScope.text = sources[sourceIndex]
        binding.catalogSearchResults.adapter = null
        binding.catalogSearchStatus.setText(R.string.catalog_search_loading)
        binding.catalogClearFilters.isVisible = false
        binding.catalogFacetsUnavailable.isVisible = false
        filterButtons.values.forEach { it.isVisible = false }
        load(sourceIndex) { result ->
            if (!dialog.isShowing || request != requestedLoad) return@load
            catalog = result
            loading = false
            Filter.entries.forEach { options[it] = it.options(result.entries) }
            render()
            if (filtersEntry && request == 1 && binding.catalogScope.hasFocus() && binding.root.hasWindowFocus()) {
                firstFilter().requestFocus()
            }
        }
    }

    private fun firstFilter(): Button = filterButtons.values.firstOrNull { it.isVisible } ?: binding.catalogScope

    private fun renderFilters() {
        filterButtons.forEach { (filter, button) ->
            val values = options[filter].orEmpty()
            val value = selected[filter]
            val sameCategory = filter == Filter.CATEGORY && values.size == 1 &&
                catalog.entries.all { filter.values(it).isNotEmpty() }
            button.isVisible = (values.isNotEmpty() && !sameCategory) || value != null
            button.isSelected = value != null
            button.nextFocusUpId = binding.catalogScope.id
            val label = activity.getString(filter.label)
            button.text = if (value == null) label else activity.getString(
                R.string.catalog_filter_value, label, filterValue(filter, value)
            )
        }
        val visible = filterButtons.values.filter { it.isVisible }
        visible.forEachIndexed { index, button ->
            button.nextFocusLeftId = visible.getOrNull(index - 1)?.id ?: View.NO_ID
            button.nextFocusRightId = visible.getOrNull(index + 1)?.id ?: View.NO_ID
        }
        binding.catalogScope.nextFocusDownId = visible.firstOrNull()?.id ?: binding.catalogSearchResults.id
        binding.catalogSearchResults.nextFocusUpId = firstFilter().id
        binding.catalogClearFilters.isVisible = selected.isNotEmpty()
        binding.catalogClearFilters.text = activity.getString(R.string.catalog_clear_filters, selected.size)
        binding.catalogFacetsUnavailable.isVisible = filtersEntry && catalog.entries.isNotEmpty() && visible.isEmpty()
    }

    private fun submit() {
        submitted = binding.catalogSearchInput.text.toString().trim()
        activity.getSystemService(InputMethodManager::class.java)
            ?.hideSoftInputFromWindow(binding.catalogSearchInput.windowToken, 0)
        if (loading) return
        if (catalog.entries.isEmpty() && catalog.missingSources > 0) loadSource()
        else render(moveToResults = true)
    }

    private fun render(moveToResults: Boolean = false) {
        val terms = CatalogFields.normalize(submitted).split(queryWords).filter(String::isNotBlank)
        val criteria = selected.mapValues { CatalogFields.normalize(it.value) }
        val results = catalog.entries.filter { entry ->
            terms.all { it in entry.searchTitle } && criteria.all { (filter, value) -> filter.matches(entry, value) }
        }
        renderFilters()
        binding.catalogSearchStatus.text = when {
            results.isEmpty() && catalog.missingSources > 0 -> activity.getString(R.string.catalog_search_error)
            catalog.entries.isEmpty() -> activity.getString(R.string.catalog_scope_empty)
            results.isEmpty() && submitted.isNotBlank() -> activity.getString(R.string.catalog_search_empty, submitted)
            results.isEmpty() -> activity.getString(R.string.catalog_filters_empty)
            catalog.missingSources > 0 -> activity.getString(R.string.catalog_search_partial)
            else -> activity.resources.getQuantityString(R.plurals.catalog_result_count, results.size, results.size)
        }
        val entryByChannel = results.associateBy { it.channel }
        val grid = binding.catalogSearchResults
        val cardHeight = if (filtersEntry) {
            (activity.resources.configuration.screenHeightDp - 196).coerceIn(112, 210)
        } else null
        grid.adapter = ChannelAdapter(results.map { it.channel }, ChannelAdapter.MODE_GRID,
            gridCardHeightDp = cardHeight,
            gridSubtitle = { channel ->
                val kind = if (entryByChannel[channel]?.tab == "SÉRIES") R.string.catalog_series_item else R.string.catalog_movie_item
                listOf(activity.getString(kind), channel.year).filter(String::isNotBlank).joinToString(" · ")
            }) { channel ->
            val entry = entryByChannel[channel] ?: return@ChannelAdapter
            returnPosition = results.indexOf(entry)
            openEntry(entry)
        }
        returnPosition = null
        if (moveToResults && results.isNotEmpty()) {
            grid.scrollToPosition(0)
            focusResult(0)
        }
    }

    fun restoreResultFocus() {
        val position = returnPosition ?: return
        if (!binding.catalogSearchResults.hasWindowFocus()) return
        returnPosition = null
        focusResult(position)
    }

    private fun focusResult(position: Int) {
        val grid = binding.catalogSearchResults
        grid.post {
            if (!dialog.isShowing) return@post
            val holder = grid.findViewHolderForAdapterPosition(position)
            if (holder != null) holder.itemView.requestFocusFromTouch()
            else {
                grid.doOnNextLayout { grid.findViewHolderForAdapterPosition(position)?.itemView?.requestFocusFromTouch() }
                grid.scrollToPosition(position)
            }
        }
    }
}
