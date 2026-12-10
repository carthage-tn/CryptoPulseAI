package com.cryptopulse.ai.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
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
private data class FutureSel(val k: Int) : Sel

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
    onFutureSelected: (Int) -> Unit,
) {
    val tm = rememberTextMeasurer()
    var sel by remember(candles.size, forecasts) { mutableStateOf<Sel?>(null) }
    val n = candles.size
    val fc = forecasts.orEmpty()
    fun choose(v: Sel?) {
        sel = v
        if (v is FutureSel) onFutureSelected(fc[v.k].hours)
    }

    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
        Canvas(
            Modifier
                .fillMaxWidth()
                .height(430.dp)
                .pointerInput(n, fc) {
                    detectTapGestures { p -> choose(if (sel != null && p.y > size.height * 0.95f) null else hit(p.x, size.width.toFloat(), n, fc.size, 58.dp.toPx())) }
                }
                .pointerInput(n, fc) {
                    detectHorizontalDragGestures(
                        onDragStart = { p -> choose(hit(p.x, size.width.toFloat(), n, fc.size, 58.dp.toPx())) },
                        onHorizontalDrag = { ch, _ -> choose(hit(ch.position.x, size.width.toFloat(), n, fc.size, 58.dp.toPx())) },
                    )
                },
        ) {
            if (n < 2) return@Canvas
            drawChart(tm, candles, fc, refPrice, interval, sel)
        }
    }
}

private fun hit(x: Float, width: Float, n: Int, nf: Int, axisW: Float): Sel? {
    if (n < 2) return null
    val plotW = width - axisW
    val pastW = if (nf > 0) plotW * 0.70f else plotW
    if (nf > 0 && x > pastW + 4f) {
        var best = 0
        var bd = Float.MAX_VALUE
        for (k in 0 until nf) {
            val d = abs(futureX(k, nf, pastW, plotW) - x)
            if (d < bd) { bd = d; best = k }
        }
        return FutureSel(best)
    }
    val i = ((x / pastW) * (n - 1)).roundToInt().coerceIn(0, n - 1)
    return PastSel(i)
}

private fun futureX(k: Int, nf: Int, pastW: Float, plotW: Float): Float =
    pastW + (k + 1) * (plotW - pastW - 8f) / nf

private fun DrawScope.drawChart(
    tm: TextMeasurer,
    cc: List<ChartCandle>,
    fc: List<Forecast>,
    refPrice: Double?,
    interval: String,
    sel: Sel?,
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
    for (f in fc) if (f.hours <= 24) { lo = min(lo, min(f.lowPrice, f.expectedPrice)); hi = max(hi, max(f.highPrice, f.expectedPrice)) }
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
        clipRect(pastW, priceTop, plotW, priceBot) {
            // 80% range band
            val band = Path()
            band.moveTo(pastW, y(anchor))
            fc.forEachIndexed { k, f -> band.lineTo(futureX(k, fc.size, pastW, plotW), y(f.highPrice)) }
            for (k in fc.indices.reversed()) band.lineTo(futureX(k, fc.size, pastW, plotW), y(fc[k].lowPrice))
            band.close()
            drawPath(band, C.Forecast.copy(alpha = 0.10f))
            // decorative line through the forecast points
            val pts = ArrayList<Pair<Double, Double>>()
            pts += pastW.toDouble() to anchor
            fc.forEachIndexed { k, f -> pts += futureX(k, fc.size, pastW, plotW).toDouble() to f.expectedPrice }
            val sigma = abs(fc[0].highPrice - fc[0].lowPrice) / 2.56 / sqrt(14.0) * 0.8
            val deco = Analysis.decorativePath(pts, sigma, 14, (anchor * 1000).toLong())
            val fp = Path()
            deco.forEachIndexed { i, (px, pv) -> if (i == 0) fp.moveTo(px.toFloat(), y(pv)) else fp.lineTo(px.toFloat(), y(pv)) }
            val ff = Path().apply { addPath(fp); lineTo(deco.last().first.toFloat(), priceBot); lineTo(pastW, priceBot); close() }
            drawPath(ff, Brush.verticalGradient(listOf(fColor.copy(alpha = 0.22f), Color.Transparent), priceTop, priceBot))
            drawPath(fp, fColor, style = Stroke(width = 1.3.dp.toPx(), join = StrokeJoin.Round))
            fc.forEachIndexed { k, f ->
                val p = Offset(futureX(k, fc.size, pastW, plotW), y(f.expectedPrice))
                drawCircle(Color.White, 3.5.dp.toPx(), p)
                drawCircle(fColor, 3.5.dp.toPx(), p, style = Stroke(1.5.dp.toPx()))
            }
        }
        text(tm, "التوقع", pastW + 4.dp.toPx(), priceTop, TextStyle(fontSize = 10.sp, color = C.Forecast, fontWeight = FontWeight.Bold))
        text(tm, "التعرجات شكلية · التوقع عند ○", pastW + 4.dp.toPx(), priceTop + 13.dp.toPx(), TextStyle(fontSize = 8.sp, color = C.Muted))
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
            val f = fc[sel.k.coerceIn(0, fc.size - 1)]
            val xx = futureX(sel.k, fc.size, pastW, plotW); val yy = y(f.expectedPrice)
            crosshair(xx, yy, plotW, macdBot)
            priceTag(tm, Fmt.price(f.expectedPrice), Fmt.pct(f.expectedChangePct), yy, W, axisW, C.Text)
            val p = Predictor.percents(f.pDown, f.pSide, f.pUp)
            val rows = listOf(
                "السعر المتوقع" to (Fmt.price(f.expectedPrice) to C.Text),
                "التغير المتوقع" to (Fmt.pct(f.expectedChangePct) to changeColor(f.expectedChangePct)),
                "أعلى محتمل (80%)" to (Fmt.price(f.highPrice) to C.Text),
                "أدنى محتمل (80%)" to (Fmt.price(f.lowPrice) to C.Text),
                "صعود" to ("${p[2]}%" to C.Up), "جانبي" to ("${p[1]}%" to C.Side), "هبوط" to ("${p[0]}%" to C.Down),
                "دقة توقعات مشابهة" to (confidenceText(f) to C.Text),
            )
            tooltip(tm, "بعد ${Fmt.hours(f.hours)}", rows, xx, plotW)
        }
        null -> {}
    }
}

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
    val w = 172.dp.toPx()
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
