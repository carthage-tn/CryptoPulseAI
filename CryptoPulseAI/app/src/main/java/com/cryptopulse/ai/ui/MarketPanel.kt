package com.cryptopulse.ai.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.absoluteOffset
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.max

private const val LRM = "‎"

/**
 * The block that opens under a coin row (like Gate): 24h high/low/volume, rank, market cap,
 * 24h change, a small price chart with its high/low marked, and volume bars.
 * Tapping anywhere on it opens the coin.
 */
@Composable
fun AnalysisPanel(r: MarketRow, data: PanelData?, onOpen: () -> Unit) {
    val t = r.ticker ?: return
    Column(
        Modifier.fillMaxWidth().background(Color(0xFFF7F8FA)).clickable(onClick = onOpen)
            .padding(horizontal = 14.dp, vertical = 12.dp),
    ) {
        Row(Modifier.fillMaxWidth()) {
            Stat("أعلى 24س", LRM + Fmt.price(t.high24), C.Up, Modifier.weight(1f))
            Stat("أدنى 24س", LRM + Fmt.price(t.low24), C.Down, Modifier.weight(1f))
            Stat("حجم 24س", LRM + Fmt.big(t.quoteVolume), C.Text, Modifier.weight(1f))
        }
        Spacer(Modifier.height(10.dp))
        val rank = when { data == null || !data.infoDone -> "…"; data.rank == null -> "—"; else -> data.rank.toString() }
        val cap = when { data == null || !data.infoDone -> "…"; data.cap == null -> "غير متوفرة"; else -> LRM + Fmt.big(data.cap) }
        Row(Modifier.fillMaxWidth()) {
            Stat("الترتيب", rank, C.Text, Modifier.weight(1f))
            Stat("القيمة السوقية", cap, C.Text, Modifier.weight(1f))
            Stat("تغير 24س", LRM + Fmt.pct(t.changePct), if (t.changePct < 0) C.Down else C.Up, Modifier.weight(1f))
        }
        Spacer(Modifier.height(10.dp))
        val cs = data?.candles
        when {
            data == null || (cs == null && !data.failed) -> Text("جارٍ تحميل الرسم…", color = C.Muted, fontSize = 12.sp, modifier = Modifier.padding(vertical = 30.dp))
            cs == null || data.failed -> Text("تعذّر تحميل الرسم", color = C.WarnText, fontSize = 12.sp, modifier = Modifier.padding(vertical = 30.dp))
            else -> MiniChart(cs)
        }
        Text("اضغط للدخول إلى العملة ‹", color = C.Muted, fontSize = 11.sp, modifier = Modifier.padding(top = 6.dp))
    }
}

@Composable
private fun Stat(label: String, value: String, color: Color, modifier: Modifier) {
    Column(modifier) {
        Text(label, color = C.Muted, fontSize = 11.5.sp)
        Text(value, color = color, fontWeight = FontWeight.Bold, fontSize = 15.sp)
    }
}

@Composable
private fun MiniChart(cs: List<com.cryptopulse.ai.data.ChartCandle>) {
    val closes = cs.map { it.c.c }
    val lo = cs.minOf { it.c.l }
    val hi = cs.maxOf { it.c.h }
    val span = max(hi - lo, 1e-12)
    val up = closes.last() >= closes.first()
    val col = if (up) C.Up else C.Down
    val iHi = closes.indices.maxByOrNull { closes[it] } ?: 0
    val iLo = closes.indices.minByOrNull { closes[it] } ?: 0
    val maxV = max(cs.maxOf { it.c.v }, 1e-12)
    val n = closes.size

    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
        Column(Modifier.fillMaxWidth()) {
            BoxWithConstraints(Modifier.fillMaxWidth().height(130.dp)) {
                val axisW = 48.dp
                val cw: Dp = maxWidth - axisW
                val h: Dp = maxHeight
                val padTop = 14f / 130f
                fun yFrac(v: Double): Float = (padTop + (1f - padTop * 2) * ((hi - v) / span).toFloat())
                Canvas(Modifier.width(cw).fillMaxHeight()) {
                    val w = size.width
                    val hh = size.height
                    fun x(i: Int) = if (n <= 1) 0f else w * i / (n - 1)
                    fun y(v: Double) = hh * yFrac(v)
                    val line = Path()
                    closes.forEachIndexed { i, v -> if (i == 0) line.moveTo(x(i), y(v)) else line.lineTo(x(i), y(v)) }
                    val fill = Path().apply {
                        addPath(line)
                        lineTo(x(n - 1), hh)
                        lineTo(0f, hh)
                        close()
                    }
                    drawPath(fill, Brush.verticalGradient(listOf(col.copy(alpha = 0.22f), col.copy(alpha = 0f))))
                    drawPath(line, col, style = Stroke(width = 2.dp.toPx(), cap = StrokeCap.Round))
                    drawCircle(col, 3.5.dp.toPx(), Offset(x(n - 1), y(closes.last())))
                }
                // right price axis
                Column(
                    Modifier.align(Alignment.CenterEnd).width(axisW).fillMaxHeight().padding(vertical = 6.dp),
                    verticalArrangement = Arrangement.SpaceBetween,
                    horizontalAlignment = Alignment.End,
                ) {
                    for (k in 0..3) Text(Fmt.price(hi - span * k / 3.0), color = Color(0xFFB0B4BC), fontSize = 9.sp, maxLines = 1)
                }
                // high / low markers
                val xHi = (cw * (if (n <= 1) 0f else iHi.toFloat() / (n - 1))).coerceIn(0.dp, cw - 46.dp)
                val xLo = (cw * (if (n <= 1) 0f else iLo.toFloat() / (n - 1))).coerceIn(0.dp, cw - 46.dp)
                Text(Fmt.price(closes[iHi]), color = C.Up, fontSize = 10.sp, modifier = Modifier.absoluteOffset(xHi, h * yFrac(closes[iHi]) - 15.dp))
                Text(Fmt.price(closes[iLo]), color = C.Down, fontSize = 10.sp, modifier = Modifier.absoluteOffset(xLo, h * yFrac(closes[iLo]) + 3.dp))
            }
            Canvas(Modifier.fillMaxWidth().padding(end = 48.dp).height(34.dp)) {
                val w = size.width
                val hh = size.height
                val bw = w / n
                cs.forEachIndexed { i, k ->
                    val bh = (hh * (k.c.v / maxV)).toFloat().coerceAtLeast(1f)
                    drawRect(
                        (if (k.c.c >= k.c.o) C.Up else C.Down).copy(alpha = 0.85f),
                        topLeft = Offset(i * bw, hh - bh),
                        size = androidx.compose.ui.geometry.Size(max(bw - 1f, 1f), bh),
                    )
                }
            }
        }
    }
}
