package com.cryptopulse.ai.data

import android.content.Context

/** Favourite symbols, kept in SharedPreferences (order = order added). */
class Settings(context: Context) {
    private val sp = context.getSharedPreferences("settings", Context.MODE_PRIVATE)

    fun favorites(): List<String> = (sp.getString("fav", "") ?: "").split(',').filter { it.isNotBlank() }

    fun isFavorite(s: String) = favorites().contains(s)

    fun toggleFavorite(s: String): List<String> {
        val l = favorites().toMutableList()
        if (!l.remove(s)) l.add(0, s)
        sp.edit().putString("fav", l.joinToString(",")).apply()
        return l
    }
}
