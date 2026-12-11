package com.cryptopulse.ai.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.dp
import com.cryptopulse.ai.engine.Candle
import com.cryptopulse.ai.engine.Forecast

/**
 * Last year of daily closes (left to right = oldest to newest) and, when [f] is given,
 * the probable-range cone (80%) to the right. The chart is drawn left-to-right regardless of RTL layout.
 */
@Composable
fun PriceChart(bars: List<Candle>, f: Forecast?, modifier: Modifier = Modifier) {
    val closes = bars.takeLast(252).map { it.c }
    Canvas(modifier.fillMaxWidth().height(190.dp)) {
        if (closes.size < 2) return@Canvas
        val future = if (f != null) (closes.size * 0.45f) else 0f
        val total = closes.size - 1 + future
        var lo = closes.min()
        var hi = closes.max()
        if (f != null) { lo = minOf(lo, f.lowPrice); hi = maxOf(hi, f.highPrice) }
        val pad = (hi - lo) * 0.06
        lo -= pad; hi += pad
        val w = size.width
        val h = size.height
        fun x(i: Float) = i / total * w
        fun y(p: Double) = (h - ((p - lo) / (hi - lo)).toFloat() * h)

        val path = Path()
        closes.forEachIndexed { i, p ->
            if (i == 0) path.moveTo(x(0f), y(p)) else path.lineTo(x(i.toFloat()), y(p))
        }
        drawPath(path, C.Blue, style = Stroke(width = 2.5f))

        if (f != null) {
            val x0 = x((closes.size - 1).toFloat())
            val x1 = w
            val y0 = y(f.priceNow)
            val cone = Path().apply {
                moveTo(x0, y0)
                lineTo(x1, y(f.highPrice))
                lineTo(x1, y(f.lowPrice))
                close()
            }
            drawPath(cone, C.Forecast.copy(alpha = 0.16f))
            drawLine(C.Forecast, Offset(x0, y0), Offset(x1, y(f.highPrice)), strokeWidth = 1.5f)
            drawLine(C.Forecast, Offset(x0, y0), Offset(x1, y(f.lowPrice)), strokeWidth = 1.5f)
            if (f.beatsBaseline) {
                drawLine(C.Forecast, Offset(x0, y0), Offset(x1, y(f.expectedPrice)), strokeWidth = 2.5f)
            }
        }
    }
}
