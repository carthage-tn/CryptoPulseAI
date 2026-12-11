package com.cryptopulse.ai.ui

import android.graphics.Paint
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.absoluteOffset
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.cryptopulse.ai.engine.Candle
import com.cryptopulse.ai.engine.Forecast
import java.util.Locale
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.log10
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sqrt

/** Last bar follows the live price. */
private fun withLive(bars: List<Candle>, live: Double?): List<Candle> {
    if (live == null || bars.isEmpty()) return bars
    val l = bars.last()
    return bars.dropLast(1) + Candle(l.t, l.o, maxOf(l.h, live), minOf(l.l, live), live, l.v)
}

private fun niceStep(raw: Double): Double {
    if (raw <= 0.0 || raw.isNaN()) return 1.0
    val e = floor(log10(raw))
    val f = raw / 10.0.pow(e)
    val nf = if (f < 1.5) 1.0 else if (f < 3.5) 2.0 else if (f < 7.5) 5.0 else 10.0
    return nf * 10.0.pow(e)
}

private fun DrawScope.label(
    s: String, x: Float, y: Float, size: Float, color: Color,
    align: Paint.Align = Paint.Align.LEFT, bold: Boolean = false,
) {
    val p = Paint(Paint.ANTI_ALIAS_FLAG)
    p.textSize = size
    p.color = color.toArgb()
    p.textAlign = align
    p.isFakeBoldText = bold
    drawContext.canvas.nativeCanvas.drawText(s, x, y, p)
}

/** Calendar seconds per trading day (5 of 7 days are trading days). */
private const val CAL_PER_TRADING = 1.4

/**
 * Line or candle chart with a price axis on the right and dates below (like TradingView).
 * Touch and drag shows a crosshair with price, change since the start and time. When [cone] is given, the
 * 80% price range of the forecast is drawn to the right and the crosshair can be dragged into it to read
 * the range at a future date. Always drawn left-to-right, whatever the layout direction.
 */
