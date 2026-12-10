package com.cryptopulse.ai.engine

import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.sqrt

/** Support / resistance level found from repeated pivot touches. */
data class Level(val price: Double, val touches: Int)

/** Readable state of the indicators the model reads (for the "reasons" and Analysis tab). */
data class Signals(
    val price: Double,
    val rsi: Double,
    val macd: Double,
    val macdSignal: Double,
    val ema20: Double,
    val ema50: Double,
    val ema200: Double,
    val bbUpper: Double,
    val bbLower: Double,
    val atrPct: Double,
    val volumeRatio: Double,
    val momentum24hPct: Double,
    val btcCorrelation: Double,
    val support: Level?,
    val resistance: Level?,
    val volatilityAlert: Boolean,
)

object Analysis {

    /** Pivot highs/lows (5 candles each side) clustered within half an ATR; nearest strong levels. */
    fun levels(candles: List<Candle>, lookback: Int = 500): Pair<Level?, Level?> {
        if (candles.size < 30) return null to null
        val cs = candles.takeLast(lookback)
        val h = DoubleArray(cs.size) { cs[it].h }
        val l = DoubleArray(cs.size) { cs[it].l }
        val c = DoubleArray(cs.size) { cs[it].c }
        val atr = Indicators.atr(h, l, c, 14).last()
        val price = c.last()
        val pivots = ArrayList<Double>()
        val w = 5
        for (i in w until cs.size - w) {
            var isHigh = true
            var isLow = true
            for (j in i - w..i + w) {
                if (j == i) continue
                if (h[j] > h[i]) isHigh = false
                if (l[j] < l[i]) isLow = false
            }
            if (isHigh) pivots += h[i]
            if (isLow) pivots += l[i]
        }
        if (pivots.isEmpty() || atr.isNaN()) return null to null
        pivots.sort()
        val tol = maxOf(atr * 0.5, price * 0.001)
        val clusters = ArrayList<Level>()
        var sum = pivots[0]
        var n = 1
        for (k in 1 until pivots.size) {
            if (pivots[k] - sum / n <= tol) {
                sum += pivots[k]; n++
            } else {
                clusters += Level(sum / n, n); sum = pivots[k]; n = 1
            }
        }
        clusters += Level(sum / n, n)
        val strong = clusters.filter { it.touches >= 2 }.ifEmpty { clusters }
        val support = strong.filter { it.price < price }.maxByOrNull { it.price }
        val resistance = strong.filter { it.price > price }.minByOrNull { it.price }
        return support to resistance
    }

    fun signals(candles: List<Candle>, btcCloseByT: Map<Long, Double>): Signals? {
        if (candles.size < 60) return null
        val n = candles.size
        val h = DoubleArray(n) { candles[it].h }
        val l = DoubleArray(n) { candles[it].l }
        val c = DoubleArray(n) { candles[it].c }
        val v = DoubleArray(n) { candles[it].v }
        val e12 = Indicators.ema(c, 12)
        val e26 = Indicators.ema(c, 26)
        val macd = DoubleArray(n) { e12[it] - e26[it] }
        val sig = Indicators.ema(macd, 9)
        val m = Indicators.smaAt(c, n - 1, 20)
        val sd = Indicators.stdAt(c, n - 1, 20)
        val atr = Indicators.atr(h, l, c, 14).last()
        val r = Indicators.logReturns(c)
        val bc = DoubleArray(n) { btcCloseByT[candles[it].t] ?: Double.NaN }
        val br = DoubleArray(n) { Double.NaN }
        for (i in 1 until n) if (!bc[i].isNaN() && !bc[i - 1].isNaN()) br[i] = ln(bc[i] / bc[i - 1])
        val corr = if (n > 73) Indicators.corrAt(r, br, n - 1, 72) else Double.NaN
        val vol24 = if (n > 25) Indicators.stdAt(r, n - 1, 24) else Double.NaN
        val mv20 = Indicators.smaAt(v, n - 1, 20)
        val volRatio = if (mv20 > 0) v[n - 1] / mv20 else Double.NaN
        val lastMove = abs(r[n - 1])
        val (sup, res) = levels(candles)
        return Signals(
            price = c[n - 1],
            rsi = Indicators.rsi(c, 14).last(),
            macd = macd[n - 1], macdSignal = sig[n - 1],
            ema20 = Indicators.ema(c, 20).last(), ema50 = Indicators.ema(c, 50).last(),
            ema200 = Indicators.ema(c, 200).last(),
            bbUpper = m + 2 * sd, bbLower = m - 2 * sd,
            atrPct = atr / c[n - 1] * 100,
            volumeRatio = volRatio,
            momentum24hPct = if (n > 24) (c[n - 1] / c[n - 25] - 1) * 100 else Double.NaN,
            btcCorrelation = corr,
            support = sup, resistance = res,
            volatilityAlert = (!vol24.isNaN() && vol24 > 0 && lastMove > 3 * vol24) || (!volRatio.isNaN() && volRatio > 5),
        )
    }

    /** Deterministic decorative path between forecast points (Brownian bridge), kept inside the 80% band. */
    fun decorativePath(points: List<Pair<Double, Double>>, sigmaPerStep: Double, steps: Int, seed: Long): List<Pair<Double, Double>> {
        val out = ArrayList<Pair<Double, Double>>()
        if (points.size < 2) return points
        var s = seed
        fun rnd(): Double { s = (s * 6364136223846793005L + 1442695040888963407L); return ((s ushr 11).toDouble() / (1L shl 53).toDouble()) - 0.5 }
        out += points[0]
        for (k in 0 until points.size - 1) {
            val (x0, y0) = points[k]
            val (x1, y1) = points[k + 1]
            val w = DoubleArray(steps)
            var acc = 0.0
            for (j in 0 until steps) { acc += rnd() * sigmaPerStep * sqrt(12.0); w[j] = acc }
            for (j in 1..steps) {
                val t = j.toDouble() / steps
                val y = y0 + (y1 - y0) * t + (w[j - 1] - t * w[steps - 1])
                out += Pair(x0 + (x1 - x0) * t, y)
            }
        }
        return out
    }

}
