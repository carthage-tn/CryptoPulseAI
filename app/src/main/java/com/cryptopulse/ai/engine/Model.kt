package com.cryptopulse.ai.engine

import kotlin.math.exp
import kotlin.math.sqrt

/**
 * Gradient-boosted trees exported by ml/train.py (text format "CPAI-MODEL 1").
 * Evaluation mirrors TreeModel in ml/engine.py.
 */
class TreeSet(
    private val baseline: DoubleArray,
    private val treeClass: IntArray,
    private val isLeaf: Array<BooleanArray>,
    private val feature: Array<IntArray>,
    private val thr: Array<DoubleArray>,
    private val missLeft: Array<BooleanArray>,
    private val left: Array<IntArray>,
    private val right: Array<IntArray>,
    private val value: Array<DoubleArray>,
) {
    fun proba(x: DoubleArray): DoubleArray {
        val z = baseline.copyOf()
        for (t in treeClass.indices) {
            var i = 0
            while (true) {
                if (isLeaf[t][i]) {
                    z[treeClass[t]] += value[t][i]
                    break
                }
                val v = x[feature[t][i]]
                i = when {
                    v.isNaN() -> if (missLeft[t][i]) left[t][i] else right[t][i]
                    v <= thr[t][i] -> left[t][i]
                    else -> right[t][i]
                }
            }
        }
        var m = z[0]
        for (k in 1 until z.size) if (z[k] > m) m = z[k]
        var s = 0.0
        val e = DoubleArray(z.size) { exp(z[it] - m).also { v -> s += v } }
        for (k in e.indices) e[k] /= s
        return e
    }
}

class HorizonModel(
    val hours: Int,
    val trees: TreeSet,
    val classMeansZ: DoubleArray,
    val rangeLoZ: Double,
    val rangeHiZ: Double,
    val calibEdges: DoubleArray,
    val calibAcc: DoubleArray,
    val calibN: IntArray,
    val validationAccuracy: Double,
    val validationBaseline: Double,
    /** True when the walk-forward test showed a statistically clear edge over the baseline. */
    val beatsBaseline: Boolean,
)

class PredictionModel(val trainedAt: String, val horizons: List<HorizonModel>) {

    companion object {
        fun parse(text: String): PredictionModel {
            val lines = text.split('\n')
            var pos = 0
            fun next(): List<String> = lines[pos++].trim().split(' ').filter { it.isNotEmpty() }

            val head = next()
            require(head.size >= 2 && head[0] == "CPAI-MODEL" && head[1] == "1") { "Unknown model format" }
            val trained = lines[pos++].removePrefix("trained").trim()
            val feats = next()
            require(feats.drop(2) == Features.NAMES) { "Model features do not match the app" }
            val nh = next()[1].toInt()
            val out = ArrayList<HorizonModel>()
            repeat(nh) {
                val h = next()[1].toInt()
                val base = next().drop(1).map { it.toDouble() }.toDoubleArray()
                val cm = next().drop(1).map { it.toDouble() }.toDoubleArray()
                val rg = next().drop(1).map { it.toDouble() }
                val cal = next()
                val nb = cal[1].toInt()
                val edges = DoubleArray(nb + 1) { cal[2 + it].toDouble() }
                val acc = DoubleArray(nb) { cal[3 + nb + it].toDouble() }
                val cn = IntArray(nb) { cal[3 + 2 * nb + it].toInt() }
                val va = next()
                val nt = next()[1].toInt()
                val tc = IntArray(nt)
                val leaf = arrayOfNulls<BooleanArray>(nt)
                val fe = arrayOfNulls<IntArray>(nt)
                val th = arrayOfNulls<DoubleArray>(nt)
                val ml = arrayOfNulls<BooleanArray>(nt)
                val le = arrayOfNulls<IntArray>(nt)
                val ri = arrayOfNulls<IntArray>(nt)
                val va2 = arrayOfNulls<DoubleArray>(nt)
                for (t in 0 until nt) {
                    val hd = next()
                    tc[t] = hd[1].toInt()
                    val nn = hd[2].toInt()
                    val a = BooleanArray(nn); val b = IntArray(nn); val c = DoubleArray(nn)
                    val d = BooleanArray(nn); val e = IntArray(nn); val f = IntArray(nn); val g = DoubleArray(nn)
                    for (i in 0 until nn) {
                        val p = next()
                        a[i] = p[0] == "1"; b[i] = p[1].toInt(); c[i] = p[2].toDouble()
                        d[i] = p[3] == "1"; e[i] = p[4].toInt(); f[i] = p[5].toInt(); g[i] = p[6].toDouble()
                    }
                    leaf[t] = a; fe[t] = b; th[t] = c; ml[t] = d; le[t] = e; ri[t] = f; va2[t] = g
                }
                out += HorizonModel(
                    hours = h,
                    trees = TreeSet(base, tc, leaf.requireNoNulls(), fe.requireNoNulls(), th.requireNoNulls(),
                        ml.requireNoNulls(), le.requireNoNulls(), ri.requireNoNulls(), va2.requireNoNulls()),
                    classMeansZ = cm, rangeLoZ = rg[0], rangeHiZ = rg[1],
                    calibEdges = edges, calibAcc = acc, calibN = cn,
                    validationAccuracy = va[1].toDouble(), validationBaseline = va[2].toDouble(),
                    beatsBaseline = if (va.size > 3) va[3] == "1" else va[1].toDouble() > va[2].toDouble(),
                )
            }
            return PredictionModel(trained, out)
        }
    }
}

