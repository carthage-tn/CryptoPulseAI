package com.cryptopulse.ai.engine

import kotlin.math.abs
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.sqrt

/**
 * Technical indicators. Each function mirrors ml/engine.py exactly
 * (same formulas, same warm-up rules). Do not change one side alone:
 * the parity test will fail.
 */
object Indicators {

    fun ema(x: DoubleArray, p: Int): DoubleArray {
        val a = 2.0 / (p + 1.0)
        val out = DoubleArray(x.size)
        if (x.isEmpty()) return out
        var e = x[0]
        out[0] = e
        for (i in 1 until x.size) {
            e += a * (x[i] - e)
            out[i] = e
        }
        return out
    }

    fun smaAt(x: DoubleArray, i: Int, p: Int): Double {
        if (i < p - 1) return Double.NaN
        var s = 0.0
        for (j in i - p + 1..i) s += x[j]
        return s / p
    }

    fun stdAt(x: DoubleArray, i: Int, p: Int): Double {
        if (i < p - 1) return Double.NaN
        val m = smaAt(x, i, p)
        var s = 0.0
        for (j in i - p + 1..i) {
            val d = x[j] - m
            s += d * d
        }
        return sqrt(s / p)
    }

    fun rsi(c: DoubleArray, p: Int = 14): DoubleArray {
        val n = c.size
        val out = DoubleArray(n) { Double.NaN }
        if (n <= p) return out
        var g = 0.0
        var l = 0.0
        for (i in 1..p) {
            val d = c[i] - c[i - 1]
            if (d > 0) g += d else l -= d
        }
        var ag = g / p
        var al = l / p
        out[p] = rsiVal(ag, al)
        for (i in p + 1 until n) {
            val d = c[i] - c[i - 1]
            val gi = if (d > 0) d else 0.0
            val li = if (d < 0) -d else 0.0
            ag = (ag * (p - 1) + gi) / p
            al = (al * (p - 1) + li) / p
            out[i] = rsiVal(ag, al)
        }
        return out
    }

    private fun rsiVal(ag: Double, al: Double): Double {
        if (al == 0.0) return if (ag == 0.0) 50.0 else 100.0
        return 100.0 - 100.0 / (1.0 + ag / al)
    }

    fun atr(h: DoubleArray, l: DoubleArray, c: DoubleArray, p: Int = 14): DoubleArray {
        val n = c.size
        val out = DoubleArray(n) { Double.NaN }
        if (n < p) return out
        val tr = DoubleArray(n)
        tr[0] = h[0] - l[0]
        for (i in 1 until n) {
            tr[i] = max(h[i] - l[i], max(abs(h[i] - c[i - 1]), abs(l[i] - c[i - 1])))
        }
        var s = 0.0
        for (i in 0 until p) s += tr[i]
        var a = s / p
        out[p - 1] = a
        for (i in p until n) {
            a = (a * (p - 1) + tr[i]) / p
            out[i] = a
        }
        return out
    }

    fun logReturns(c: DoubleArray): DoubleArray {
        val out = DoubleArray(c.size) { Double.NaN }
        for (i in 1 until c.size) out[i] = ln(c[i] / c[i - 1])
        return out
    }

    fun corrAt(a: DoubleArray, b: DoubleArray, i: Int, p: Int): Double {
        if (i < p - 1) return Double.NaN
        var sa = 0.0
        var sb = 0.0
        for (j in i - p + 1..i) {
            if (a[j].isNaN() || b[j].isNaN()) return Double.NaN
            sa += a[j]; sb += b[j]
        }
        val ma = sa / p
        val mb = sb / p
        var cov = 0.0
        var va = 0.0
        var vb = 0.0
        for (j in i - p + 1..i) {
            val da = a[j] - ma
            val db = b[j] - mb
            cov += da * db; va += da * da; vb += db * db
        }
        if (va == 0.0 || vb == 0.0) return 0.0
        return cov / sqrt(va * vb)
    }

    fun maxOf(x: DoubleArray, from: Int, to: Int): Double {
        var m = x[from]
        for (j in from + 1..to) if (x[j] > m) m = x[j]
        return m
    }

    fun minOf(x: DoubleArray, from: Int, to: Int): Double {
        var m = x[from]
        for (j in from + 1..to) if (x[j] < m) m = x[j]
        return m
    }
}
