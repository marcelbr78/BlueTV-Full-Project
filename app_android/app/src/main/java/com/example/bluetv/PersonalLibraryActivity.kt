package com.example.bluetv

import android.app.DownloadManager
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.view.View
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.recyclerview.widget.GridLayoutManager
import com.example.bluetv.databinding.ActivityPersonalLibraryBinding

internal enum class LibraryPage(val title: Int, val empty: Int) {
    FAVORITES(R.string.library_favorites, R.string.library_empty_favorites),
    HISTORY(R.string.library_history, R.string.library_empty_history),
    CONTINUE(R.string.library_continue, R.string.library_empty_continue),
    DOWNLOADS(R.string.library_downloads, R.string.library_empty_downloads)
}

class PersonalLibraryActivity : AppCompatActivity() {
    private lateinit var binding: ActivityPersonalLibraryBinding
    private val library by lazy { PersonalLibrary(this) }
    private val parental by lazy { ParentalControls(this) }
    private val page by lazy { LibraryPage.valueOf(intent.getStringExtra("page") ?: LibraryPage.FAVORITES.name) }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityPersonalLibraryBinding.inflate(layoutInflater)
        setContentView(binding.root)
        binding.libraryTitle.setText(page.title)
        binding.libraryBack.setOnClickListener { finish() }
        binding.libraryRefresh.visibility = if (page == LibraryPage.DOWNLOADS) View.VISIBLE else View.GONE
        binding.libraryRefresh.setOnClickListener { render() }
        binding.libraryList.layoutManager = GridLayoutManager(this, 5)
    }

    override fun onResume() {
        super.onResume()
        render()
    }

    private fun render() {
        val items = when (page) {
            LibraryPage.FAVORITES -> library.favorites()
            LibraryPage.HISTORY -> library.history()
            LibraryPage.CONTINUE -> library.continuing()
            LibraryPage.DOWNLOADS -> library.downloads().map { it.item }
        }.filter { !parental.enabled || it.unrestricted }

        binding.libraryMessage.setText(page.empty)
        binding.libraryMessage.visibility = if (items.isEmpty()) View.VISIBLE else View.GONE
        val rows = items.mapIndexed { index, item -> Channel(index.toString(), item.title, "", item.artwork, "") }
        binding.libraryList.adapter = ChannelAdapter(
            rows,
            ChannelAdapter.MODE_GRID,
            onFavoriteToggle = { if (page == LibraryPage.FAVORITES) favoriteActions(items[it.id.toInt()]) },
            onClick = {
                val item = items[it.id.toInt()]
                when (page) {
                    LibraryPage.FAVORITES -> favoriteActions(item)
                    LibraryPage.DOWNLOADS -> library.downloads().firstOrNull { it.item.key == item.key }?.let(::downloadActions)
                    else -> library.open(item, resume = true)
                }
            }
        )
    }

    private fun favoriteActions(item: LibraryItem) {
        AlertDialog.Builder(this)
            .setTitle(item.title)
            .setItems(arrayOf(getString(R.string.library_open), getString(R.string.library_remove_favorite))) { _, choice ->
                if (choice == 0) library.open(item) else {
                    if (library.isFavorite(item)) library.toggleFavorite(item)
                    render()
                }
            }
            .show()
    }

    private fun downloadActions(download: PersonalLibrary.Download) {
        val content = if (download.status == DownloadManager.STATUS_SUCCESSFUL) library.downloadUri(download) else null
        val status = when (download.status) {
            DownloadManager.STATUS_SUCCESSFUL -> R.string.library_download_ready
            DownloadManager.STATUS_RUNNING -> R.string.library_download_running
            DownloadManager.STATUS_PENDING, DownloadManager.STATUS_PAUSED -> R.string.library_download_waiting
            else -> R.string.library_download_failed
        }
        val dialog = AlertDialog.Builder(this)
            .setTitle(download.item.title)
            .setMessage(status)
            .setNegativeButton(android.R.string.cancel, null)
            .setNeutralButton(R.string.library_remove_download) { _, _ ->
                AlertDialog.Builder(this)
                    .setMessage(R.string.library_remove_download_confirm)
                    .setNegativeButton(android.R.string.cancel, null)
                    .setPositiveButton(android.R.string.ok) { _, _ ->
                        library.remove(download)
                        render()
                    }
                    .show()
            }
        if (content != null) {
            dialog.setPositiveButton(R.string.library_open) { _, _ -> library.open(download.item, downloaded = content) }
        }
        dialog.show()
    }
}

internal fun Context.confirmVideoDownload(item: LibraryItem) {
    AlertDialog.Builder(this)
        .setTitle(R.string.library_download)
        .setMessage(getString(R.string.library_download_confirm, item.title))
        .setNegativeButton(android.R.string.cancel, null)
        .setPositiveButton(R.string.library_download) { _, _ ->
            val message = when (PersonalLibrary(this).enqueue(item)) {
                PersonalLibrary.DownloadResult.QUEUED -> R.string.library_download_queued
                PersonalLibrary.DownloadResult.EXISTS -> R.string.library_download_exists
                PersonalLibrary.DownloadResult.FAILED -> R.string.library_download_failed
            }
            Toast.makeText(this, message, Toast.LENGTH_SHORT).show()
        }
        .show()
}