@Composable
fun PriceChart(
    bars: List<Candle>,
    candles: Boolean,
    live: Double?,
    cone: Forecast?,
    intraday: Boolean,
    modifier: Modifier = Modifier,
) {
    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
        val data = remember(bars, live) { withLive(bars, live) }
        val n = data.size
        // position of the finger in chart units: 0..n-1 are bars, n-1..total is the forecast area
        var pos by remember(bars) { mutableStateOf<Float?>(null) }
        var widthPx by remember { mutableStateOf(1f) }
        val density = LocalDensity.current
        val rpPx = with(density) { 54.dp.toPx() }
        val future = if (cone != null && n > 1) n * 0.45f else 0f
        val total = (n - 1).coerceAtLeast(1) + future
        val base = data.lastOrNull()?.c ?: 0.0
        val rHi = if (cone != null && cone.priceNow > 0.0) cone.highPrice / cone.priceNow else 1.0
        val rLo = if (cone != null && cone.priceNow > 0.0) cone.lowPrice / cone.priceNow else 1.0
        val rEx = if (cone != null && cone.priceNow > 0.0) cone.expectedPrice / cone.priceNow else 1.0
        // the range widens with the square root of time, so the cone is curved
        fun hiAt(f: Float) = base * rHi.pow(sqrt(f.toDouble()))
        fun loAt(f: Float) = base * rLo.pow(sqrt(f.toDouble()))
        fun futureTime(f: Float): Long =
            (data.lastOrNull()?.t ?: 0L) + (f * (cone?.days ?: 0) * CAL_PER_TRADING * 86400.0).toLong()

        Box(modifier.fillMaxWidth().height(250.dp)) {
            Canvas(
                Modifier.fillMaxSize()
                    .onSizeChanged { widthPx = it.width.toFloat() }
                    .pointerInput(n, future) {
                        awaitEachGesture {
                            val down = awaitFirstDown(requireUnconsumed = false)
                            val pw = (size.width - rpPx).coerceAtLeast(1f)
                            fun at(x: Float) = ((x / pw) * total).coerceIn(0f, total)
                            if (n > 1) pos = at(down.position.x)
                            while (true) {
                                val ev = awaitPointerEvent()
                                val ch = ev.changes.firstOrNull() ?: break
                                if (!ch.pressed) break
                                if (n > 1) pos = at(ch.position.x)
                                ch.consume()
                            }
                            pos = null
                        }
                    },
            ) {
                if (n < 2) return@Canvas
                var lo = data.minOf { if (candles) it.l else it.c }
                var hi = data.maxOf { if (candles) it.h else it.c }
                if (cone != null) { lo = minOf(lo, base * rLo); hi = maxOf(hi, base * rHi) }
                if (hi - lo < 1e-9) { hi += 1.0; lo -= 1.0 }
                val pad = (hi - lo) * 0.06
                lo -= pad; hi += pad
                val pw = size.width - rpPx
                val ph = size.height - 22.dp.toPx()
                val ts = 10.sp.toPx()
                fun x(i: Float) = i / total * pw
                fun y(p: Double) = ph - ((p - lo) / (hi - lo)).toFloat() * ph
                val up = data.last().c >= data.first().c
                val col = if (up) C.Up else C.Down

                // ---- price axis (right) with light grid lines
                val step = niceStep((hi - lo) / 4.0)
                val decimals = (-floor(log10(step))).toInt().coerceIn(0, 4)
                var tick = ceil(lo / step) * step
                while (tick < hi) {
                    val yy = y(tick)
                    drawLine(C.Border.copy(alpha = 0.6f), Offset(0f, yy), Offset(pw, yy), strokeWidth = 1f)
                    label(String.format(Locale.US, "%.${decimals}f", tick), pw + 6.dp.toPx(), yy + ts / 3, ts, C.Muted)
                    tick += step
                }

                // ---- dates (bottom)
                val span = data.last().t - data.first().t
                val pat = when {
                    intraday && span <= 2 * 86400L -> "HH:mm"
                    intraday -> "MMM d"
                    span > 400L * 86400L -> "yyyy/MM"
                    else -> "MM/dd"
                }
                for (k in 1..4) {
                    val i = ((n - 1) * (k / 5f)).toInt().coerceIn(0, n - 1)
                    label(Fmt.time(data[i].t, pat), x(i.toFloat()), ph + 16.dp.toPx(), ts, C.Muted, Paint.Align.CENTER)
                }
                if (cone != null) {
                    label("≈" + Fmt.time(futureTime(1f), "yyyy/MM/dd"), pw, ph + 16.dp.toPx(), ts, C.Forecast, Paint.Align.RIGHT)
                }

                if (candles) {
                    val bw = (pw / total * 0.62f).coerceAtLeast(1f)
                    data.forEachIndexed { i, b ->
                        val c = if (b.c >= b.o) C.Up else C.Down
                        val cx = x(i.toFloat())
                        drawLine(c, Offset(cx, y(b.h)), Offset(cx, y(b.l)), strokeWidth = 1.2f)
                        val top = y(maxOf(b.o, b.c))
                        val bot = y(minOf(b.o, b.c))
                        drawRect(c, Offset(cx - bw / 2, top), Size(bw, (bot - top).coerceAtLeast(1.5f)))
                    }
                } else {
                    val line = Path()
                    data.forEachIndexed { i, b ->
                        if (i == 0) line.moveTo(x(0f), y(b.c)) else line.lineTo(x(i.toFloat()), y(b.c))
                    }
                    val area = Path().apply {
                        addPath(line)
                        lineTo(x((n - 1).toFloat()), ph)
                        lineTo(x(0f), ph)
                        close()
                    }
                    drawPath(area, col.copy(alpha = 0.12f))
                    drawPath(line, col, style = Stroke(width = 3f))
                }

                // ---- last price: dashed line + tag on the axis
                val lastY = y(data.last().c)
                drawLine(col.copy(alpha = 0.7f), Offset(0f, lastY), Offset(pw, lastY),
                    strokeWidth = 1.5f, pathEffect = PathEffect.dashPathEffect(floatArrayOf(10f, 10f)))
                drawCircle(col, 6f, Offset(x((n - 1).toFloat()), lastY))

                // ---- forecast cone
                if (cone != null) {
                    val x0 = x((n - 1).toFloat())
                    val steps = 40
                    val ups = (1..steps).map { k -> val f = k / steps.toFloat(); Offset(x((n - 1) + future * f), y(hiAt(f))) }
                    val dns = (1..steps).map { k -> val f = k / steps.toFloat(); Offset(x((n - 1) + future * f), y(loAt(f))) }
                    val poly = Path().apply {
                        moveTo(x0, lastY)
                        ups.forEach { lineTo(it.x, it.y) }
                        dns.reversed().forEach { lineTo(it.x, it.y) }
                        close()
                    }
                    drawPath(poly, C.Forecast.copy(alpha = 0.16f))
                    val upLine = Path().apply { moveTo(x0, lastY); ups.forEach { lineTo(it.x, it.y) } }
                    val dnLine = Path().apply { moveTo(x0, lastY); dns.forEach { lineTo(it.x, it.y) } }
                    drawPath(upLine, C.Forecast, style = Stroke(width = 1.5f))
                    drawPath(dnLine, C.Forecast, style = Stroke(width = 1.5f))
                    if (cone.beatsBaseline) {
                        drawLine(C.Forecast, Offset(x0, lastY), Offset(pw, y(base * rEx)), strokeWidth = 2.5f)
                    }
                }

                // price tag on the axis (drawn last so nothing covers it)
                val tagW = rpPx - 4.dp.toPx()
                val tagH = 18.dp.toPx()
                drawRoundRect(col, Offset(pw + 2.dp.toPx(), lastY - tagH / 2), Size(tagW, tagH), CornerRadius(4.dp.toPx()))
                label(Fmt.price(data.last().c), pw + 2.dp.toPx() + tagW / 2, lastY + ts / 3, ts * 0.95f, Color.White,
                    Paint.Align.CENTER, bold = true)

                // ---- crosshair
                pos?.let { p ->
                    val grey = Color(0xFF9AA0AD)
                    if (future == 0f || p <= (n - 1) + 0.5f) {
                        val i = p.roundToInt().coerceIn(0, n - 1)
                        val b = data[i]
                        val cx = x(i.toFloat())
                        drawLine(grey, Offset(cx, 0f), Offset(cx, ph), strokeWidth = 1.5f)
                        drawCircle(Color.White, 9f, Offset(cx, y(b.c)))
                        drawCircle(col, 6f, Offset(cx, y(b.c)))
                    } else {
                        val f = ((p - (n - 1)) / future).coerceIn(0f, 1f)
                        val cx = x((n - 1) + future * f)
                        drawLine(grey, Offset(cx, 0f), Offset(cx, ph), strokeWidth = 1.5f)
                        for (v in listOf(hiAt(f), loAt(f))) {
                            drawCircle(Color.White, 9f, Offset(cx, y(v)))
                            drawCircle(C.Forecast, 6f, Offset(cx, y(v)))
                        }
                    }
                }
            }

            val p = pos
            if (p != null && n > 1) {
                val pwPx = (widthPx - rpPx).coerceAtLeast(1f)
                val inFuture = future > 0f && p > (n - 1) + 0.5f
                val tipW = with(density) { 168.dp.toPx() }
                val cxPx: Float
                val l1: String
                val l2: String
                val c1: Color
                var l3: String? = null
                if (!inFuture) {
                    val i = p.roundToInt().coerceIn(0, n - 1)
                    val b = data[i]
                    val chg = b.c - data.first().c
                    cxPx = i / total * pwPx
                    l1 = Fmt.price(b.c) + "   " + Fmt.pct(chg / data.first().c * 100.0)
                    l2 = Fmt.time(b.t, if (intraday) "MMM d, HH:mm" else "yyyy/MM/dd")
                    c1 = changeColor(chg)
                } else {
                    val f = ((p - (n - 1)) / future).coerceIn(0f, 1f)
                    cxPx = ((n - 1) + future * f) / total * pwPx
                    l1 = Fmt.price(loAt(f)) + " — " + Fmt.price(hiAt(f))
                    l2 = "≈ " + Fmt.time(futureTime(f), "yyyy/MM/dd") + " · نطاق 80%"
                    l3 = "توقع وليس ضماناً"
                    c1 = C.Forecast
                }
                val px = (cxPx - tipW / 2).coerceIn(0f, (widthPx - tipW).coerceAtLeast(0f))
                Box(
                    Modifier.absoluteOffset { IntOffset(px.roundToInt(), 0) }
                        .background(Color.White, RoundedCornerShape(8.dp))
                        .border(1.dp, C.Border, RoundedCornerShape(8.dp))
                        .padding(horizontal = 8.dp, vertical = 4.dp),
                ) {
                    Column {
                        Text(l1, fontSize = 12.sp, color = c1)
                        Text(l2, fontSize = 11.sp, color = C.Muted)
                        l3?.let { Text(it, fontSize = 10.sp, color = C.Muted) }
                    }
                }
            }
        }
    }
}
