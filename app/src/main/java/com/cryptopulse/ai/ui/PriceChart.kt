package com.cryptopulse.ai.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.cryptopulse.ai.data.ChartCandle
import com.cryptopulse.ai.engine.Analysis
import com.cryptopulse.ai.engine.CurveKind
import com.cryptopulse.ai.engine.ForecastCurve
import com.cryptopulse.ai.engine.Forecast
import com.cryptopulse.ai.engine.Indicators
import com.cryptopulse.ai.engine.Predictor
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sqrt

private sealed interface Sel
private data class PastSel(val i: Int) : Sel
private data class FutureSel(val minutes: Double) : Sel

/**
 * TradingView-style line chart: price line with gradient, forecast zone on the right,
 * volume and MACD panes. Tap or drag on the chart to read any point.
 */
@Composable
fun PriceChart(
    candles: List<ChartCandle>,
    forecasts: List<Forecast>?,
    refPrice: Double?,
    interval: String,
    /** Extent of the forecast zone in hours. */
    rangeHours: Int,
    /** Forecast cursor in minutes after the anchor (0 = none); moved by ◀ ▶ or by dragging. */
    cursorMin: Int,
    /** Unix seconds of the model's anchor (close of the last closed 1h candle). */
    anchorT: Long,
    onCursor: (Double) -> Unit,
    onClearCursor: () -> Unit,
) {
    val tm = rememberTextMeasurer()
    var pastSel by remember(candles.size, forecasts) { mutableStateOf<PastSel?>(null) }
    LaunchedEffect(cursorMin) { if (cursorMin > 0) pastSel = null }
    val n = candles.size
    val fc = forecasts.orEmpty()
    val rangeMin = rangeHours * 60
    val sel: Sel? = pastSel ?: if (cursorMin > 0 && fc.isNotEmpty()) FutureSel(cursorMin.toDouble()) else null
    fun choose(p: Float, w: Float, axisPx: Float, tap: Boolean) {
        when (val h = hit(p, w, n, fc.isNotEmpty(), rangeMin, axisPx)) {
            is FutureSel -> { pastSel = null; onCursor(h.minutes) }
            is PastSel -> { pastSel = h; onClearCursor() }
            null -> { pastSel = null; if (tap) onClearCursor() }
        }
    }

    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
        Canvas(
            Modifier
                .fillMaxWidth()
                .height(430.dp)
                .pointerInput(n, fc, rangeMin, interval) {
                    detectTapGestures { p ->
                        if (sel != null && p.y > size.height * 0.95f) { pastSel = null; onClearCursor() }
                        else choose(p.x, size.width.toFloat(), 58.dp.toPx(), true)
                    }
                }
                .pointerInput(n, fc, rangeMin, interval) {
                    detectHorizontalDragGestures(
                        onDragStart = { p -> choose(p.x, size.width.toFloat(), 58.dp.toPx(), false) },
                        onHorizontalDrag = { ch, _ -> choose(ch.position.x, size.width.toFloat(), 58.dp.toPx(), false) },
                    )
                },
        ) {
            if (n < 2) return@Canvas
            drawChart(tm, candles, fc, refPrice, interval, sel, rangeMin, anchorT)
        }
    }
}

private fun hit(x: Float, width: Float, n: Int, hasForecast: Boolean, rangeMin: Int, axisW: Float): Sel? {
    if (n < 2) return null
    val plotW = width - axisW
    val pastW = if (hasForecast) plotW * 0.70f else plotW
    if (hasForecast && x > pastW + 4f) {
        // continuous: any minute of the range; the view model snaps it to the chosen interval
        return FutureSel(minToValue(x, pastW, plotW, rangeMin))
    }
    val i = ((x / pastW) * (n - 1)).roundToInt().coerceIn(0, n - 1)
    return PastSel(i)
}

/** Time axis nodes: now, then each chip range up to the selected one — equally spaced, like the model's own points. */
private val AXIS_HOURS = intArrayOf(1, 3, 6, 12, 24, 72, 168, 336, 720, 2160, 4320)

private fun axisNodes(rangeMin: Int): DoubleArray {
    val l = ArrayList<Double>()
    l += 0.0
    for (h in AXIS_HOURS) if (h * 60 <= rangeMin) l += h * 60.0
    if (l.size == 1) l += rangeMin.toDouble()
    return l.toDoubleArray()
}

