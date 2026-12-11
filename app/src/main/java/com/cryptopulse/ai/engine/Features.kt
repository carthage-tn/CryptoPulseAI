package com.cryptopulse.ai.engine

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.ln
import kotlin.math.sin
import kotlin.math.sqrt

/** One closed DAILY bar (prices adjusted for splits and dividends). t = open time in unix seconds (UTC). */
data class Candle(
    val t: Long,
    val o: Double,
    val h: Double,
    val l: Double,
    val c: Double,
    val v: Double,
)

/** Mirror of ml/engine.py: build_features and threshold. */
object Features {

    /** Trading days: about 1, 3, 6 and 12 months. */
    val HORIZONS = intArrayOf(21, 63, 126, 252)
    const val MIN_CANDLES = 300

    val NAMES = listOf(
        "r1", "r5", "r21", "r63", "r126", "r252",
        "rsi14", "macd", "macd_sig", "macd_hist",
        "d_ema20", "d_ema50", "d_ema200", "ema20_slope5", "ema50_slope10",
        "bb_pctb", "bb_width", "atr14", "stoch14",
        "vol21", "vol63", "vol_ratio", "vratio20", "vtrend",
        "d_hi252", "d_lo252", "d_hi63", "d_lo63",
        "mkt_r5", "mkt_r21", "mkt_r63", "mkt_rsi", "corr63",
        "season_sin", "season_cos",
        "rel21", "rel63", "rel126",
    )

    /** Builds features for every bar. [mktByDay] maps (unix seconds / 86400) to the market (SPY) adjusted close. */
    fun build(candles: List<Candle>, mktByDay: Map<Long, Double>): Array<DoubleArray> {
        val n = candles.size
        val t = LongArray(n) { candles[it].t }
        val h = DoubleArray(n) { candles[it].h }
        val l = DoubleArray(n) { candles[it].l }
        val c = DoubleArray(n) { candles[it].c }
        val v = DoubleArray(n) { candles[it].v }

        val r = Indicators.logReturns(c)
        val e20 = Indicators.ema(c, 20)
        val e50 = Indicators.ema(c, 50)
        val e200 = Indicators.ema(c, 200)
        val e12 = Indicators.ema(c, 12)
        val e26 = Indicators.ema(c, 26)
        val macd = DoubleArray(n) { e12[it] - e26[it] }
        val sig = Indicators.ema(macd, 9)
        val rs = Indicators.rsi(c, 14)
        val at = Indicators.atr(h, l, c, 14)

        val bc = DoubleArray(n) { mktByDay[t[it] / 86400L] ?: Double.NaN }
        val br = DoubleArray(n) { Double.NaN }
        for (i in 1 until n) {
            if (!bc[i].isNaN() && !bc[i - 1].isNaN()) br[i] = ln(bc[i] / bc[i - 1])
        }
        val bRsi = rsiAligned(bc)

        val rows = Array(n) { DoubleArray(NAMES.size) { Double.NaN } }
        for (i in 0 until n) {
            val f = rows[i]
            fun lr(k: Int) = if (i >= k) ln(c[i] / c[i - k]) else Double.NaN
            fun blr(k: Int): Double {
                if (i < k || bc[i].isNaN() || bc[i - k].isNaN()) return Double.NaN
                return ln(bc[i] / bc[i - k])
            }
            f[0] = lr(1); f[1] = lr(5); f[2] = lr(21); f[3] = lr(63); f[4] = lr(126); f[5] = lr(252)
            f[6] = rs[i]
            f[7] = macd[i] / c[i]
            f[8] = sig[i] / c[i]
            f[9] = (macd[i] - sig[i]) / c[i]
            f[10] = c[i] / e20[i] - 1.0
            f[11] = c[i] / e50[i] - 1.0
            f[12] = c[i] / e200[i] - 1.0
            f[13] = if (i >= 5) e20[i] / e20[i - 5] - 1.0 else Double.NaN
            f[14] = if (i >= 10) e50[i] / e50[i - 10] - 1.0 else Double.NaN

            val m = Indicators.smaAt(c, i, 20)
            val sd = Indicators.stdAt(c, i, 20)
            if (!m.isNaN()) {
                val up = m + 2.0 * sd
                val lo = m - 2.0 * sd
                f[15] = if (up == lo) 0.5 else (c[i] - lo) / (up - lo)
                f[16] = (up - lo) / m
            }
            f[17] = at[i] / c[i]
            if (i >= 13) {
                val hh = Indicators.maxOf(h, i - 13, i)
                val ll = Indicators.minOf(l, i - 13, i)
                f[18] = if (hh == ll) 0.5 else (c[i] - ll) / (hh - ll)
            }
            val v21 = if (i >= 21) Indicators.stdAt(r, i, 21) else Double.NaN
            val v63 = if (i >= 63) Indicators.stdAt(r, i, 63) else Double.NaN
            f[19] = v21
            f[20] = v63
            f[21] = if (!v21.isNaN() && !v63.isNaN() && v63 > 0) v21 / v63 else Double.NaN
            val mv20 = Indicators.smaAt(v, i, 20)
            val mv5 = Indicators.smaAt(v, i, 5)
            if (!mv20.isNaN()) {
                f[22] = ln((v[i] + 1.0) / (mv20 + 1.0))
                f[23] = ln((mv5 + 1.0) / (mv20 + 1.0))
            }
            if (i >= 251) {
                f[24] = c[i] / Indicators.maxOf(h, i - 251, i) - 1.0
                f[25] = c[i] / Indicators.minOf(l, i - 251, i) - 1.0
            }
            if (i >= 62) {
                f[26] = c[i] / Indicators.maxOf(h, i - 62, i) - 1.0
                f[27] = c[i] / Indicators.minOf(l, i - 62, i) - 1.0
            }
            f[28] = blr(5); f[29] = blr(21); f[30] = blr(63)
            f[31] = bRsi[i]
            f[32] = if (i >= 63) Indicators.corrAt(r, br, i, 63) else Double.NaN
            val phase = ((t[i].toDouble() / 86400.0) % 365.2425) / 365.2425
            f[33] = sin(2.0 * PI * phase)
            f[34] = cos(2.0 * PI * phase)
            f[35] = f[2] - f[29]
            f[36] = f[3] - f[30]
            f[37] = f[4] - blr(126)
        }
        return rows
    }

    private fun rsiAligned(bc: DoubleArray): DoubleArray {
        val n = bc.size
        val out = DoubleArray(n) { Double.NaN }
        var start = 0
        while (start < n) {
            while (start < n && bc[start].isNaN()) start++
            var end = start
            while (end < n && !bc[end].isNaN()) end++
            if (end > start) {
                val seg = Indicators.rsi(bc.copyOfRange(start, end), 14)
                for (k in seg.indices) out[start + k] = seg[k]
            }
            start = end
        }
        return out
    }

    fun rowOk(f: DoubleArray): Boolean = f.all { !it.isNaN() && !it.isInfinite() }

    /** Excess move over the market (log-return) that counts as out- or under-performing over h days. */
    fun threshold(vol21: Double, h: Int): Double = maxOf(0.01, 0.5 * vol21 * sqrt(h.toDouble()))
}
