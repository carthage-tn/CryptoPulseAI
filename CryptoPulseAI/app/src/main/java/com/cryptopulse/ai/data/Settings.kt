package com.cryptopulse.ai.data

import android.content.Context

/** User settings for the home list and alerts (SharedPreferences). */
class Settings(context: Context) {
    private val p = context.getSharedPreferences("settings", Context.MODE_PRIVATE)

    companion object {
        val DEFAULT_COINS = listOf("BTC", "ETH", "SOL", "SWEAT", "PEIPEI", "SAND", "LCAT", "WING")
    }

    var homeCoins: List<String>
        get() = p.getString("home", null)?.split(',')?.filter { it.isNotBlank() } ?: DEFAULT_COINS
        set(v) = p.edit().putString("home", v.distinct().joinToString(",")).apply()

    var watched: Set<String>
        get() = p.getStringSet("watched", setOf("BTC", "ETH", "SOL"))!!.toSet()
        set(v) = p.edit().putStringSet("watched", v).apply()

    var alertUp: Boolean
        get() = p.getBoolean("a_up", true)
        set(v) = p.edit().putBoolean("a_up", v).apply()
    var alertDown: Boolean
        get() = p.getBoolean("a_down", true)
        set(v) = p.edit().putBoolean("a_down", v).apply()
    var alertTrend: Boolean
        get() = p.getBoolean("a_trend", true)
        set(v) = p.edit().putBoolean("a_trend", v).apply()
    var alertVolatility: Boolean
        get() = p.getBoolean("a_vol", true)
        set(v) = p.edit().putBoolean("a_vol", v).apply()

    /** Probability (0.40–0.90) that triggers the strong up / down alerts. */
    var threshold: Float
        get() = p.getFloat("thr", 0.6f)
        set(v) = p.edit().putFloat("thr", v).apply()

    /** Horizon (hours) used for alerts. */
    var alertHours: Int
        get() = p.getInt("a_hours", 6)
        set(v) = p.edit().putInt("a_hours", v).apply()

    fun lastClass(coin: String): Int = p.getInt("last_cls_$coin", -1)
    fun setLastClass(coin: String, c: Int) = p.edit().putInt("last_cls_$coin", c).apply()
    fun lastAlert(coin: String, type: String): Long = p.getLong("last_${type}_$coin", 0)
    fun setLastAlert(coin: String, type: String, t: Long) = p.edit().putLong("last_${type}_$coin", t).apply()
}