private fun futureX(minutes: Double, rangeMin: Int, pastW: Float, plotW: Float): Float {
    val nd = axisNodes(rangeMin)
    val m = minutes.coerceIn(0.0, nd.last())
    var i = 0
    while (i < nd.size - 2 && m >= nd[i + 1]) i++
    val frac = if (nd[i + 1] > nd[i]) (m - nd[i]) / (nd[i + 1] - nd[i]) else 0.0
    val pos = ((i + frac) / (nd.size - 1)).toFloat()
    return pastW + pos * (plotW - pastW - 8f)
}

private fun minToValue(x: Float, pastW: Float, plotW: Float, rangeMin: Int): Double {
    val nd = axisNodes(rangeMin)
    val pos = ((x - pastW) / (plotW - pastW - 8f)).coerceIn(0f, 1f).toDouble() * (nd.size - 1)
    val i = pos.toInt().coerceAtMost(nd.size - 2)
    return nd[i] + (pos - i) * (nd[i + 1] - nd[i])
}

private fun spanText(hours: Int): String = when {
    hours < 72 -> Fmt.hours(hours)
    hours < 24 * 14 -> "${hours / 24} أيام"
    hours < 24 * 60 -> "${hours / 24 / 7} أسابيع"
    else -> "${hours / 24 / 30} أشهر"
}

fun minutesText(m: Double): String {
    val mi = m.roundToInt()
    return when {
        mi < 60 -> "$mi دقيقة"
        mi < 1440 -> { val h = mi / 60; val r = mi % 60; if (r == 0) Fmt.hours(h) else "${Fmt.hours(h)} و$r د" }
        else -> { val d = mi / 1440; val r = (mi % 1440) / 60; if (r == 0) "$d يوم" else "$d يوم و${r}س" }
    }
}

