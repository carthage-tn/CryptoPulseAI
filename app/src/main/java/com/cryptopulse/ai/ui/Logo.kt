package com.cryptopulse.ai.ui

import androidx.compose.foundation.background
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
