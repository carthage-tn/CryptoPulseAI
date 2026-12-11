package com.cryptopulse.ai.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.math.BigDecimal
import java.math.MathContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.abs

object C {
    val Up = Color(0xFF16A870)
    val Down = Color(0xFFEA3956)
    val Side = Color(0xFF6A7080)
    val Text = Color(0xFF131722)
    val Muted = Color(0xFF8A8F9C)
    val Card = Color(0xFFF6F7F9)
    val Border = Color(0xFFE4E7EE)
    val Blue = Color(0xFF2354E6)
    val Gold = Color(0xFFF0B90B)
    val Warn = Color(0xFFFFF4D6)
    val WarnText = Color(0xFF8A6500)
    val Forecast = Color(0xFF5568FF)
}

val AppColors = lightColorScheme(
    primary = C.Blue, onPrimary = Color.White, background = Color.White, surface = Color.White,
    onBackground = C.Text, onSurface = C.Text, surfaceVariant = C.Card, outline = C.Border,
)

object Fmt {
    private val us = Locale.US

    fun price(x: Double?): String {
        if (x == null || x.isNaN()) return "—"
        val a = abs(x)
        return when {
            a >= 1000 -> String.format(us, "%,.2f", x)
            a >= 1 -> String.format(us, "%,.4f", x)
            a == 0.0 -> "0"
            else -> BigDecimal(x).round(MathContext(5)).stripTrailingZeros().toPlainString()
        }
    }

    fun pct(x: Double?, sign: Boolean = true, digits: Int = 2): String {
        if (x == null || x.isNaN()) return "—"
        val s = String.format(us, "%.${digits}f%%", x)
        return if (sign && x > 0) "+$s" else s
    }

    fun big(x: Double?): String {
        if (x == null || x.isNaN()) return "—"
        val a = abs(x)
        return when {
            a >= 1e12 -> String.format(us, "%.2fT", x / 1e12)
            a >= 1e9 -> String.format(us, "%.2fB", x / 1e9)
            a >= 1e6 -> String.format(us, "%.2fM", x / 1e6)
            a >= 1e3 -> String.format(us, "%.2fK", x / 1e3)
            else -> String.format(us, "%.2f", x)
        }
    }

    fun time(sec: Long, pattern: String = "yyyy/MM/dd HH:mm"): String =
        SimpleDateFormat(pattern, us).format(Date(sec * 1000))

    fun hours(h: Int): String = when {
        h == 1 -> "ساعة"
        h == 2 -> "ساعتين"
        h <= 10 -> "$h ساعات"
        h < 72 -> "$h ساعة"
        else -> "${h / 24} أيام"
    }

    fun ago(ms: Long): String {
        val m = (System.currentTimeMillis() - ms) / 60000
        return when {
            m < 1 -> "الآن"
            m < 60 -> "قبل $m دقيقة"
            m < 1440 -> "قبل ${m / 60} ساعة"
            else -> "قبل ${m / 1440} يوم"
        }
    }
}

fun classColor(c: Int) = when (c) { 2 -> C.Up; 0 -> C.Down; else -> C.Side }
fun className(c: Int) = when (c) { 2 -> "صعود"; 0 -> "هبوط"; else -> "جانبي" }
fun changeColor(x: Double) = if (x > 0) C.Up else if (x < 0) C.Down else C.Side

@Composable
fun Card(modifier: Modifier = Modifier, color: Color = C.Card, content: @Composable ColumnScope.() -> Unit) {
    Column(
        modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(color)
            .border(1.dp, C.Border, RoundedCornerShape(12.dp))
            .padding(12.dp),
        content = content,
    )
}

@Composable
fun SectionTitle(t: String) {
    Text(t, fontWeight = FontWeight.Bold, fontSize = 15.sp, color = C.Text, modifier = Modifier.padding(top = 14.dp, bottom = 6.dp))
}

@Composable
fun KeyValue(k: String, v: String, color: Color = C.Text) {
    Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), horizontalArrangement = Arrangement.SpaceBetween) {
        Text(k, color = C.Muted, fontSize = 13.sp)
        Text(v, color = color, fontSize = 13.sp, fontWeight = FontWeight.Medium)
    }
}

@Composable
fun ProbBar(pDown: Double, pSide: Double, pUp: Double, modifier: Modifier = Modifier) {
    Row(modifier.fillMaxWidth().height(7.dp).clip(RoundedCornerShape(4.dp))) {
        if (pUp > 0) Box(Modifier.weight(pUp.toFloat()).height(7.dp).background(C.Up))
        if (pSide > 0) Box(Modifier.weight(pSide.toFloat()).height(7.dp).background(C.Side.copy(alpha = 0.55f)))
        if (pDown > 0) Box(Modifier.weight(pDown.toFloat()).height(7.dp).background(C.Down))
    }
}

@Composable
fun Chip(text: String, selected: Boolean, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Box(
        modifier
            .clip(RoundedCornerShape(8.dp))
            .background(if (selected) C.Text else C.Card)
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 7.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(text, color = if (selected) Color.White else C.Text, fontSize = 12.sp, textAlign = TextAlign.Center)
    }
}

@Composable
fun Banner(text: String, bg: Color = C.Warn, fg: Color = C.WarnText) {
    Text(
        text, color = fg, fontSize = 12.sp, textAlign = TextAlign.Center,
        modifier = Modifier.fillMaxWidth().background(bg).padding(horizontal = 10.dp, vertical = 6.dp),
    )
}

@Composable
fun ErrorBox(text: String, onRetry: (() -> Unit)?) {
    Card(color = Color(0xFFFDEEF0)) {
        Text(text, color = C.Down, fontSize = 13.sp)
        if (onRetry != null) {
            Spacer(Modifier.height(8.dp))
            Text("إعادة المحاولة ↻", color = C.Blue, fontWeight = FontWeight.Bold,
                modifier = Modifier.clickable(onClick = onRetry).padding(4.dp))
        }
    }
}

@Composable
fun Loading(text: String = "جاري التحميل…") {
    Row(Modifier.fillMaxWidth().padding(20.dp), horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
        CircularProgressIndicator(Modifier.width(22.dp).height(22.dp), strokeWidth = 2.dp, color = C.Blue)
        Spacer(Modifier.width(10.dp))
        Text(text, color = C.Muted, fontSize = 13.sp)
    }
}

@Composable
fun AppTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = AppColors, content = content)
}

fun errorText(e: Throwable): String = when (e) {
    is com.cryptopulse.ai.data.OfflineException -> "لا يوجد اتصال بالإنترنت. تحقّق من الشبكة ثم أعد المحاولة."
    is com.cryptopulse.ai.data.ApiException -> when (e.code) {
        429 -> "طلبات كثيرة على الخادم. انتظر دقيقة ثم أعد المحاولة."
        400, 404 -> "البيانات غير متاحة لهذه العملة."
        else -> "خطأ من الخادم (${e.code})."
    }
    else -> "حدث خطأ: ${e.message ?: e.javaClass.simpleName}"
}

// ---- stock wording: classes are relative to the market (SPY) ----
fun perfName(c: Int) = when (c) { 2 -> "يتفوّق على السوق"; 0 -> "يتأخر عن السوق"; else -> "مثل السوق تقريباً" }

fun horizonName(days: Int) = when (days) { 21 -> "شهر"; 63 -> "3 أشهر"; 126 -> "6 أشهر"; 252 -> "سنة"; else -> "$days يوماً" }
