package com.cryptopulse.ai.ui

import android.app.Application
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.cryptopulse.ai.engine.Forecast
import com.cryptopulse.ai.engine.Predictor

@Composable
fun DetailScreen(symbol: String, onBack: () -> Unit) {
    val app = LocalContext.current.applicationContext as Application
    val vm: DetailViewModel = viewModel(key = "detail_$symbol") { DetailViewModel(app, symbol) }
    val s by vm.state.collectAsStateWithLifecycle()
    val res = s.result
    val forecasts = res?.forecasts
    val f: Forecast? = forecasts?.let { l -> l.getOrNull(s.horizonIndex.coerceIn(0, l.size - 1)) }
    val cur = s.quote?.currency ?: ""

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(bottom = 40.dp)) {
        Row(Modifier.fillMaxWidth().padding(12.dp, 12.dp, 12.dp, 4.dp), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween) {
            Text("→ رجوع", color = C.Blue, fontSize = 14.sp, modifier = Modifier.clickable(onClick = onBack).padding(6.dp))
            Text(if (s.favorite) "★ في المفضلة" else "☆ أضف للمفضلة", color = C.Gold, fontSize = 14.sp,
                modifier = Modifier.clickable { vm.toggleFavorite() }.padding(6.dp))
        }
        Column(Modifier.padding(horizontal = 16.dp)) {
            Text(symbol, fontWeight = FontWeight.Bold, fontSize = 24.sp, color = C.Text)
            s.quote?.let { q ->
                Text(q.name + if (q.exchange.isNotBlank()) " · ${q.exchange}" else "", color = C.Muted, fontSize = 12.sp)
                Row(verticalAlignment = Alignment.Bottom, modifier = Modifier.padding(top = 6.dp)) {
                    Text(Fmt.price(q.price), fontWeight = FontWeight.Bold, fontSize = 28.sp, color = C.Text)
                    Text(" $cur", color = C.Muted, fontSize = 13.sp, modifier = Modifier.padding(bottom = 4.dp))
                    Text("  " + Fmt.pct(q.dayPct), color = changeColor(q.dayPct), fontSize = 14.sp, modifier = Modifier.padding(bottom = 4.dp))
                }
            }
        }
        if (s.loading && res == null) Loading("جاري تحميل تاريخ السهم…")
        s.error?.let { Column(Modifier.padding(12.dp)) { ErrorBox(it, onRetry = { vm.load() }) } }

        if (res != null) {
            Spacer(Modifier.height(8.dp))
            Box(Modifier.padding(horizontal = 12.dp)) { PriceChart(res.bars, f) }
            if (!res.isUs) Banner("سهم غير أمريكي: النموذج دُرّب على الأسهم الأمريكية، فالتوقع أقل موثوقية هنا.")
            if (f == null) {
                Column(Modifier.padding(12.dp)) { Card { Text(res.reason ?: "لا يوجد توقع.", color = C.Muted, fontSize = 13.sp) } }
            } else {
                Row(Modifier.fillMaxWidth().padding(12.dp, 10.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    forecasts!!.forEachIndexed { i, x -> Chip(horizonName(x.days), i == s.horizonIndex) { vm.setHorizon(i) } }
                }
                Column(Modifier.padding(horizontal = 12.dp)) { ForecastCard(f, cur) }
            }
        }

        Column(Modifier.padding(horizontal = 12.dp)) {
            SectionTitle("الأساسيات (وصف وليس توقعاً)")
            val fu = s.fundamentals
            if (fu != null) {
                Card {
                    fu.items.forEach { it2 ->
                        Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                            Box(Modifier.size(10.dp).clip(CircleShape).background(when (it2.grade) { 1 -> C.Up; -1 -> C.Down; else -> C.Gold }))
                            Column(Modifier.weight(1f).padding(horizontal = 10.dp)) {
                                Text(it2.label, fontSize = 13.sp, color = C.Text)
                                Text(it2.note, fontSize = 11.sp, color = C.Muted)
                            }
                            Text(it2.value, fontWeight = FontWeight.Bold, fontSize = 14.sp, color = C.Text)
                        }
                    }
                    Text("المصدر: ${fu.source} · آخر سنة مالية: ${fu.period}", color = C.Muted, fontSize = 11.sp, modifier = Modifier.padding(top = 6.dp))
                    Text("الألوان تقييم وصفي بقواعد بسيطة (أخضر جيد، أصفر وسط، أحمر ضعيف). ليست مدخلاً في النموذج ولا نصيحة استثمار.",
                        color = C.Muted, fontSize = 11.sp, modifier = Modifier.padding(top = 4.dp))
                }
            } else if (s.fundamentalsNote != null) {
                Card { Text(s.fundamentalsNote!!, color = C.Muted, fontSize = 13.sp) }
            } else {
                Loading("جاري تحميل الأساسيات…")
            }
            Text("لا توقع مضمون. الأسعار تأتي من Yahoo Finance وقد تتأخر. ليست نصيحة استثمارية.", color = C.Muted, fontSize = 11.sp,
                modifier = Modifier.padding(top = 14.dp))
        }
    }
}

