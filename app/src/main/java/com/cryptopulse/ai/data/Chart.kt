package com.cryptopulse.ai.data

import com.cryptopulse.ai.engine.Candle
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset

/** Candle size. [fetchRange] is the longest history Yahoo gives for that size; [group] merges bars (4h = 4 x 1h). */
enum class Interval(val label: String, val yahoo: String, val fetchRange: String, val group: Int = 1) {
    M1("1د", "1m", "7d"),
    M5("5د", "5m", "60d"),
    M15("15د", "15m", "60d"),
    H1("1س", "60m", "730d"),
    H4("4س", "60m", "730d", 4),
    D1("1D", "1d", "max"),
    W1("1W", "1wk", "max"),
    MO("1M", "1mo", "max");

    val intraday: Boolean get() = this == M1 || this == M5 || this == M15 || this == H1 || this == H4
}

/** Visible period. windowSec: 0 = everything, -1 = since 1 January. */
enum class ChartRange(val label: String, val windowSec: Long, val default: Interval) {
    R1H("1 ساعة", 3600L, Interval.M1),
    R6H("6 ساعات", 6 * 3600L, Interval.M5),
    R1D("1D", 86400L, Interval.M5),
    R5D("5D", 5 * 86400L, Interval.M15),
    R1M("شهر", 30 * 86400L, Interval.H1),
    R3M("3 أشهر", 91 * 86400L, Interval.D1),
    R6M("6 أشهر", 182 * 86400L, Interval.D1),
    YTD("YTD", -1L, Interval.D1),
    R1Y("سنة", 365 * 86400L, Interval.D1),
    R5Y("5 سنوات", 5 * 365 * 86400L, Interval.W1),
    ALL("الكل", 0L, Interval.MO),
}

/** Latest price, polled every 2 seconds. [time] = unix seconds of the last trade Yahoo reports. */
data class Live(val price: Double, val time: Long, val prevClose: Double, val open: Boolean? = null, val nextOpen: Long? = null)

object ChartData {
    fun clip(bars: List<Candle>, r: ChartRange): List<Candle> {
        if (bars.isEmpty()) return bars
        val last = bars.last().t
        val cutoff = when {
            r.windowSec == 0L -> Long.MIN_VALUE
            r.windowSec < 0 -> LocalDate.of(Instant.ofEpochSecond(last).atZone(ZoneOffset.UTC).year, 1, 1)
                .atStartOfDay(ZoneOffset.UTC).toEpochSecond()
            else -> last - r.windowSec
        }
        val out = bars.filter { it.t >= cutoff }
        return if (out.size >= 2) out else bars.takeLast(minOf(2, bars.size))
    }

    /** Merges every [n] consecutive-by-time bars into one (used for 4h). */
    fun group(bars: List<Candle>, seconds: Long): List<Candle> {
        if (bars.isEmpty()) return bars
        val out = ArrayList<Candle>()
        var key = Long.MIN_VALUE
        var cur: Candle? = null
        for (b in bars) {
            val k = b.t / seconds
            val c = cur
            if (c == null || k != key) {
                if (c != null) out += c
                cur = b; key = k
            } else {
                cur = Candle(c.t, c.o, maxOf(c.h, b.h), minOf(c.l, b.l), b.c, c.v + b.v)
            }
        }
        cur?.let { out += it }
        return out
    }
}