private fun DrawScope.drawChart(
    tm: TextMeasurer,
    cc: List<ChartCandle>,
    fc: List<Forecast>,
    refPrice: Double?,
    interval: String,
    sel: Sel?,
    rangeMin: Int,
    anchorT: Long,
) {
    val n = cc.size
    val axisW = 58.dp.toPx()
    val W = size.width
    val plotW = W - axisW
    val pastW = if (fc.isNotEmpty()) plotW * 0.70f else plotW
    val priceTop = 8.dp.toPx()
    val priceBot = 262.dp.toPx()
    val volTop = 278.dp.toPx()
    val volBot = 322.dp.toPx()
    val macdTop = 338.dp.toPx()
    val macdBot = 398.dp.toPx()
    val small = TextStyle(fontSize = 9.sp, color = C.Muted)

    val c = DoubleArray(n) { cc[it].c.c }
    var lo = Double.MAX_VALUE
    var hi = -Double.MAX_VALUE
    for (x in cc) { lo = min(lo, x.c.l); hi = max(hi, x.c.h) }
    // the vertical scale must contain the whole visible forecast band (up to the model's 7 days)
    if (fc.isNotEmpty()) {
        val upTo = min(rangeMin, ForecastCurve.MODEL_MAX_HOURS * 60).toDouble()
        for (j in 0..40) {
            val q = ForecastCurve.at(fc, upTo * j / 40) ?: continue
            lo = min(lo, q.low); hi = max(hi, q.high)
        }
    }
    refPrice?.let { if (it > 0) { lo = min(lo, it); hi = max(hi, it) } }
    val pad = (hi - lo) * 0.06 + hi * 1e-9
    lo -= pad; hi += pad
    fun y(v: Double) = (priceBot - (v - lo) / (hi - lo) * (priceBot - priceTop)).toFloat()
    fun x(i: Int) = i.toFloat() / (n - 1) * pastW

    // grid + price axis
    for (g in 0..4) {
        val v = lo + (hi - lo) * (g + 0.5) / 5
        val yy = y(v)
        drawLine(C.Border.copy(alpha = 0.6f), Offset(0f, yy), Offset(plotW, yy), 1f)
        text(tm, Fmt.price(v), W - 4.dp.toPx(), yy - 6.dp.toPx(), small, alignEnd = true)
    }

    val up = c.last() >= c.first()
    val lineColor = if (up) C.Up else C.Down

    // past line + gradient
    val path = Path()
    for (i in 0 until n) if (i == 0) path.moveTo(x(i), y(c[i])) else path.lineTo(x(i), y(c[i]))
    val fill = Path().apply { addPath(path); lineTo(x(n - 1), priceBot); lineTo(0f, priceBot); close() }
    drawPath(fill, Brush.verticalGradient(listOf(lineColor.copy(alpha = 0.28f), Color.Transparent), priceTop, priceBot))
    drawPath(path, lineColor, style = Stroke(width = 1.6.dp.toPx(), join = StrokeJoin.Round))

    // reference price (24 h ago)
    refPrice?.let { rp ->
        if (rp > 0) {
            val yy = y(rp)
            drawLine(C.Muted, Offset(0f, yy), Offset(plotW, yy), 1f, pathEffect = PathEffect.dashPathEffect(floatArrayOf(3f, 6f)))
            text(tm, "قبل 24س", 4.dp.toPx(), yy - 13.dp.toPx(), small)
        }
    }

    // forecast zone
    if (fc.isNotEmpty()) {
        drawRect(C.Forecast.copy(alpha = 0.04f), Offset(pastW, priceTop), Size(plotW - pastW, priceBot - priceTop))
        drawLine(C.Border, Offset(pastW, priceTop), Offset(pastW, macdBot), 1.5f)
        val anchor = fc[0].priceNow
        val ref = fc.lastOrNull { it.hours <= 24 } ?: fc.last()
        val fColor = when {
            abs(kotlin.math.ln(ref.expectedPrice / anchor)) < ref.thresholdLog * 0.5 -> C.Forecast
            ref.expectedPrice > anchor -> C.Up
            else -> C.Down
        }
        val nodes = axisNodes(rangeMin)
        val samples = ArrayList<com.cryptopulse.ai.engine.CurvePoint>()
        for (g in 0 until nodes.size - 1) for (q in 0..12) {
            if (g > 0 && q == 0) continue
            val m = nodes[g] + (nodes[g + 1] - nodes[g]) * q / 12
            val base = ForecastCurve.at(fc, m)!!
            if (base.kind == com.cryptopulse.ai.engine.CurveKind.RANGE_ONLY || nodes[g + 1] > ForecastCurve.MODEL_MAX_HOURS * 60) {
                samples += base
            } else {
                // inside the model's 7 days the band runs straight between the model's own points, as before
                val a0 = if (g == 0) null else fc.firstOrNull { it.hours * 60.0 == nodes[g] }
                val b0 = fc.firstOrNull { it.hours * 60.0 == nodes[g + 1] }
                val t = q / 12.0
                if (b0 == null) samples += base else {
                    val lo0 = a0?.lowPrice ?: anchor; val hi0 = a0?.highPrice ?: anchor; val e0 = a0?.expectedPrice ?: anchor
                    samples += base.copy(
                        price = e0 + (b0.expectedPrice - e0) * t,
                        low = lo0 + (b0.lowPrice - lo0) * t,
                        high = hi0 + (b0.highPrice - hi0) * t,
                    )
                }
            }
        }
        val modelEnd = ForecastCurve.MODEL_MAX_HOURS * 60
        clipRect(pastW, priceTop, plotW, priceBot) {
            // 80% range band (statistical range beyond 7 days)
            val band = Path()
            samples.forEachIndexed { j, p ->
                val xx = futureX(p.minutes, rangeMin, pastW, plotW)
                if (j == 0) band.moveTo(xx, y(p.high)) else band.lineTo(xx, y(p.high))
            }
            for (j in samples.indices.reversed()) band.lineTo(futureX(samples[j].minutes, rangeMin, pastW, plotW), y(samples[j].low))
            band.close()
            drawPath(band, C.Forecast.copy(alpha = 0.10f))
            // decorative line through the real model points (≤ 7 days), same look as before
            val pts = ArrayList<Pair<Double, Double>>()
            pts += pastW.toDouble() to anchor
            fc.forEach { f -> if (f.hours * 60 <= rangeMin) pts += futureX(f.hours * 60.0, rangeMin, pastW, plotW).toDouble() to f.expectedPrice }
            val lastPt = samples.lastOrNull { it.price != null }
            if (lastPt != null && lastPt.minutes < modelEnd && futureX(lastPt.minutes, rangeMin, pastW, plotW).toDouble() > pts.last().first + 1.0) {
                pts += futureX(lastPt.minutes, rangeMin, pastW, plotW).toDouble() to lastPt.price!!
            }
            if (pts.size >= 2) {
                val sigma = abs(fc[0].highPrice - fc[0].lowPrice) / 2.56 / sqrt(14.0) * 0.8
                val deco = Analysis.decorativePath(pts, sigma, 14, (anchor * 1000).toLong())
                val fp = Path()
                deco.forEachIndexed { i, (px, pv) -> if (i == 0) fp.moveTo(px.toFloat(), y(pv)) else fp.lineTo(px.toFloat(), y(pv)) }
                val ff = Path().apply { addPath(fp); lineTo(deco.last().first.toFloat(), priceBot); lineTo(pastW, priceBot); close() }
                drawPath(ff, Brush.verticalGradient(listOf(fColor.copy(alpha = 0.22f), Color.Transparent), priceTop, priceBot))
                drawPath(fp, fColor, style = Stroke(width = 1.3.dp.toPx(), join = StrokeJoin.Round))
            }
            // beyond the model: dashed flat line at the current price, no direction
            if (rangeMin > modelEnd) {
                val x0 = futureX(modelEnd.toDouble(), rangeMin, pastW, plotW)
                drawLine(C.Muted, Offset(x0, y(anchor)), Offset(plotW, y(anchor)), 1.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(6f, 6f)))
                drawLine(C.Muted, Offset(x0, priceTop), Offset(x0, priceBot), 1f, pathEffect = PathEffect.dashPathEffect(floatArrayOf(2f, 6f)))
            }
            // real model points (exact horizons inside the range)
            fc.forEach { f ->
                if (f.hours * 60 <= rangeMin) {
                    val pt = Offset(futureX(f.hours * 60.0, rangeMin, pastW, plotW), y(f.expectedPrice))
                    drawCircle(Color.White, 3.5.dp.toPx(), pt)
                    drawCircle(fColor, 3.5.dp.toPx(), pt, style = Stroke(1.5.dp.toPx()))
                }
            }
        }
        text(tm, "التوقع", pastW + 4.dp.toPx(), priceTop, TextStyle(fontSize = 10.sp, color = C.Forecast, fontWeight = FontWeight.Bold))
        val note = if (rangeMin > ForecastCurve.MODEL_MAX_HOURS * 60) "○ نقاط النموذج · بعد 7 أيام: نطاق فقط" else "○ = نقاط النموذج الحقيقية"
        text(tm, note, pastW + 4.dp.toPx(), priceTop + 13.dp.toPx(), TextStyle(fontSize = 8.sp, color = C.Muted))
        text(tm, "+" + spanText(rangeMin / 60), plotW - 10.dp.toPx(), macdBot + 6.dp.toPx(), TextStyle(fontSize = 9.sp, color = C.Forecast), alignEnd = true)
    }

    // current price tag
    val last = c.last()
    drawCircle(lineColor, 3.dp.toPx(), Offset(x(n - 1), y(last)))
    priceTag(tm, Fmt.price(last), null, y(last), W, axisW, lineColor)

    // volume
    var vmax = 0.0
    for (k in cc) vmax = max(vmax, k.c.v)
    val bw = max(1f, pastW / n * 0.7f)
    text(tm, "الحجم", 2.dp.toPx(), volTop - 13.dp.toPx(), small)
    if (vmax > 0) for (i in 0 until n) {
        val k = cc[i].c
        val hgt = (k.v / vmax * (volBot - volTop)).toFloat()
        drawRect(if (k.c >= k.o) C.Up.copy(alpha = 0.7f) else C.Down.copy(alpha = 0.7f), Offset(x(i) - bw / 2, volBot - hgt), Size(bw, hgt))
    }

    // MACD(12,26,9)
    val e12 = Indicators.ema(c, 12)
    val e26 = Indicators.ema(c, 26)
    val macd = DoubleArray(n) { e12[it] - e26[it] }
    val sig = Indicators.ema(macd, 9)
    var mm = 1e-12
    for (i in 0 until n) mm = max(mm, max(abs(macd[i]), abs(sig[i])))
    val mid = (macdTop + macdBot) / 2
    fun my(v: Double) = (mid - v / mm * (macdBot - macdTop) / 2).toFloat()
    text(tm, "MACD(12,26,9)", 2.dp.toPx(), macdTop - 13.dp.toPx(), small)
    for (i in 0 until n) {
        val hv = macd[i] - sig[i]
        val yy = my(hv)
        drawRect(if (hv >= 0) C.Up.copy(alpha = 0.5f) else C.Down.copy(alpha = 0.5f),
            Offset(x(i) - bw / 2, min(yy, mid)), Size(bw, abs(yy - mid)))
    }
    val mp = Path(); val sp = Path()
    for (i in 0 until n) {
        if (i == 0) { mp.moveTo(x(i), my(macd[i])); sp.moveTo(x(i), my(sig[i])) } else { mp.lineTo(x(i), my(macd[i])); sp.lineTo(x(i), my(sig[i])) }
    }
    drawPath(mp, Color(0xFFE8368F), style = Stroke(1.2.dp.toPx()))
    drawPath(sp, Color(0xFF8B3FD6), style = Stroke(1.2.dp.toPx()))

    // time labels
    val tl = TextStyle(fontSize = 9.sp, color = C.Muted)
    val pat = when (interval) { "1m", "15m" -> "HH:mm"; "1h", "4h" -> "MM/dd HH:mm"; else -> "yy/MM/dd" }
    for (q in 0..2) {
        val i = (n - 1) * q / 3
        text(tm, Fmt.time(cc[i].c.t, pat), x(i) + 2f, macdBot + 6.dp.toPx(), tl)
    }
    text(tm, "الآن", pastW - 22.dp.toPx(), macdBot + 6.dp.toPx(), TextStyle(fontSize = 9.sp, color = C.Text))

    // selection crosshair + tooltip
    when (sel) {
        is PastSel -> {
            val i = sel.i.coerceIn(0, n - 1)
            val k = cc[i].c
            val xx = x(i); val yy = y(k.c)
            crosshair(xx, yy, plotW, macdBot)
            priceTag(tm, Fmt.price(k.c), Fmt.pct((k.c / last - 1) * 100), yy, W, axisW, C.Text)
            val ch = k.c - k.o
            val col = changeColor(ch)
            val rows = listOf(
                "الافتتاح" to (Fmt.price(k.o) to C.Text), "الأعلى" to (Fmt.price(k.h) to C.Text),
                "الأدنى" to (Fmt.price(k.l) to C.Text), "الإغلاق" to (Fmt.price(k.c) to C.Text),
                "التغير" to ((if (ch > 0) "+" else "") + Fmt.price(ch) to col),
                "نسبة التغير" to (Fmt.pct(ch / k.o * 100) to col),
                "السعة" to (Fmt.pct((k.h - k.l) / k.o * 100, sign = false) to C.Text),
                "الحجم (USDT)" to (Fmt.big(k.v) to C.Text),
                "الحالة" to ((if (cc[i].closed) "شمعة مكتملة" else "شمعة جارية") to C.Muted),
            )
            tooltip(tm, Fmt.time(k.t, if (pat == "yy/MM/dd") "yyyy/MM/dd" else "yyyy/MM/dd HH:mm"), rows, xx, plotW)
        }
            is FutureSel -> {
            val pt = ForecastCurve.at(fc, sel.minutes) ?: return
            val xx = futureX(sel.minutes, rangeMin, pastW, plotW)
            val yv = pt.price ?: fc[0].priceNow
            val yy = y(yv)
            crosshair(xx, yy, plotW, macdBot)
            val clock = Fmt.time(anchorT + (sel.minutes * 60).toLong(), "MM/dd HH:mm")
            val title = "بعد ${minutesText(sel.minutes)}"
            if (pt.kind == CurveKind.RANGE_ONLY) {
                priceTag(tm, Fmt.price(yv), null, yy, W, axisW, C.Muted)
                val rows = listOf(
                    "الوقت" to (clock to C.Text),
                    "أعلى محتمل (80%)" to (Fmt.price(pt.high) to C.Text),
                    "أدنى محتمل (80%)" to (Fmt.price(pt.low) to C.Text),
                    "اتجاه / سعر متوقع" to ("لا يوجد" to C.Muted),
                    "النوع" to ("نطاق إحصائي فقط" to C.WarnText),
                    "السبب" to ("أبعد من 7 أيام" to C.Muted),
                )
                tooltip(tm, title, rows, xx, plotW)
            } else {
                val price = pt.price ?: yv
                val chg = pt.changePct ?: 0.0
                priceTag(tm, Fmt.price(price), Fmt.pct(chg), yy, W, axisW, C.Text)
                val p = Predictor.percents(pt.pDown ?: 0.0, pt.pSide ?: 0.0, pt.pUp ?: 0.0)
                val rows = ArrayList<Pair<String, Pair<String, Color>>>()
                rows += "الوقت" to (clock to C.Text)
                rows += "السعر المتوقع" to (Fmt.price(price) to C.Text)
                rows += "التغير المتوقع" to (Fmt.pct(chg) to changeColor(chg))
                rows += "أعلى محتمل (80%)" to (Fmt.price(pt.high) to C.Text)
                rows += "أدنى محتمل (80%)" to (Fmt.price(pt.low) to C.Text)
                rows += "صعود" to ("${p[2]}%" to C.Up)
                rows += "جانبي" to ("${p[1]}%" to C.Side)
                rows += "هبوط" to ("${p[0]}%" to C.Down)
                if (pt.kind == CurveKind.MODEL) {
                    val f = fc.first { kotlin.math.abs(it.hours * 60.0 - sel.minutes) < 0.5 }
                    rows += "دقة توقعات مشابهة" to (confidenceText(f) to C.Text)
                    if (!hasEdge(f)) rows += "الإشارة" to ("لا إشارة موثوقة" to C.Muted)
                } else {
                    rows += "النوع" to ("مستنبط بين نقطتين" to C.WarnText)
                }
                tooltip(tm, title, rows, xx, plotW)
            }
        }
        null -> {}
    }
}

