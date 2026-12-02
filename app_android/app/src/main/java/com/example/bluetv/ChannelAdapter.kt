package com.example.bluetv

import android.content.res.ColorStateList
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.ProgressBar
import android.widget.TextView
import androidx.recyclerview.widget.RecyclerView
import com.bumptech.glide.Glide
import com.bumptech.glide.load.resource.drawable.DrawableTransitionOptions

class ChannelAdapter(
    val channels: List<Channel>,
    private val displayMode: Int = MODE_LIVE,
    private val favoriteIds: Set<String> = emptySet(),
    private val onFavoriteToggle: ((Channel) -> Unit)? = null,
    selectedChannelId: String? = null,
    private val gridSubtitle: ((Channel) -> String)? = null,
    private val gridCardHeightDp: Int? = null,
    private val onClick: (Channel) -> Unit
) : RecyclerView.Adapter<RecyclerView.ViewHolder>() {

    companion object {
        const val MODE_LIVE = 0
        const val MODE_GRID = 1
    }

    private var selectedPosition = channels.indexOfFirst { it.id == selectedChannelId }

    inner class LiveVH(v: View) : RecyclerView.ViewHolder(v) {
        val tvNumber:    TextView    = v.findViewById(R.id.tvNumber)
        val ivLogo:      ImageView   = v.findViewById(R.id.ivLogo)
        val tvName:      TextView    = v.findViewById(R.id.tvName)
        val tvFavorite:  TextView    = v.findViewById(R.id.tvFavorite)
        val tvEpg:       TextView    = v.findViewById(R.id.tvEpg)
        val pbEpg:       ProgressBar = v.findViewById(R.id.pbEpg)
    }

    inner class GridVH(v: View) : RecyclerView.ViewHolder(v) {
        val tvYear: TextView = v.findViewById(R.id.tvYear)
        val ivPoster:   ImageView = v.findViewById(R.id.ivPoster)
        val tvName:     TextView  = v.findViewById(R.id.tvName)
        val tvFavorite: TextView  = v.findViewById(R.id.tvFavorite)
    }

    override fun getItemViewType(position: Int) = displayMode

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder {
        return if (viewType == MODE_LIVE) {
            LiveVH(LayoutInflater.from(parent.context)
                .inflate(R.layout.item_channel_live, parent, false))
        } else {
            val tile = LayoutInflater.from(parent.context).inflate(R.layout.item_channel_grid, parent, false)
            gridCardHeightDp?.let { height ->
                val card = tile.findViewById<View>(R.id.cardMovie)
                card.layoutParams = card.layoutParams.apply {
                    this.height = (height * parent.resources.displayMetrics.density + 0.5f).toInt()
                }
            }
            GridVH(tile)
        }
    }

    override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) {
        val ch = channels[position]
        when (holder) {
            is LiveVH -> bindLive(holder, ch, position)
            is GridVH -> bindGrid(holder, ch, position)
        }
    }

    private fun bindLive(holder: LiveVH, ch: Channel, position: Int) {
        holder.tvNumber.text = (position + 1).toString()
        holder.tvName.text   = ch.name

        // EPG logic
        if (ch.epgTitle.isNotEmpty()) {
            holder.tvEpg.text = ch.epgTitle
            holder.tvEpg.visibility = View.VISIBLE
            
            val progress = ch.getEpgProgress()
            if (progress > 0) {
                holder.pbEpg.progress = progress
                holder.pbEpg.visibility = View.VISIBLE
            } else {
                holder.pbEpg.visibility = View.GONE
            }
        } else {
            holder.tvEpg.visibility = View.GONE
            holder.pbEpg.visibility = View.GONE
        }

        val isSelected = position == selectedPosition
        holder.itemView.isSelected = isSelected

        val isFav = favoriteIds.contains(ch.id)
        holder.tvFavorite.text      = if (isFav) "★" else "☆"
        holder.tvFavorite.setTextColor(ColorStateList(
            arrayOf(intArrayOf(android.R.attr.state_focused), intArrayOf()),
            intArrayOf(0xFF231A00.toInt(), if (isFav) 0xFFFFB300.toInt() else 0xFF9999AD.toInt())
        ))

        if (ch.logo.isNotEmpty()) {
            Glide.with(holder.itemView.context)
                .load(ch.logo)
                .placeholder(R.drawable.ic_channel_placeholder)
                .error(R.drawable.ic_channel_placeholder)
                .transition(DrawableTransitionOptions.withCrossFade())
                .into(holder.ivLogo)
        } else {
            holder.ivLogo.setImageResource(R.drawable.ic_channel_placeholder)
        }

        holder.itemView.setOnClickListener {
            val next = holder.bindingAdapterPosition
            if (next == RecyclerView.NO_POSITION) return@setOnClickListener
            if (next != selectedPosition) {
                val previous = selectedPosition
                selectedPosition = next
                holder.itemView.isSelected = true
                if (previous != RecyclerView.NO_POSITION) notifyItemChanged(previous)
            }
            onClick(ch)
        }

        holder.itemView.setOnLongClickListener {
            onFavoriteToggle?.invoke(ch)
            val bound = holder.bindingAdapterPosition
            if (bound != RecyclerView.NO_POSITION) notifyItemChanged(bound)
            true
        }

    }

    private fun bindGrid(holder: GridVH, ch: Channel, position: Int) {
        holder.tvName.text = ch.name
        holder.tvYear.text = gridSubtitle?.invoke(ch) ?: ch.year
        holder.tvYear.visibility = if (holder.tvYear.text.isNotBlank()) View.VISIBLE else View.GONE
        
        val isFav = favoriteIds.contains(ch.id)
        holder.tvFavorite.text = if (isFav) "★" else ""
        holder.tvFavorite.setTextColor(0xFFFFB300.toInt())

        if (ch.logo.isNotEmpty()) {
            Glide.with(holder.itemView.context)
                .load(MosaicArtwork.model(holder.itemView.context, ch.logo))
                .placeholder(R.drawable.ic_channel_placeholder)
                .error(R.drawable.ic_channel_placeholder)
                .transition(DrawableTransitionOptions.withCrossFade())
                .centerCrop()
                .into(holder.ivPoster)
        } else {
            holder.ivPoster.setImageResource(R.drawable.ic_channel_placeholder)
        }

        holder.itemView.setOnClickListener { onClick(ch) }

        holder.itemView.setOnLongClickListener {
            onFavoriteToggle?.invoke(ch)
            val bound = holder.bindingAdapterPosition
            if (bound != RecyclerView.NO_POSITION) notifyItemChanged(bound)
            true
        }

        holder.itemView.setOnFocusChangeListener { view, hasFocus ->
            if (hasFocus) {
                view.scaleX = 1.1f
                view.scaleY = 1.1f
                view.elevation = 12f
            } else {
                view.scaleX = 1.0f
                view.scaleY = 1.0f
                view.elevation = 0f
            }
        }
    }

    override fun getItemCount() = channels.size
}