/** Forecast for one horizon. Probabilities are 0..1 and sum to 1. */
data class Forecast(
    val hours: Int,
    val pDown: Double,
    val pSide: Double,
    val pUp: Double,
    val predictedClass: Int,
    val priceNow: Double,
    val expectedPrice: Double,
    val lowPrice: Double,
    val highPrice: Double,
    val thresholdLog: Double,
    /** Out-of-sample accuracy of past forecasts with a similar top probability (walk-forward). */
    val historicalAccuracy: Double,
    val historicalCount: Int,
    val validationAccuracy: Double,
    val validationBaseline: Double,
    val beatsBaseline: Boolean = true,
) {
    val expectedChangePct: Double get() = (expectedPrice / priceNow - 1.0) * 100.0
    val topProbability: Double get() = maxOf(pDown, pSide, pUp)
}

object Predictor {
    /**
     * Predicts from the last closed candle. [priceNow] is the close of that candle,
     * so forecasts are anchored to data the model actually saw.
     * Returns null when there is not enough history.
     */
    fun predict(
        model: PredictionModel,
        candles: List<Candle>,
        btcCloseByT: Map<Long, Double>,
        fund: List<Pair<Long, Double>> = emptyList(),
    ): List<Forecast>? {
        if (candles.size < Features.MIN_CANDLES) return null
        val rows = Features.build(candles, btcCloseByT, fund)
        val x = rows.last()
        if (!Features.rowOk(x)) return null
        val price = candles.last().c
        val vol24 = x[19]
        return model.horizons.map { hm ->
            val p = hm.trees.proba(x)
            val sigma = vol24 * sqrt(hm.hours.toDouble())
            var ez = 0.0
            for (k in 0..2) ez += p[k] * hm.classMeansZ[k]
            val top = maxOf(p[0], p[1], p[2])
            var b = hm.calibAcc.size - 1
            for (i in 0 until hm.calibAcc.size) {
                if (top >= hm.calibEdges[i] && top < hm.calibEdges[i + 1]) { b = i; break }
            }
            val cls = if (p[2] >= p[1] && p[2] >= p[0]) 2 else if (p[0] >= p[1]) 0 else 1
            Forecast(
                hours = hm.hours, pDown = p[0], pSide = p[1], pUp = p[2], predictedClass = cls,
                priceNow = price,
                expectedPrice = price * exp(ez * sigma),
                lowPrice = price * exp(hm.rangeLoZ * sigma),
                highPrice = price * exp(hm.rangeHiZ * sigma),
                thresholdLog = Features.threshold(vol24, hm.hours),
                historicalAccuracy = hm.calibAcc[b], historicalCount = hm.calibN[b],
                validationAccuracy = hm.validationAccuracy, validationBaseline = hm.validationBaseline,
                beatsBaseline = hm.beatsBaseline,
            )
        }
    }

    /** Integer percentages that add up to exactly 100 (largest remainder). */
    fun percents(pDown: Double, pSide: Double, pUp: Double): IntArray {
        val raw = doubleArrayOf(pDown * 100, pSide * 100, pUp * 100)
        val fl = IntArray(3) { raw[it].toInt() }
        var rest = 100 - fl.sum()
        val order = (0..2).sortedByDescending { raw[it] - fl[it] }
        var k = 0
        while (rest > 0) { fl[order[k % 3]]++; rest--; k++ }
        return fl
    }
}