/**
 * True only when the walk-forward test showed this horizon beating the plain "always guess the most
 * common class" baseline. Unknown (< 0) counts as no proven edge only if the test ran and failed.
 */
fun hasEdge(f: Forecast): Boolean = f.validationAccuracy < 0 || f.validationAccuracy > f.validationBaseline

fun confidenceText(f: Forecast): String =
    if (f.historicalAccuracy < 0 || f.historicalCount < 30) "غير كافية" else "${(f.historicalAccuracy * 100).roundToInt()}%"

private fun DrawScope.crosshair(x: Float, y: Float, plotW: Float, bottom: Float) {
    val dash = PathEffect.dashPathEffect(floatArrayOf(3f, 6f))
    drawLine(C.Text, Offset(x, 0f), Offset(x, bottom), 1f, pathEffect = dash)
    drawLine(C.Text, Offset(0f, y), Offset(plotW, y), 1f, pathEffect = dash)
    drawCircle(C.Text.copy(alpha = 0.15f), 9.dp.toPx(), Offset(x, y))
    drawCircle(C.Text, 4.dp.toPx(), Offset(x, y))
}

private fun DrawScope.priceTag(tm: TextMeasurer, a: String, b: String?, y: Float, W: Float, axisW: Float, bg: Color) {
    val st = TextStyle(fontSize = 9.sp, color = Color.White, fontWeight = FontWeight.Bold)
    val h = if (b == null) 16.dp.toPx() else 28.dp.toPx()
    drawRoundRect(bg, Offset(W - axisW + 2f, y - h / 2), Size(axisW - 2f, h), CornerRadius(4.dp.toPx()))
    text(tm, a, W - 3.dp.toPx(), y - h / 2 + 2.dp.toPx(), st, alignEnd = true)
    if (b != null) text(tm, b, W - 3.dp.toPx(), y - h / 2 + 14.dp.toPx(), st, alignEnd = true)
}

