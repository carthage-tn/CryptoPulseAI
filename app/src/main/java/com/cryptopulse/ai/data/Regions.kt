package com.cryptopulse.ai.data

/** One market with its own trained model, compared against its own market index (mirrors REGIONS in ml/train.py). */
data class Region(val id: String, val title: String, val modelFile: String, val metricsFile: String)

object Regions {
    val US = Region("us", "الأسهم الأمريكية", "model.txt", "metrics.json")
    val EUROPE = Region("europe", "أوروبا", "model_europe.txt", "metrics_europe.json")
    val GULF = Region("gulf", "الخليج", "model_gulf.txt", "metrics_gulf.json")
    val ASIA = Region("asia", "آسيا", "model_asia.txt", "metrics_asia.json")
    val AFRICA = Region("africa", "أفريقيا", "model_africa.txt", "metrics_africa.json")
    val all = listOf(US, EUROPE, GULF, ASIA, AFRICA)

    private val europeSuffixes = listOf(".PA", ".DE", ".AS", ".MI", ".MC", ".BR", ".SW", ".L", ".CO", ".ST", ".HE", ".LS", ".VI", ".IR")
    private val asiaBench = mapOf(".T" to "^N225", ".HK" to "^HSI", ".NS" to "^NSEI", ".KS" to "^KS11")
    private val africaBench = mapOf(".JO" to "^J203.JO", ".CA" to "^CASE30")
    private val classShares = Regex("[A-Z]{1,5}\\.[AB]")

    /** The region whose model handles [symbol], or null when no model exists for its exchange. */
    fun of(symbol: String): Region? {
        val s = symbol.uppercase()
        return when {
            !s.contains('.') || s.endsWith(".US") || s.matches(classShares) -> US
            europeSuffixes.any { s.endsWith(it) } -> EUROPE
            s.endsWith(".SR") -> GULF
            asiaBench.keys.any { s.endsWith(it) } -> ASIA
            africaBench.keys.any { s.endsWith(it) } -> AFRICA
            else -> null
        }
    }

    /** The market index the stock is compared against (same choice as bench_of in ml/train.py). */
    fun benchmark(symbol: String): String? {
        val s = symbol.uppercase()
        return when (of(symbol)) {
            US -> MARKET_SYMBOL
            EUROPE -> "^STOXX50E"
            GULF -> "^TASI.SR"
            ASIA -> asiaBench.entries.firstOrNull { s.endsWith(it.key) }?.value
            AFRICA -> africaBench.entries.firstOrNull { s.endsWith(it.key) }?.value
            else -> null
        }
    }
}
