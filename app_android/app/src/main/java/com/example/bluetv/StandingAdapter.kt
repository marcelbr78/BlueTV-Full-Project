package com.example.bluetv

import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.recyclerview.widget.RecyclerView
import com.bumptech.glide.Glide
import com.example.bluetv.databinding.ItemStandingBinding

internal class StandingAdapter(private val rows: List<Row>) :
    RecyclerView.Adapter<StandingAdapter.ViewHolder>() {

    data class Row(
        val position: Int, val club: String, val logo: String, val points: Int,
        val played: Int, val won: Int, val drawn: Int, val lost: Int, val difference: Int,
        val group: String = ""
    )

    class ViewHolder(val binding: ItemStandingBinding) : RecyclerView.ViewHolder(binding.root)

    override fun onCreateViewHolder(parent: ViewGroup, type: Int): ViewHolder =
        ViewHolder(ItemStandingBinding.inflate(LayoutInflater.from(parent.context), parent, false))

    override fun onBindViewHolder(holder: ViewHolder, position: Int) {
        val row = rows[position]
        val binding = holder.binding
        val context = binding.root.context
        val group = row.group.takeIf { it.isNotBlank() && (position == 0 || rows[position - 1].group != it) }
        binding.tvStandingGroup.text = group.orEmpty()
        binding.tvStandingGroup.visibility = if (group == null) android.view.View.GONE else android.view.View.VISIBLE
        binding.tvStandingRank.text = row.position.toString()
        binding.tvStandingClub.text = row.club
        binding.tvStandingPoints.text = context.getString(R.string.standing_points, row.points)
        binding.tvStandingStats.text = context.getString(
            R.string.standing_stats, row.played, row.won, row.drawn, row.lost, row.difference
        )
        Glide.with(binding.ivStandingLogo).load(row.logo.takeIf(String::isNotBlank))
            .into(binding.ivStandingLogo)
    }

    override fun getItemCount(): Int = rows.size
}
