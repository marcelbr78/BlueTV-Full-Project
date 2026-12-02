package com.example.bluetv

import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.recyclerview.widget.RecyclerView

class TabAdapter(
    private val tabs: List<String>,
    private var selected: Int,
    private val disabledTabs: Set<Int>,
    private val onClick: (Int) -> Unit
) : RecyclerView.Adapter<TabAdapter.VH>() {

    inner class VH(v: View) : RecyclerView.ViewHolder(v) {
        val tv: TextView = v.findViewById(R.id.tvTab)
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH {
        val v = LayoutInflater.from(parent.context).inflate(R.layout.item_tab, parent, false)
        return VH(v)
    }

    override fun onBindViewHolder(holder: VH, position: Int) {
        val available = position !in disabledTabs
        val title = tabs[position]
        holder.tv.text = if (available) title else "$title\nEm desenvolvimento"
        holder.itemView.apply {
            isSelected = available && position == selected
            isEnabled = available
            isFocusable = available
            alpha = if (available) 1f else 0.45f
            setOnFocusChangeListener { view, focused ->
                val scale = if (focused) 1.1f else 1f
                view.scaleX = scale
                view.scaleY = scale
            }
            scaleX = if (hasFocus()) 1.1f else 1f
            scaleY = scaleX
            setOnClickListener(null)
            isClickable = available
            if (available) setOnClickListener {
                val next = holder.bindingAdapterPosition
                if (next != RecyclerView.NO_POSITION && next != selected) {
                    val previous = selected
                    selected = next
                    notifyItemChanged(previous)
                    notifyItemChanged(selected)
                    onClick(selected)
                }
            }
        }
    }

    override fun getItemCount() = tabs.size
}