@Composable
private fun ForecastCard(f: Forecast, cur: String) {
    val pct = Predictor.percents(f.pDown, f.pSide, f.pUp)
    Card {
        Text("نطاق السعر المحتمل بعد ${horizonName(f.days)} (80%)", color = C.Muted, fontSize = 12.sp)
        Text("${Fmt.price(f.lowPrice)}  —  ${Fmt.price(f.highPrice)} $cur", fontWeight = FontWeight.Bold, fontSize = 19.sp, color = C.Text,
            modifier = Modifier.padding(top = 4.dp))
        Text("هذا نطاق يعتمد على تقلّب السهم؛ أي من كل 10 حالات مشابهة يقع السعر داخله نحو 8.", color = C.Muted, fontSize = 11.sp,
            modifier = Modifier.padding(top = 2.dp))
        Spacer(Modifier.height(12.dp))
        if (f.beatsBaseline) {
            Text("الأرجح: ${perfName(f.predictedClass)}", fontWeight = FontWeight.Bold, fontSize = 16.sp, color = classColor(f.predictedClass))
            Text("السعر المتوقع: ${Fmt.price(f.expectedPrice)} $cur (${Fmt.pct(f.expectedChangePct)})", color = C.Text, fontSize = 13.sp,
                modifier = Modifier.padding(top = 4.dp))
        } else {
            Text("لا إشارة موثوقة لهذا الأفق", fontWeight = FontWeight.Bold, fontSize = 16.sp, color = C.WarnText)
            Text("في الاختبار على بيانات لم يرها النموذج، لم يتفوّق على التخمين الساذج. لذلك نعرض النطاق فقط، والنسب أدناه للاطّلاع لا للاعتماد.",
                color = C.WarnText, fontSize = 12.sp, modifier = Modifier.padding(top = 4.dp))
        }
        Spacer(Modifier.height(10.dp))
        ProbBar(f.pDown, f.pSide, f.pUp)
        Row(Modifier.fillMaxWidth().padding(top = 6.dp), horizontalArrangement = Arrangement.SpaceBetween) {
            Text("يتفوّق ${pct[2]}%", color = C.Up, fontSize = 12.sp)
            Text("مثل السوق ${pct[1]}%", color = C.Side, fontSize = 12.sp)
            Text("يتأخر ${pct[0]}%", color = C.Down, fontSize = 12.sp)
        }
        Text("المقارنة مع السوق الأمريكي (SPY) خلال نفس المدة.", color = C.Muted, fontSize = 11.sp, modifier = Modifier.padding(top = 4.dp))
        Spacer(Modifier.height(8.dp))
        KeyValue("دقة النموذج في الاختبار", Fmt.pct(f.validationAccuracy * 100, sign = false, digits = 1))
        KeyValue("دقة التخمين الساذج", Fmt.pct(f.validationBaseline * 100, sign = false, digits = 1))
        if (f.historicalCount > 0 && f.historicalAccuracy >= 0) {
            KeyValue("دقة الحالات بثقة مشابهة (${f.historicalCount})", Fmt.pct(f.historicalAccuracy * 100, sign = false, digits = 1))
        }
    }
}
