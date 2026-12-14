package com.cryptopulse.ai.ui

import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import kotlinx.coroutines.delay
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.offset
import androidx.compose.runtime.getValue
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.scale
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.SubcomposeAsyncImage
import com.cryptopulse.ai.data.Logos

private val letterColors = listOf(
    Color(0xFF3B82F6), Color(0xFF10B981), Color(0xFFF59E0B), Color(0xFFEF4444), Color(0xFF8B5CF6),
    Color(0xFF14B8A6), Color(0xFFEC4899), Color(0xFF6366F1),
)

/** Round company logo; falls back to a coloured circle with the first letter while loading or when missing. */
@Composable
fun StockLogo(symbol: String, size: Dp, modifier: Modifier = Modifier) {
    val url = Logos.url(symbol)
    val letter = symbol.firstOrNull { it.isLetterOrDigit() }?.uppercaseChar()?.toString() ?: "?"
    val bg = letterColors[Math.floorMod(symbol.uppercase().hashCode(), letterColors.size)]
    Box(
        modifier.size(size).clip(CircleShape).background(Color.White).border(1.dp, C.Border, CircleShape),
        contentAlignment = Alignment.Center,
    ) {
        val fallback: @Composable () -> Unit = {
            Box(Modifier.fillMaxSize().background(bg.copy(alpha = 0.16f)), contentAlignment = Alignment.Center) {
                Text(letter, color = bg, fontWeight = FontWeight.Bold, fontSize = (size.value * 0.42f).sp)
            }
        }
        if (url == null) {
            fallback()
        } else {
            SubcomposeAsyncImage(
                model = url,
                contentDescription = symbol,
                contentScale = ContentScale.Fit,
                modifier = Modifier.fillMaxSize().padding(size * 0.14f),
                loading = { fallback() },
                error = { fallback() },
            )
        }
    }
}

private fun plural(n: Long, one: String, two: String, few: String, many: String): String = when {
    n == 1L -> one
    n == 2L -> two
    n in 3L..10L -> "$n $few"
    else -> "$n $many"
}

/** "يفتح اليوم 09:00" in the device's time zone. */
private fun openWhen(nextOpen: Long, now: Long): String {
    val tz = java.util.TimeZone.getDefault()
    val cal = java.util.Calendar.getInstance(tz).apply { timeInMillis = nextOpen * 1000 }
    val today = java.util.Calendar.getInstance(tz).apply { timeInMillis = now * 1000 }
    val dayDiff = ((cal.get(java.util.Calendar.YEAR) - today.get(java.util.Calendar.YEAR)) * 366 +
        (cal.get(java.util.Calendar.DAY_OF_YEAR) - today.get(java.util.Calendar.DAY_OF_YEAR)))
    val names = listOf("الأحد", "الاثنين", "الثلاثاء", "الأربعاء", "الخميس", "الجمعة", "السبت")
    val day = when {
        dayDiff <= 0 -> "اليوم"
        dayDiff == 1 -> "غداً"
        else -> names[cal.get(java.util.Calendar.DAY_OF_WEEK) - 1]
    }
    val clock = String.format(java.util.Locale.US, "%02d:%02d", cal.get(java.util.Calendar.HOUR_OF_DAY), cal.get(java.util.Calendar.MINUTE))
    return "يفتح $day $clock"
}

/** "بعد 3 ساعات" */
private fun openLeft(nextOpen: Long, now: Long): String {
    val secs = (nextOpen - now).coerceAtLeast(0L)
    val mins = (secs + 59L) / 60L
    return when {
        mins < 60L -> "بعد " + plural(mins.coerceAtLeast(1L), "دقيقة", "دقيقتين", "دقائق", "دقيقة")
        mins < 48L * 60L -> "بعد " + plural((mins + 30L) / 60L, "ساعة", "ساعتين", "ساعات", "ساعة")
        else -> "بعد " + plural(mins / (24L * 60L), "يوم", "يومين", "أيام", "يوماً")
    }
}

/** "● مفتوح" (green, pulsing dot) or "● مغلق" (red) with the next opening time. Nothing while the state is unknown. */
@Composable
fun MarketBadge(open: Boolean?, nextOpen: Long? = null, modifier: Modifier = Modifier, compact: Boolean = false) {
    if (open == null) return
    val color = if (open) Color(0xFF16A34A) else Color(0xFFE5384F)
    val pulse by rememberInfiniteTransition(label = "pulse").animateFloat(
        initialValue = 0.35f, targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(900), RepeatMode.Reverse), label = "alpha",
    )
    var now by remember { mutableLongStateOf(System.currentTimeMillis() / 1000L) }
    LaunchedEffect(Unit) {
        while (true) {
            delay(20000)
            now = System.currentTimeMillis() / 1000L
        }
    }
    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
        Column(modifier) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    Modifier.size(8.dp).offset(y = 1.dp)
                        .then(if (open) Modifier.alpha(pulse).scale(0.8f + 0.2f * pulse) else Modifier)
                        .clip(CircleShape).background(color),
                )
                Spacer(Modifier.width(5.dp))
                Text(if (open) "مفتوح" else "مغلق", color = color, fontSize = 11.sp, fontWeight = FontWeight.Medium)
            }
            if (!open && nextOpen != null) {
                if (compact) {
                    Text(openWhen(nextOpen, now), color = C.Muted, fontSize = 10.sp, lineHeight = 12.sp, modifier = Modifier.padding(top = 1.dp))
                    Text(openLeft(nextOpen, now), color = C.Muted, fontSize = 10.sp, lineHeight = 12.sp)
                } else {
                    Text(openWhen(nextOpen, now) + "  ·  " + openLeft(nextOpen, now), color = C.Muted, fontSize = 10.sp, modifier = Modifier.padding(top = 2.dp))
                }
            }
        }
    }
}
