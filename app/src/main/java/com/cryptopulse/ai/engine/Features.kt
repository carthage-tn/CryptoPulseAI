package com.cryptopulse.ai.engine

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.ln
import kotlin.math.sin
import kotlin.math.sqrt

/** One closed 1-hour candle. t = open time in unix seconds (UTC). v = volume in USDT. */
data class Candle(
    val t: Long,
    val o: Double,
    val h: Double,
    val l: Double,
    val c: Double,
    val v: Double,
)

/** Mirror of ml/engine.py: build_features, threshold, label. */
object Features {

    val HORIZONS = intArrayOf(1, 3, 6, 12, 24, 72, 168)
    const val MIN_CANDLES = 220

    val NAMES = listOf(
        "r1", "r3", "r6", "r12", "r24", "r72",
        "rsi14", "macd", "macd_sig", "macd_hist",
        "d_ema20", "d_ema50", "d_ema200", "ema20_slope5", "ema50_slope10",
        "bb_pctb", "bb_width", "atr14", "stoch14",
        "vol24", "vol72", "vol_ratio", "vratio20", "vtrend",
        "d_hi48", "d_lo48", "d_hi168", "d_lo168",
        "btc_r1", "btc_r6", "btc_r24", "btc_rsi", "corr72",
        "hour_sin", "hour_cos",
        "fund_last", "fund_avg3", "fund_chg", "has_fund",
        "r168", "vol168", "park24", "dow_sin", "dow_cos", "rel24",
    )

    /** Funding older than this (seconds) before the candle close counts as missing. Mirrors FUND_MAX_AGE. */
    const val FUND_MAX_AGE = 10L * 3600L

    /** Mirror of fill_gaps: missing hours become flat candles at the previous close, volume 0. */
    fun fillGaps(sorted: List<Candle>): List<Candle> {
        val out = ArrayList<Candle>(sorted.size + 16)
        for (cd in sorted) {
            if (out.isNotEmpty()) {
                var prev = out.last()
                var t = prev.t + 3600
                while (t < cd.t) {
                    val pc = prev.c
                    out += Candle(t, pc, pc, pc, pc, 0.0)
                    prev = out.last()
                    t += 3600
                }
                if (cd.t <= prev.t) continue
            }
            out += cd
        }
        return out
    }

    /** Builds features for every candle. Rows in the warm-up period contain NaN. */
    fun build(
        candles: List<Candle>,
        btcCloseByT: Map<Long, Double>,
        fund: List<Pair<Long, Double>> = emptyList(),
    ): Array<DoubleArray> {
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

        val bc = DoubleArray(n) { btcCloseByT[t[it]] ?: Double.NaN }
        val br = DoubleArray(n) { Double.NaN }
        for (i in 1 until n) {
            if (!bc[i].isNaN() && !bc[i - 1].isNaN()) br[i] = ln(bc[i] / bc[i - 1])
        }
        val bRsi = rsiAligned(bc)

        // Funding settlements (ascending). Only those at or before the candle close are used.
        val fts = LongArray(fund.size) { fund[it].first }
        val fsc = DoubleArray(fund.size) { fund[it].second * 1e4 }
        var fp = 0

        val rows = Array(n) { DoubleArray(NAMES.size) { Double.NaN } }
        for (i in 0 until n) {
            val f = rows[i]
            fun lr(k: Int) = if (i >= k) ln(c[i] / c[i - k]) else Double.NaN
            fun blr(k: Int): Double {
                if (i < k || bc[i].isNaN() || bc[i - k].isNaN()) return Double.NaN
                return ln(bc[i] / bc[i - k])
            }
            f[0] = lr(1); f[1] = lr(3); f[2] = lr(6); f[3] = lr(12); f[4] = lr(24); f[5] = lr(72)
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
            val v24 = if (i >= 24) Indicators.stdAt(r, i, 24) else Double.NaN
            val v72 = if (i >= 72) Indicators.stdAt(r, i, 72) else Double.NaN
            f[19] = v24
            f[20] = v72
            f[21] = if (!v24.isNaN() && !v72.isNaN() && v72 > 0) v24 / v72 else Double.NaN
            val mv20 = Indicators.smaAt(v, i, 20)
            val mv5 = Indicators.smaAt(v, i, 5)
            if (!mv20.isNaN()) {
                f[22] = ln((v[i] + 1.0) / (mv20 + 1.0))
                f[23] = ln((mv5 + 1.0) / (mv20 + 1.0))
            }
            if (i >= 47) {
                f[24] = c[i] / Indicators.maxOf(h, i - 47, i) - 1.0
                f[25] = c[i] / Indicators.minOf(l, i - 47, i) - 1.0
            }
            if (i >= 167) {
                f[26] = c[i] / Indicators.maxOf(h, i - 167, i) - 1.0
                f[27] = c[i] / Indicators.minOf(l, i - 167, i) - 1.0
            }
            f[28] = blr(1); f[29] = blr(6); f[30] = blr(24)
            f[31] = bRsi[i]
            f[32] = if (i >= 72) Indicators.corrAt(r, br, i, 72) else Double.NaN
            val hour = Math.floorMod(t[i] / 3600, 24L).toDouble()
            f[33] = sin(2.0 * PI * hour / 24.0)
            f[34] = cos(2.0 * PI * hour / 24.0)

            val closeT = t[i] + 3600L
            while (fp < fts.size && fts[fp] <= closeT) fp++
            if (fp >= 3 && closeT - fts[fp - 1] <= FUND_MAX_AGE) {
                f[35] = fsc[fp - 1]
                f[36] = (fsc[fp - 3] + fsc[fp - 2] + fsc[fp - 1]) / 3.0
                f[37] = fsc[fp - 1] - fsc[fp - 2]
                f[38] = 1.0
            } else {
                f[35] = 0.0; f[36] = 0.0; f[37] = 0.0; f[38] = 0.0
            }

            f[39] = lr(168)
            f[40] = if (i >= 168) Indicators.stdAt(r, i, 168) else Double.NaN
            if (i >= 23) {
                var sp = 0.0
                for (j in i - 23..i) {
                    val x = ln(h[j] / l[j])
                    sp += x * x
                }
                f[41] = sqrt(sp / 24.0 / (4.0 * ln(2.0)))
            }
            val dow = Math.floorMod(Math.floorDiv(t[i], 86400L) + 3L, 7L).toDouble()
            f[42] = sin(2.0 * PI * dow / 7.0)
            f[43] = cos(2.0 * PI * dow / 7.0)
            f[44] = f[4] - f[30]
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

    /** Move (log-return) that counts as up/down over h hours. */
    fun threshold(vol24: Double, h: Int): Double = maxOf(0.002, 0.5 * vol24 * sqrt(h.toDouble()))

    /** 0 = down, 1 = sideways, 2 = up. */
    fun label(cNow: Double, cFuture: Double, thr: Double): Int {
        val r = ln(cFuture / cNow)
        return when {
            r > thr -> 2
            r < -thr -> 0
            else -> 1
        }
    }
}
