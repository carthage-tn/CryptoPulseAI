package com.cryptopulse.ai.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ForecastCurveTest {
    private fun fc(): List<Forecast> {
        val hours = listOf(1, 3, 6, 12, 24, 72, 168)
        return hours.mapIndexed { i, h ->
            val s = 0.007 * Math.sqrt(h.toDouble())
            val drift = -0.0006 * h
            val pd = minOf(0.8, 0.30 + 0.002 * h)
            val pu = 0.32 - 0.001 * h
            Forecast(h, pd, 1.0 - pd - pu, pu, 0, 100.0, 100.0 * Math.exp(drift),
                100.0 * Math.exp(drift - 1.28 * s), 100.0 * Math.exp(drift + 1.28 * s), 0.01, 0.5, 100, 0.4, 0.38)
        }
    }

    @Test
    fun exactHorizonsAreModelPoints() {
        val f = fc()
        for (x in f) {
            val p = ForecastCurve.at(f, x.hours * 60.0)!!
            assertEquals(CurveKind.MODEL, p.kind)
            assertEquals(x.expectedPrice, p.price!!, 1e-12)
            assertEquals(x.pDown, p.pDown!!, 1e-12)
        }
    }

    @Test
    fun betweenPointsIsInterpolatedAndConsistent() {
        val f = fc()
        var prevW = 0.0
        for (m in listOf(1, 5, 30, 59, 61, 100, 200, 359, 361, 700, 1439, 1441, 4000, 10079)) {
            val p = ForecastCurve.at(f, m.toDouble())!!
            assertEquals(CurveKind.INTERPOLATED, p.kind)
            assertEquals(1.0, p.pDown!! + p.pSide!! + p.pUp!!, 1e-9)
            assertTrue(p.low < p.price!! && p.price!! < p.high)
            val width = p.high - p.low
            assertTrue("band must widen with time: $m", width >= prevW)
            prevW = width
        }
    }

    @Test
    fun beforeFirstHorizonStartsFlat() {
        val f = fc()
        val p = ForecastCurve.at(f, 0.0)!!
        assertEquals(100.0, p.price!!, 1e-9)
        assertEquals(1.0, p.pSide!!, 1e-9)
        val q = ForecastCurve.at(f, 1.0)!!
        assertTrue(q.pSide!! > 0.9)
    }

    @Test
    fun beyondSevenDaysIsRangeOnly() {
        val f = fc()
        var prevW = 0.0
        for (h in listOf(169, 336, 720, 2160, 4320)) {
            val p = ForecastCurve.at(f, h * 60.0)!!
            assertEquals(CurveKind.RANGE_ONLY, p.kind)
            assertTrue(p.price == null && p.pUp == null && p.changePct == null)
            assertTrue(p.low < 100.0 && p.high > 100.0)
            assertTrue(p.high - p.low > prevW)
            prevW = p.high - p.low
        }
        // continuous with the last model band (same half width at 168 h)
        val a = ForecastCurve.at(f, 168 * 60.0)!!
        val b = ForecastCurve.at(f, 168 * 60.0 + 1.0)!!
        assertEquals(Math.log(a.high / a.low), Math.log(b.high / b.low), 1e-3)
    }

    @Test
    fun stepsAndSnap() {
        assertEquals(1, ForecastCurve.stepMinutes("1m"))
        assertEquals(1440, ForecastCurve.stepMinutes("1D"))
        assertEquals(15, ForecastCurve.snap(14.0, 15, 600))
        assertEquals(15, ForecastCurve.snap(1.0, 15, 600))
        assertEquals(600, ForecastCurve.snap(9999.0, 15, 600))
        assertEquals(600, ForecastCurve.snap(100.0, 1440, 600))
        assertEquals(7, ForecastCurve.snap(7.4, 1, 600))
    }
}
