package com.example.bluetv

import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import androidx.recyclerview.widget.RecyclerView
import com.bumptech.glide.Glide
import com.example.bluetv.databinding.ItemMatchEventBinding

class MatchAdapter(
    private val matches: List<Channel>,
    private val standings: Map<String, String> = emptyMap(),
    private val onClick: (Channel) -> Unit
) : RecyclerView.Adapter<MatchAdapter.MatchVH>() {

    class MatchVH(val binding: ItemMatchEventBinding) : RecyclerView.ViewHolder(binding.root)

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): MatchVH =
        MatchVH(ItemMatchEventBinding.inflate(LayoutInflater.from(parent.context), parent, false))

    override fun onBindViewHolder(holder: MatchVH, position: Int) {
        val match = matches[position]
        val binding = holder.binding
        val context = binding.root.context
        binding.tvLeague.text = match.group.ifBlank { context.getString(R.string.matches_default_league) }
        binding.tvTeamA.text = match.teamA
        binding.tvTeamB.text = match.teamB
        val isBrasileirao = match.group.contains("série a", ignoreCase = true) ||
            match.group.contains("brasileirão", ignoreCase = true) || match.group.contains("brasileirao", ignoreCase = true)
        fun applyStanding(view: android.widget.TextView, team: String) {
            val text = if (isBrasileirao) standings[normalizeTeamName(team)] else null
            view.text = text.orEmpty()
            view.visibility = if (text.isNullOrBlank()) View.GONE else View.VISIBLE
        }
        applyStanding(binding.tvTeamAStanding, match.teamA)
        applyStanding(binding.tvTeamBStanding, match.teamB)
        binding.tvTeamB.visibility = if (match.teamB.isBlank()) View.GONE else View.VISIBLE
        binding.tvMatchScore.text = match.matchScore.ifBlank { "×" }
        binding.tvMatchScore.visibility = binding.tvTeamB.visibility
        val state = when (match.matchStatus) {
            "1H", "HT", "2H", "ET", "BT", "P", "LIVE" -> context.getString(R.string.matches_live)
            "FT", "AET", "PEN" -> context.getString(R.string.matches_finished)
            "PST", "CANC", "SUSP", "ABD" -> context.getString(R.string.matches_unavailable_status)
            else -> ""
        }
        binding.tvMatchTime.text = listOf(match.matchTime, state).filter(String::isNotBlank).joinToString(" · ")
        val options = match.matchChannels
        binding.tvMatchStatus.setText(when (options.size) {
            0 -> R.string.matches_unavailable_here
            1 -> R.string.matches_watch
            else -> R.string.matches_choose_channel
        })
        binding.tvMatchChannels.text = if (options.isEmpty()) {
            if (match.matchBroadcasts.isEmpty()) context.getString(R.string.matches_no_broadcast)
            else context.getString(R.string.matches_scheduled_broadcasts, match.matchBroadcasts.joinToString(" · "))
        } else options.joinToString(" · ") { it.name }

        loadLogo(binding.ivTournament, match.tournamentLogo)
        loadLogo(binding.ivHome, match.homeLogo)
        loadLogo(binding.ivAway, match.awayLogo)
        binding.root.setOnClickListener { onClick(match) }
    }

    private fun loadLogo(view: ImageView, logo: String) {
        view.visibility = if (logo.isBlank()) View.GONE else View.VISIBLE
        Glide.with(view).load(logo.takeIf(String::isNotBlank)).into(view)
    }

    private fun normalizeTeamName(value: String): String = java.text.Normalizer
        .normalize(value.lowercase(java.util.Locale.ROOT), java.text.Normalizer.Form.NFD)
        .replace(Regex("\\p{Mn}+"), "")
        .replace(Regex("[^a-z0-9]"), "")

    override fun getItemCount() = matches.size
}
