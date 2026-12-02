package com.example.bluetv

import android.content.Context
import android.content.SharedPreferences

object ProgressManager {
    private const val PREF_NAME = "bluetv_progress"

    @Synchronized
    private fun getPrefs(context: Context): SharedPreferences {
        val access = CatalogAccess(context)
        val destination = context.getSharedPreferences("${PREF_NAME}_${access.namespace}", Context.MODE_PRIVATE)
        if (!access.preferences.getBoolean("progress_migrated", false) && access.base != null && access.user.isNotBlank()) {
            val legacy = context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
            val editor = destination.edit()
            legacy.all.forEach { (key, position) ->
                if (key.startsWith("pos_") && position is Long && !destination.contains(key)) editor.putLong(key, position)
            }
            if (editor.commit()) {
                access.preferences.edit().putBoolean("progress_migrated", true).commit()
            }
        }
        return destination
    }

    fun migrateExisting(context: Context) {
        getPrefs(context)
    }

    /**
     * Salva o progresso de um vídeo (em milissegundos).
     * @param streamId O ID único do filme ou episódio.
     * @param position A posição atual em milissegundos.
     */
    fun saveProgress(context: Context, streamId: String, position: Long) {
        if (streamId.isEmpty()) return
        getPrefs(context).edit().putLong("pos_$streamId", position).apply()
    }

    /**
     * Retorna o progresso salvo para um vídeo.
     * @return Posição em milissegundos ou 0 se não houver.
     */
    fun getProgress(context: Context, streamId: String): Long {
        if (streamId.isEmpty()) return 0L
        return getPrefs(context).getLong("pos_$streamId", 0L)
    }

    /**
     * Limpa o progresso (ex: quando o filme termina).
     */
    fun clearProgress(context: Context, streamId: String) {
        getPrefs(context).edit().remove("pos_$streamId").apply()
    }

    fun clearAll(context: Context) {
        getPrefs(context).edit().clear().apply()
    }
}
