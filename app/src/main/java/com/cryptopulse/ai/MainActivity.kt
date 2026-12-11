package com.cryptopulse.ai

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.cryptopulse.ai.ui.AccuracyScreen
import com.cryptopulse.ai.ui.AppTheme
import com.cryptopulse.ai.ui.C
import com.cryptopulse.ai.ui.DetailScreen
import com.cryptopulse.ai.ui.HomeScreen

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            AppTheme {
                CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
                    Root()
                }
            }
        }
    }
}

@Composable
private fun Root() {
    var tab by rememberSaveable { mutableStateOf(0) }
    var symbol by rememberSaveable { mutableStateOf<String?>(null) }

    Box(Modifier.fillMaxSize().background(Color.White).safeDrawingPadding()) {
        val sym = symbol
        if (sym != null) {
            BackHandler { symbol = null }
            DetailScreen(sym, onBack = { symbol = null })
        } else {
            Column(Modifier.fillMaxSize()) {
                Box(Modifier.weight(1f)) {
                    when (tab) {
                        0 -> HomeScreen(onOpen = { symbol = it })
                        else -> AccuracyScreen()
                    }
                }
                HorizontalDivider(color = C.Border)
                Row(Modifier.fillMaxWidth().height(56.dp)) {
                    listOf("الأسهم", "دقة النموذج").forEachIndexed { i, t ->
                        Box(
                            Modifier.weight(1f).fillMaxSize().clickable { tab = i },
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                t, fontSize = 14.sp,
                                fontWeight = if (tab == i) FontWeight.Bold else FontWeight.Normal,
                                color = if (tab == i) C.Blue else C.Muted,
                                modifier = Modifier.padding(4.dp),
                            )
                        }
                    }
                }
            }
        }
    }
}
