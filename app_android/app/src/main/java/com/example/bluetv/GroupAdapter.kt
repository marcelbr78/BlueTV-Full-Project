package com.example.bluetv

import android.view.LayoutInflater
import android.view.ViewGroup
import android.widget.TextView
import androidx.recyclerview.widget.RecyclerView

class GroupAdapter(
    private val groups: List<String>,
    private var selected: Int,
    private val onSelect: (Int) -> Unit
) : RecyclerView.Adapter<GroupAdapter.VH>() {

    inner class VH(val tv: TextView) : RecyclerView.ViewHolder(tv)

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH {
        val tv = LayoutInflater.from(parent.context)
            .inflate(R.layout.item_group, parent, false) as TextView
        return VH(tv)
    }

    override fun onBindViewHolder(holder: VH, position: Int) {
        holder.tv.text = groups[position]
        holder.itemView.isSelected = position == selected

        holder.itemView.setOnClickListener {
            val next = holder.bindingAdapterPosition
            if (next == RecyclerView.NO_POSITION || next == selected) return@setOnClickListener
            val previous = selected
            selected = next
            notifyItemChanged(previous)
            notifyItemChanged(next)
            onSelect(next)
        }

        holder.itemView.setOnFocusChangeListener { view, hasFocus ->
            if (hasFocus) {
                view.scaleX = 1.05f
                view.scaleY = 1.05f
            } else {
                view.scaleX = 1.0f
                view.scaleY = 1.0f
            }
        }
    }

    override fun getItemCount() = groups.size
}