private fun DrawScope.tooltip(tm: TextMeasurer, title: String, rows: List<Pair<String, Pair<String, Color>>>, atX: Float, plotW: Float) {
    val w = 188.dp.toPx()
    val lh = 15.dp.toPx()
    val h = 26.dp.toPx() + rows.size * lh
    val left = if (atX < plotW / 2) plotW - w - 4.dp.toPx() else 4.dp.toPx()
    val top = 6.dp.toPx()
    drawRoundRect(Color(0xF7F4F5F8), Offset(left, top), Size(w, h), CornerRadius(8.dp.toPx()))
    drawRoundRect(C.Border, Offset(left, top), Size(w, h), CornerRadius(8.dp.toPx()), style = Stroke(1f))
    val pad = 8.dp.toPx()
    text(tm, title, left + w / 2, top + 5.dp.toPx(), TextStyle(fontSize = 10.sp, color = C.Text, fontWeight = FontWeight.Bold), center = true)
    rows.forEachIndexed { i, (k, v) ->
        val yy = top + 22.dp.toPx() + i * lh
        text(tm, k, left + w - pad, yy, TextStyle(fontSize = 9.5.sp, color = C.Muted), alignEnd = true)
        text(tm, v.first, left + pad, yy, TextStyle(fontSize = 9.5.sp, color = v.second))
    }
}

private fun DrawScope.text(tm: TextMeasurer, s: String, x: Float, y: Float, style: TextStyle, alignEnd: Boolean = false, center: Boolean = false) {
    val r = tm.measure(s, style)
    val left = when {
        alignEnd -> x - r.size.width
        center -> x - r.size.width / 2f
        else -> x
    }
    drawText(r, topLeft = Offset(left, y))
}
