package com.cryptopulse.ai.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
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
import kotlin.math.roundToInt

/** Last bar follows the live price. */
private fun withLive(bars: List<Candle>, live: Double?): List<Candle> {
    if (live == null || bars.isEmpty()) return bars
    val l = bars.last()
    return bars.dropLast(1) + Candle(l.t, l.o, maxOf(l.h, live), minOf(l.l, live), live, l.v)
}

/**
 * Line or candle chart. Touch and drag shows a crosshair with price, change since the start of the period
 * and time (like TradingView). [cone] draws the 80% price range of the forecast to the right.
 * Always drawn left-to-right, whatever the layout direction.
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
        var sel by remember(bars) { mutableStateOf<Int?>(null) }
        var widthPx by remember { mutableStateOf(1f) }
        val density = LocalDensity.current
        val future = if (cone != null) n * 0.45f else 0f
        val total = (n - 1).coerceAtLeast(1) + future

        Box(modifier.fillMaxWidth().height(230.dp)) {
            Canvas(
                Modifier.fillMaxSize()
                    .onSizeChanged { widthPx = it.width.toFloat() }
                    .pointerInput(n, future) {
                        awaitEachGesture {
                            val down = awaitFirstDown(requireUnconsumed = false)
                            fun idx(x: Float) = ((x / size.width) * total).roundToInt().coerceIn(0, (n - 1).coerceAtLeast(0))
                            if (n > 1) sel = idx(down.position.x)
                            while (true) {
                                val ev = awaitPointerEvent()
                                val ch = ev.changes.firstOrNull() ?: break
                                if (!ch.pressed) break
                                if (n > 1) sel = idx(ch.position.x)
                                ch.consume()
                            }
                            sel = null
                        }
                    },
            ) {
                if (n < 2) return@Canvas
                var lo = data.minOf { if (candles) it.l else it.c }
                var hi = data.maxOf { if (candles) it.h else it.c }
                if (cone != null) { lo = minOf(lo, cone.lowPrice); hi = maxOf(hi, cone.highPrice) }
                if (hi - lo < 1e-9) { hi += 1.0; lo -= 1.0 }
                val pad = (hi - lo) * 0.06
                lo -= pad; hi += pad
                val w = size.width
                val h = size.height
                fun x(i: Float) = i / total * w
                fun y(p: Double) = h - ((p - lo) / (hi - lo)).toFloat() * h
                val up = data.last().c >= data.first().c
                val col = if (up) C.Up else C.Down

                if (candles) {
                    val bw = (w / total * 0.62f).coerceAtLeast(1f)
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
                        lineTo(x((n - 1).toFloat()), h)
                        lineTo(x(0f), h)
                        close()
                    }
                    drawPath(area, col.copy(alpha = 0.12f))
                    drawPath(line, col, style = Stroke(width = 3f))
                }

                val lastY = y(data.last().c)
                drawLine(col.copy(alpha = 0.7f), Offset(0f, lastY), Offset(x((n - 1).toFloat()), lastY),
                    strokeWidth = 1.5f, pathEffect = PathEffect.dashPathEffect(floatArrayOf(10f, 10f)))
                drawCircle(col, 6f, Offset(x((n - 1).toFloat()), lastY))

                if (cone != null) {
                    val x0 = x((n - 1).toFloat())
                    val y0 = lastY
                    val poly = Path().apply {
                        moveTo(x0, y0); lineTo(w, y(cone.highPrice)); lineTo(w, y(cone.lowPrice)); close()
                    }
                    drawPath(poly, C.Forecast.copy(alpha = 0.16f))
                    drawLine(C.Forecast, Offset(x0, y0), Offset(w, y(cone.highPrice)), strokeWidth = 1.5f)
                    drawLine(C.Forecast, Offset(x0, y0), Offset(w, y(cone.lowPrice)), strokeWidth = 1.5f)
                    if (cone.beatsBaseline) drawLine(C.Forecast, Offset(x0, y0), Offset(w, y(cone.expectedPrice)), strokeWidth = 2.5f)
                }

                sel?.let { i ->
                    val b = data[i]
                    val cx = x(i.toFloat())
                    drawLine(Color(0xFF9AA0AD), Offset(cx, 0f), Offset(cx, h), strokeWidth = 1.5f)
                    drawCircle(Color.White, 9f, Offset(cx, y(b.c)))
                    drawCircle(col, 6f, Offset(cx, y(b.c)))
                }
            }

            val i = sel
            if (i != null && i < n) {
                val b = data[i]
                val first = data.first().c
                val chg = b.c - first
                val pct = chg / first * 100.0
                val cx = i / total * widthPx
                val tipW = with(density) { 150.dp.toPx() }
                val px = (cx - tipW / 2).coerceIn(0f, (widthPx - tipW).coerceAtLeast(0f))
                Box(
                    Modifier.absoluteOffset { IntOffset(px.roundToInt(), 0) }
                        .background(Color.White, RoundedCornerShape(8.dp))
                        .border(1.dp, C.Border, RoundedCornerShape(8.dp))
                        .padding(horizontal = 8.dp, vertical = 4.dp),
                ) {
                    androidx.compose.foundation.layout.Column {
                        Text(
                            Fmt.price(b.c) + "   " + Fmt.pct(pct),
                            fontSize = 12.sp, color = changeColor(chg),
                        )
                        Text(
                            Fmt.time(b.t, if (intraday) "MMM d, HH:mm" else "yyyy/MM/dd"),
                            fontSize = 11.sp, color = C.Muted,
                        )
                    }
                }
            }
        }
    }
}
