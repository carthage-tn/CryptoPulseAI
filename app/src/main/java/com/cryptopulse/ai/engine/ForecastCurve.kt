package com.cryptopulse.ai.engine

import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.sqrt

enum class CurveKind {
    /** Exactly one of the model's horizons (1, 3, 6, 12, 24, 72, 168 h). */
    MODEL,

    /** Between two model horizons: interpolated, not a separate model prediction. */
    INTERPOLATED,

    /** Beyond the longest model horizon: only a statistical range from current volatility, no direction. */
    RANGE_ONLY,
}

/** What the forecast says at an arbitrary number of minutes after the model's anchor candle. */
data class CurvePoint(
    val minutes: Double,
    val kind: CurveKind,
    val price: Double?,
    val changePct: Double?,
    val low: Double,
    val high: Double,
    val pDown: Double?,
    val pSide: Double?,
    val pUp: Double?,
)

/**
 * Turns the model's 7 real forecasts into a curve readable at any minute. Model values are returned
 * untouched at the model's own horizons; between them values are interpolated (sqrt-time); beyond
 * 168 h only a zero-drift volatility range is returned.
 */
object ForecastCurve {
    const val MODEL_MAX_HOURS = 168

    private class Node(
        val h: Double, val exp: Double, val lo: Double, val hi: Double,
        val pd: Double, val ps: Double, val pu: Double,
    )

    fun at(forecasts: List<Forecast>, minutes: Double): CurvePoint? {
        if (forecasts.isEmpty()) return null
        val f = forecasts.sortedBy { it.hours }
        val a0 = f[0].priceNow
        val t = max(0.0, minutes / 60.0)
        val last = f.last()

        f.firstOrNull { abs(it.hours * 60.0 - minutes) < 0.5 }?.let {
            return CurvePoint(minutes, CurveKind.MODEL, it.expectedPrice, it.expectedChangePct,
                it.lowPrice, it.highPrice, it.pDown, it.pSide, it.pUp)
        }

        if (t > last.hours) {
            val unit = 0.5 * ln(last.highPrice / last.lowPrice) / sqrt(last.hours.toDouble())
            val half = unit * sqrt(t)
            return CurvePoint(minutes, CurveKind.RANGE_ONLY, null, null, a0 * exp(-half), a0 * exp(half), null, null, null)
        }

        fun node(x: Forecast) = Node(
            x.hours.toDouble(), ln(x.expectedPrice / a0), ln(x.lowPrice / a0), ln(x.highPrice / a0), x.pDown, x.pSide, x.pUp,
        )
        val zero = Node(0.0, 0.0, 0.0, 0.0, 0.0, 1.0, 0.0)
        val bi = f.indexOfFirst { it.hours >= t }
        val b = node(f[bi])
        val a = if (bi == 0) zero else node(f[bi - 1])
        val w = ((sqrt(t) - sqrt(a.h)) / (sqrt(b.h) - sqrt(a.h))).coerceIn(0.0, 1.0)
        fun mix(x: Double, y: Double) = x + (y - x) * w
        val e = mix(a.exp, b.exp)
        return CurvePoint(
            minutes, CurveKind.INTERPOLATED,
            a0 * exp(e), (exp(e) - 1.0) * 100.0,
            a0 * exp(mix(a.lo, b.lo)), a0 * exp(mix(a.hi, b.hi)),
            mix(a.pd, b.pd), mix(a.ps, b.ps), mix(a.pu, b.pu),
        )
    }

    /** Minutes per step for a chart interval label (1m, 15m, 1h, 4h, 1D, 1W). */
    fun stepMinutes(interval: String): Int = when (interval) {
        "1m" -> 1
        "15m" -> 15
        "1h" -> 60
        "4h" -> 240
        "1D" -> 1440
        "1W" -> 10080
        else -> 60
    }

    /** Snaps minutes to the step grid, inside [step, maxMinutes]. */
    fun snap(minutes: Double, step: Int, maxMinutes: Int): Int {
        if (maxMinutes <= 0) return 0
        val s = step.coerceAtLeast(1)
        if (s >= maxMinutes) return maxMinutes
        val m = (Math.round(minutes / s) * s).toInt()
        return m.coerceIn(s, maxMinutes)
    }
}
