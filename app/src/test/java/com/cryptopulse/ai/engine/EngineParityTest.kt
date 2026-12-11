package com.cryptopulse.ai.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs
import kotlin.math.max

/**
 * Proves the phone computes exactly what ml/engine.py computes:
 * same gap filling, same 45 features, same tree probabilities.
 * Data files come from ml/make_parity.py.
 */
class EngineParityTest {

    private fun res(name: String): String =
        javaClass.classLoader!!.getResource("parity/$name")!!.readText()

    private fun close(a: Double, b: Double, tol: Double): Boolean {
        if (a.isNaN() || b.isNaN()) return a.isNaN() && b.isNaN()
        return abs(a - b) <= tol * max(1.0, max(abs(a), abs(b)))
    }

    private fun load(): Pair<List<Candle>, Map<Long, Double>> {
        val btc = ArrayList<Candle>()
        val coin = ArrayList<Candle>()
        for (line in res("candles.csv").lines()) {
            if (line.isBlank()) continue
            val p = line.split(',')
            val cd = Candle(p[1].toLong(), p[2].toDouble(), p[3].toDouble(), p[4].toDouble(), p[5].toDouble(), p[6].toDouble())
            if (p[0] == "BTC") btc += cd else coin += cd
        }
        val btcMap = Features.fillGaps(btc).associate { it.t to it.c }
        return Features.fillGaps(coin) to btcMap
    }

    private fun loadFunding(): List<Pair<Long, Double>> =
        res("funding.csv").lines().filter { it.isNotBlank() }.map {
            val p = it.split(',')
            p[0].toLong() to p[1].toDouble()
        }

    @Test
    fun featuresMatchPython() {
        val (candles, btc) = load()
        val rows = Features.build(candles, btc, loadFunding())
        val lines = res("features.csv").lines().filter { it.isNotBlank() }
        assertEquals(lines[0].toInt(), rows.size)
        var checked = 0
        for (i in rows.indices) {
            val exp = lines[i + 1].split(',').map { if (it == "nan") Double.NaN else it.toDouble() }
            for (k in exp.indices) {
                assertTrue("row $i feature ${Features.NAMES[k]}: ${rows[i][k]} vs ${exp[k]}", close(rows[i][k], exp[k], 1e-9))
                checked++
            }
        }
        assertTrue(checked > 10000)
    }

    @Test
    fun probabilitiesMatchPython() {
        val (candles, btc) = load()
        val rows = Features.build(candles, btc, loadFunding())
        val model = PredictionModel.parse(res("model.txt"))
        var checked = 0
        for (line in res("proba.csv").lines()) {
            if (line.isBlank()) continue
            val p = line.split(',')
            val i = p[0].toInt()
            val h = p[1].toInt()
            val hm = model.horizons.first { it.hours == h }
            val got = hm.trees.proba(rows[i])
            for (k in 0..2) assertTrue("row $i h=$h class $k", close(got[k], p[2 + k].toDouble(), 1e-9))
            assertEquals(1.0, got.sum(), 1e-12)
            checked++
        }
        assertTrue(checked > 20)
    }

    @Test
    fun predictorGivesConsistentForecasts() {
        val (candles, btc) = load()
        val model = PredictionModel.parse(res("model.txt"))
        val f = Predictor.predict(model, candles, btc)!!
        assertEquals(Features.HORIZONS.size, f.size)
        for (x in f) {
            assertEquals(1.0, x.pDown + x.pSide + x.pUp, 1e-12)
            assertEquals(100, Predictor.percents(x.pDown, x.pSide, x.pUp).sum())
            assertTrue(x.lowPrice < x.priceNow && x.priceNow < x.highPrice)
        }
    }
}
