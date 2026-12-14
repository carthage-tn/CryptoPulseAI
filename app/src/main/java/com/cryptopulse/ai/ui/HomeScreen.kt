package com.cryptopulse.ai.ui

import androidx.compose.ui.layout.layout
import androidx.compose.ui.unit.Constraints
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.LifecycleStartEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.cryptopulse.ai.data.Group
import com.cryptopulse.ai.data.Regions

@Composable
fun HomeScreen(onOpen: (String) -> Unit) {
    val vm: HomeViewModel = viewModel()
    val s by vm.state.collectAsStateWithLifecycle()
    LifecycleStartEffect(vm) {
        vm.syncFavorites()
        vm.startLive()
        onStopOrDispose { vm.stopLive() }
    }
    val tabs = listOf("⭐ مفضلتي") + Group.entries.map { it.title }
    val searching = s.query.isNotBlank()
    val symbols = if (searching) s.hits.map { it.symbol }.distinct() else vm.symbolsOf(s.tab, s.favorites).distinct()

    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 80.dp)) {
        item {
            Row(Modifier.fillMaxWidth().padding(16.dp, 14.dp, 16.dp, 4.dp), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween) {
                Text("نبض الأسهم", fontWeight = FontWeight.Bold, fontSize = 21.sp, color = C.Text)
                Text("تحديث ↻", color = C.Blue, fontSize = 13.sp, modifier = Modifier.clickable { vm.refresh() }.padding(6.dp))
            }
            Text("أداء السهم مقابل السوق · نطاق السعر · الأساسيات", color = C.Muted, fontSize = 12.sp,
                modifier = Modifier.padding(horizontal = 16.dp))
        }
        item {
            OutlinedTextField(
                value = s.query, onValueChange = vm::setQuery,
                placeholder = { Text("🔍  ابحث عن أي سهم (مثال: AAPL أو Tesla)", color = C.Muted) },
                singleLine = true,
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.None),
                trailingIcon = {
                    if (s.query.isNotEmpty()) Text("✕", color = C.Muted, modifier = Modifier.clickable { vm.setQuery("") }.padding(8.dp))
                },
                colors = OutlinedTextFieldDefaults.colors(unfocusedBorderColor = C.Border, focusedBorderColor = C.Blue,
                    unfocusedContainerColor = C.Card, focusedContainerColor = Color.White),
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp),
            )
        }
        if (!searching) {
            item {
                androidx.compose.foundation.lazy.LazyRow(
                    contentPadding = PaddingValues(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    items(tabs.size) { i -> Chip(tabs[i], s.tab == i) { vm.setTab(i) } }
                }
            }
            val tabBench = if (s.tab == 0) null else symbols.firstOrNull()?.let { Regions.benchmark(it) }
            val tabRet = tabBench?.let { s.marketRets[it] }
            if (tabBench != null && tabRet != null) {
                item {
                    Text("${marketLabel(symbols.first())} خلال سنة: ${Fmt.pct(tabRet)}", color = C.Muted, fontSize = 12.sp,
                        modifier = Modifier.padding(16.dp, 10.dp, 16.dp, 2.dp))
                }
            }
        }
        if (searching && s.searching) item { Loading("جاري البحث…") }
        s.searchError?.let { e -> item { Column(Modifier.padding(12.dp)) { ErrorBox(e, null) } } }
        if (searching && !s.searching && s.hits.isEmpty() && s.searchError == null) {
            item { Text("لا توجد نتيجة", color = C.Muted, modifier = Modifier.padding(16.dp)) }
        }
        if (!searching && s.tab == 0 && s.favorites.isEmpty()) {
            item { Text("لا أسهم في المفضلة بعد. افتح أي سهم واضغط ☆ لإضافته.", color = C.Muted, modifier = Modifier.padding(16.dp)) }
        }
        if (s.loading && !searching && s.quotes.isEmpty()) item { Loading() }
        items(symbols, key = { it }) { sym ->
            val q = s.quotes[sym]
            val hit = s.hits.firstOrNull { it.symbol == sym }
            Row(
                Modifier.fillMaxWidth().clickable { onOpen(sym) }.padding(horizontal = 16.dp, vertical = 10.dp),
                horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        StockLogo(sym, 40.dp)
                        Spacer(Modifier.width(10.dp))
                        Column(Modifier.weight(1f)) {
                            Text(sym, fontWeight = FontWeight.Bold, fontSize = 16.sp, color = C.Text)
                            Text(q?.name ?: hit?.name ?: if (sym in s.failed) "تعذّر التحميل" else "…", color = C.Muted, fontSize = 12.sp, maxLines = 1)
                        }
                    }
                    val r = q?.ret1y
                    val m = Regions.benchmark(sym)?.let { s.marketRets[it] }
                    if (r != null && m != null) {
                        val d = r - m
                        Text(
                            "خلال سنة: ${Fmt.pct(r)}  ·  ${if (d >= 0) "أفضل" else "أضعف"} من السوق بـ ${Fmt.pct(kotlin.math.abs(d), sign = false, digits = 1)}",
                            color = changeColor(d), fontSize = 12.sp, modifier = Modifier.padding(top = 3.dp),
                        )
                    }
                }
                if (q != null) {
                    Column(
                        horizontalAlignment = Alignment.End,
                        modifier = Modifier.padding(start = 8.dp).layout { m, c ->
                            // لا يزيد ارتفاع البطاقة: العمود يُوسَّط ويمتد فوق/تحت دون أن يكبّر الصف
                            val p = m.measure(c.copy(minHeight = 0, maxHeight = Constraints.Infinity))
                            layout(p.width, 0) { p.place(0, -p.height / 2) }
                        },
                    ) {
                        Text(Fmt.price(q.price) + " " + q.currency, color = C.Text, fontSize = 14.sp, fontWeight = FontWeight.Medium)
                        Text(Fmt.pct(q.dayPct), color = changeColor(q.dayPct), fontSize = 12.sp)
                        MarketBadge(s.open[sym], s.nextOpen[sym], Modifier.padding(top = if (s.open[sym] == false) 6.dp else 8.dp), compact = true)
                    }
                }
            }
            HorizontalDivider(color = C.Border)
        }
    }
}
