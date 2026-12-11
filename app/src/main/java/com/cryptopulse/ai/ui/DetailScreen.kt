package com.cryptopulse.ai.ui

import android.app.Application
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.LifecycleStartEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.cryptopulse.ai.data.PredictionRecord
import com.cryptopulse.ai.engine.Forecast
import com.cryptopulse.ai.engine.ForecastCurve
import com.cryptopulse.ai.engine.Predictor
import com.cryptopulse.ai.engine.Signals
import kotlin.math.roundToInt

@Composable
fun DetailScreen(base: String, onBack: () -> Unit) {
    val app = LocalContext.current.applicationContext as Application
    val vm: DetailViewModel = viewModel(key = "detail_$base") { DetailViewModel(app, base) }
    val s by vm.state.collectAsStateWithLifecycle()
    LifecycleStartEffect(base) {
        vm.start()
        onStopOrDispose { vm.stop() }
    }

    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 24.dp)) {
        item { Header(s, onBack, vm::toggleHome, vm::toggleWatch) }
        if (s.fromCache) item { Banner("لا يوجد اتصال. تُعرض آخر بيانات محفوظة.") }
        item { PriceBlock(s) }
        item { Tabs(s.tab, vm::setTab) }
        when (s.tab) {
            0 -> chartTab(s, vm)
            1 -> overviewTab(s, vm)
            2 -> analysisTab(s)
            else -> newsTab(s, vm)
        }
        item {
            Text("التوقعات احتمالات إحصائية مبنية على بيانات Gate.io الحقيقية، وليست نصيحة مالية.",
                color = C.Muted, fontSize = 11.sp, modifier = Modifier.padding(16.dp))
        }
    }
}

@Composable
private fun Header(s: DetailState, onBack: () -> Unit, onStar: () -> Unit, onBell: () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Text("→", fontSize = 22.sp, color = C.Text, modifier = Modifier.clickable(onClick = onBack).padding(8.dp))
        Column(Modifier.weight(1f)) {
            Text("${s.base}/USDT", fontWeight = FontWeight.Bold, fontSize = 19.sp, color = C.Text)
            Text(s.info?.name ?: "Spot · Gate.io", color = C.Muted, fontSize = 12.sp)
        }
        Text(if (s.isHome) "★" else "☆", fontSize = 22.sp, color = if (s.isHome) C.Gold else C.Muted,
            modifier = Modifier.clickable(onClick = onStar).padding(8.dp))
        Text(if (s.isWatched) "🔔" else "🔕", fontSize = 20.sp, modifier = Modifier.clickable(onClick = onBell).padding(8.dp))
    }
}

@Composable
private fun PriceBlock(s: DetailState) {
    val t = s.ticker
    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(Fmt.price(t?.last), fontSize = 28.sp, fontWeight = FontWeight.Bold, color = changeColor(t?.changePct ?: 0.0))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(Fmt.pct(t?.changePct) + "  (24س)", fontSize = 13.sp, color = changeColor(t?.changePct ?: 0.0))
                Spacer(Modifier.width(8.dp))
                Box(Modifier.size(7.dp).clip(RoundedCornerShape(50)).background(if (s.live) C.Up else C.Muted))
                Spacer(Modifier.width(4.dp))
                Text(if (s.live) "مباشر" else "غير متصل", fontSize = 11.sp, color = if (s.live) C.Up else C.Muted)
            }
        }
        Column(Modifier.width(170.dp)) {
            Mini("أعلى 24س", Fmt.price(t?.high24))
            Mini("أدنى 24س", Fmt.price(t?.low24))
            Mini("الحجم (${s.base})", Fmt.big(t?.baseVolume))
            Mini("قيمة التداول", Fmt.big(t?.quoteVolume) + " $")
        }
    }
}

@Composable
private fun Mini(k: String, v: String) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        Text(k, color = C.Muted, fontSize = 11.sp)
        Text(v, color = C.Text, fontSize = 11.sp, fontWeight = FontWeight.Medium)
    }
}

@Composable
private fun Tabs(tab: Int, onTab: (Int) -> Unit) {
    Row(Modifier.fillMaxWidth().padding(top = 8.dp)) {
        listOf("الرسم والتوقع", "نظرة عامة", "التحليل", "الأخبار").forEachIndexed { i, t ->
            Column(Modifier.weight(1f).clickable { onTab(i) }, horizontalAlignment = Alignment.CenterHorizontally) {
                Text(t, fontSize = 13.sp, color = if (i == tab) C.Text else C.Muted,
                    fontWeight = if (i == tab) FontWeight.Bold else FontWeight.Normal, modifier = Modifier.padding(vertical = 9.dp))
                Box(Modifier.fillMaxWidth(0.6f).height(2.dp).background(if (i == tab) C.Blue else Color.Transparent))
            }
        }
    }
    HorizontalDivider(color = C.Border)
}

// ---------------------------------------------------------------- chart tab
private fun LazyListScope.chartTab(s: DetailState, vm: DetailViewModel) {
    item {
        Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            for (i in DetailViewModel.INTERVALS) Chip(i, i == s.interval, Modifier.weight(1f)) { vm.setInterval(i) }
        }
    }
    item {
        when {
            s.chart.isNotEmpty() -> {
                val t = s.ticker
                val ref = if (t != null && !t.changePct.isNaN()) t.last / (1 + t.changePct / 100) else null
                PriceChart(
                    s.chart, s.forecast?.forecasts, ref, s.interval,
                    rangeHours = s.selectedHours, cursorMin = s.cursorMin,
                    anchorT = (s.forecast?.candleT ?: 0L) + 3600L,
                    onCursor = vm::setCursor, onClearCursor = vm::clearCursor,
                )
                if (s.forecast?.forecasts != null) StepBar(s, vm)
                Text("اسحب على الرسم للحركة السريعة، أو استعمل ◀ ▶ للخطوة بالضبط", color = C.Muted, fontSize = 11.sp,
                    modifier = Modifier.fillMaxWidth().padding(4.dp), textAlign = androidx.compose.ui.text.style.TextAlign.Center)
            }
            s.chartError != null -> Box(Modifier.padding(12.dp)) { ErrorBox(s.chartError ?: "") { vm.setInterval(s.interval) } }
            else -> Loading()
        }
    }
    item { SectionTitleP("توقع النموذج") }
    val fr = s.forecast
    val fcs = fr?.forecasts
    val fErr = s.forecastError
    if (s.forecastLoading) {
        item { Loading("يحسب النموذج التوقع من بيانات Gate.io…") }
    } else if (fErr != null) {
        item { Box(Modifier.padding(horizontal = 12.dp)) { ErrorBox(fErr) { vm.loadForecast() } } }
    } else if (fr == null || fcs == null) {
        item {
            Box(Modifier.padding(horizontal = 12.dp)) { Card { Text(fr?.reason ?: "لا يوجد توقع.", color = C.WarnText, fontSize = 13.sp) } }
        }
    } else {
        item {
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                for (h in RANGES) Chip(shortH(h) + if (h > ForecastCurve.MODEL_MAX_HOURS) "*" else "", h == s.selectedHours) { vm.selectHours(h) }
            }
        }
        item {
            Text("هذه الرقاقات تحدد مدى الرسم الأمامي. حركة المؤشر تتبع فاصل الرسم أعلاه.  * بعد 7 أيام: نطاق إحصائي فقط، النموذج لا يتوقع هنا.",
                color = C.Muted, fontSize = 11.sp, modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp))
        }
        val f = fcs.firstOrNull { it.hours == s.selectedHours }
        if (f != null) {
            item { Box(Modifier.padding(12.dp)) { ForecastCard(f, fr.candleT, fr.historyHours) } }
        } else {
            item { Box(Modifier.padding(12.dp)) { RangeOnlyCard(fcs, s.selectedHours) } }
        }
    }
    s.forecast?.signals?.let { sig ->
        item { SectionTitleP("أسباب التوقع (حالة المؤشرات التي يقرأها النموذج)") }
        item { Box(Modifier.padding(horizontal = 12.dp)) { ReasonsCard(sig) } }
        item { SectionTitleP("مناطق الدعم والمقاومة") }
        item { Box(Modifier.padding(horizontal = 12.dp)) { LevelsCard(sig) } }
    }
    item { SectionTitleP("سجل التوقعات السابقة ونتائجها") }
    if (s.history.isEmpty()) {
        item { Text("لا يوجد سجل بعد. كل توقع يُحفظ ويُقارن بالسعر الحقيقي عند انتهاء مدته.", color = C.Muted, fontSize = 12.sp, modifier = Modifier.padding(horizontal = 16.dp)) }
    } else {
        items(s.history.take(60), key = { "h" + it.id }) { r -> HistoryRow(r) }
    }
}

private val RANGES = listOf(1, 3, 6, 12, 24, 72, 168, 336, 720, 2160, 4320)

private fun shortH(h: Int) = when {
    h < 72 -> "${h}س"
    h < 336 -> "${h / 24} أيام"
    h == 336 -> "أسبوعان"
    h == 720 -> "شهر"
    else -> "${h / 720} أشهر"
}

/** ◀ ▶ buttons: one chart-interval step each. */
@Composable
private fun StepBar(s: DetailState, vm: DetailViewModel) {
    val step = ForecastCurve.stepMinutes(s.interval)
    val at = if (s.cursorMin > 0) minutesText(s.cursorMin.toDouble()) else "—"
    Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Chip("◀", false) { vm.step(-1) }
        Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
            Text("الخطوة: ${minutesText(step.toDouble())}", color = C.Text, fontSize = 13.sp, fontWeight = FontWeight.Bold)
            Text("المؤشر بعد: $at", color = C.Muted, fontSize = 11.sp)
        }
        Chip("▶", false) { vm.step(1) }
    }
}

@Composable
private fun RangeOnlyCard(fcs: List<Forecast>, hours: Int) {
    val p = ForecastCurve.at(fcs, hours * 60.0) ?: return
    Card {
        Text("بعد ${shortH(hours)}", color = C.Gold, fontWeight = FontWeight.Bold, fontSize = 16.sp)
        Spacer(Modifier.height(6.dp))
        KeyValue("النطاق المحتمل (80%)", "${Fmt.price(p.low)} – ${Fmt.price(p.high)}")
        KeyValue("الاتجاه / السعر المتوقع", "لا يوجد")
        Spacer(Modifier.height(6.dp))
        Text("النموذج يتوقع حتى 7 أيام فقط. هذا نطاق إحصائي من التقلب الحالي حول السعر الحالي، وليس توقعاً للسعر.",
            color = C.WarnText, fontSize = 12.sp)
    }
}

@Composable
private fun SectionTitleP(t: String) = Box(Modifier.padding(horizontal = 16.dp)) { SectionTitle(t) }

@Composable
private fun ForecastCard(f: Forecast, candleT: Long, historyHours: Int) {
    val p = Predictor.percents(f.pDown, f.pSide, f.pUp)
    Card {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text("بعد ${Fmt.hours(f.hours)}", color = C.Gold, fontWeight = FontWeight.Bold, fontSize = 16.sp)
            if (hasEdge(f)) Text("الاتجاه الأرجح: ${className(f.predictedClass)}", color = classColor(f.predictedClass), fontSize = 13.sp, fontWeight = FontWeight.Bold)
            else Text("لا إشارة موثوقة لهذه المدة", color = C.Muted, fontSize = 13.sp, fontWeight = FontWeight.Bold)
        }
        Spacer(Modifier.height(6.dp))
        if (hasEdge(f)) {
            KeyValue("السعر المتوقع", Fmt.price(f.expectedPrice))
            KeyValue("نسبة التغير المتوقعة", Fmt.pct(f.expectedChangePct), changeColor(f.expectedChangePct))
            KeyValue("المدى المحتمل (80%)", "${Fmt.price(f.lowPrice)} – ${Fmt.price(f.highPrice)}")
        } else {
            // No proven direction edge: the range is the honest part of the forecast, so it leads.
            KeyValue("المدى المحتمل (80%)", "${Fmt.price(f.lowPrice)} – ${Fmt.price(f.highPrice)}", C.Gold)
            KeyValue("متوسط تقريبي (ليس اتجاهاً)", Fmt.price(f.expectedPrice))
        }
        Spacer(Modifier.height(6.dp))
        ProbBar(f.pDown, f.pSide, f.pUp)
        Row(Modifier.fillMaxWidth().padding(top = 4.dp), horizontalArrangement = Arrangement.SpaceBetween) {
            Text("صعود ${p[2]}%", color = C.Up, fontSize = 13.sp, fontWeight = FontWeight.Bold)
            Text("جانبي ${p[1]}%", color = C.Side, fontSize = 13.sp)
            Text("هبوط ${p[0]}%", color = C.Down, fontSize = 13.sp, fontWeight = FontWeight.Bold)
        }
        Spacer(Modifier.height(8.dp))
        HorizontalDivider(color = C.Border)
        val conf = confidenceText(f)
        KeyValue("درجة الثقة (دقة توقعات مشابهة سابقاً)", if (conf == "غير كافية") "بيانات غير كافية" else "$conf من ${f.historicalCount}")
        if (f.validationAccuracy >= 0) {
            val beats = f.beatsBaseline
            KeyValue("دقة النموذج لهذه المدة (اختبار)", "${pct0(f.validationAccuracy)} مقابل ${pct0(f.validationBaseline)} للتخمين",
                if (beats) C.Up else C.Down)
            if (!beats) Text("تنبيه: في الاختبار التاريخي لم يتفوّق النموذج على التخمين البسيط لهذه المدة.",
                color = C.Down, fontSize = 11.sp)
        }
        Text("«جانبي» = تغيّر أصغر من ±${Fmt.pct(f.thresholdLog * 100, sign = false)} · محسوب من إغلاق ساعة ${Fmt.time(candleT, "HH:mm")} (${historyHours} ساعة من البيانات)",
            color = C.Muted, fontSize = 11.sp, modifier = Modifier.padding(top = 6.dp))
    }
}

private fun pct0(x: Double) = "${(x * 100).roundToInt()}%"

@Composable
private fun ReasonsCard(g: Signals) {
    Card {
        fun pos(a: Double, b: Double) = if (a > b) "فوق" else "تحت"
        Reason("المتوسطات EMA", "السعر ${pos(g.price, g.ema20)} EMA20، ${pos(g.price, g.ema50)} EMA50، ${pos(g.price, g.ema200)} EMA200",
            if (g.price > g.ema50 && g.price > g.ema200) C.Up else if (g.price < g.ema50 && g.price < g.ema200) C.Down else C.Side)
        Reason("RSI(14)", "${g.rsi.roundToInt()} — " + when { g.rsi >= 70 -> "تشبّع شرائي"; g.rsi <= 30 -> "تشبّع بيعي"; else -> "محايد" },
            when { g.rsi >= 70 -> C.Down; g.rsi <= 30 -> C.Up; else -> C.Side })
        Reason("MACD", if (g.macd > g.macdSignal) "فوق خط الإشارة (زخم إيجابي)" else "تحت خط الإشارة (زخم سلبي)",
            if (g.macd > g.macdSignal) C.Up else C.Down)
        Reason("Bollinger", when {
            g.price > g.bbUpper -> "السعر فوق الحد العلوي"
            g.price < g.bbLower -> "السعر تحت الحد السفلي"
            else -> "السعر داخل النطاق"
        }, C.Side)
        Reason("ATR (التقلب)", Fmt.pct(g.atrPct, sign = false) + " في الساعة", C.Side)
        Reason("الحجم", if (g.volumeRatio.isNaN()) "—" else "×${"%.1f".format(java.util.Locale.US, g.volumeRatio)} من متوسط 20 ساعة",
            if (g.volumeRatio > 2) C.Gold else C.Side)
        Reason("زخم 24 ساعة", Fmt.pct(g.momentum24hPct), changeColor(g.momentum24hPct))
        Reason("الارتباط بـ BTC (72س)", if (g.btcCorrelation.isNaN()) "—" else "%.2f".format(java.util.Locale.US, g.btcCorrelation), C.Side)
    }
}

@Composable
private fun Reason(k: String, v: String, color: Color) {
    Row(Modifier.fillMaxWidth().padding(vertical = 5.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.width(8.dp).height(8.dp).clip(RoundedCornerShape(4.dp)).background(color))
        Spacer(Modifier.width(8.dp))
        Text(k, color = C.Muted, fontSize = 12.sp, modifier = Modifier.width(118.dp))
        Text(v, color = C.Text, fontSize = 12.sp)
    }
}

@Composable
private fun LevelsCard(g: Signals) {
    Card {
        KeyValue("المقاومة الأقرب", g.resistance?.let { "${Fmt.price(it.price)}  (${it.touches} لمسات · ${Fmt.pct((it.price / g.price - 1) * 100)})" } ?: "لا توجد فوق السعر", C.Down)
        KeyValue("الدعم الأقرب", g.support?.let { "${Fmt.price(it.price)}  (${it.touches} لمسات · ${Fmt.pct((it.price / g.price - 1) * 100)})" } ?: "لا يوجد تحت السعر", C.Up)
        Text("مستخرجة من قمم وقيعان آخر 500 ساعة تكررت عندها الحركة.", color = C.Muted, fontSize = 11.sp)
    }
}

@Composable
private fun HistoryRow(r: PredictionRecord) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 7.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text("${Fmt.time(r.candleT + 3600, "MM/dd HH:mm")} · بعد ${shortH(r.hours)}", color = C.Text, fontSize = 12.sp)
            val top = maxOf(r.pDown, r.pSide, r.pUp)
            Text("توقّع: ${className(r.predictedClass)} ${(top * 100).roundToInt()}% · السعر ${Fmt.price(r.price)}", color = classColor(r.predictedClass), fontSize = 11.sp)
        }
        when (r.success) {
            true -> Text("✓ نجح\n${className(r.actualClass ?: 1)} ${Fmt.price(r.actualPrice)}", color = C.Up, fontSize = 11.sp)
            false -> Text("✗ فشل\n${className(r.actualClass ?: 1)} ${Fmt.price(r.actualPrice)}", color = C.Down, fontSize = 11.sp)
            null -> Text("⏳ ينتهي\n${Fmt.time(r.dueAt, "MM/dd HH:mm")}", color = C.Muted, fontSize = 11.sp)
        }
    }
    HorizontalDivider(color = C.Border, modifier = Modifier.padding(horizontal = 16.dp))
}

// ------------------------------------------------------------- overview tab
private fun LazyListScope.overviewTab(s: DetailState, vm: DetailViewModel) {
    val i = s.info
    when {
        i != null -> {
            item { SectionTitleP("البيانات الأساسية") }
            item {
                Column(Modifier.padding(horizontal = 16.dp)) {
                    KeyValue("الاسم", i.name)
                    KeyValue("الترتيب", i.rank?.let { "No.$it" } ?: "—")
                    KeyValue("القيمة السوقية", i.marketCap?.let { "$" + Fmt.big(it) } ?: "—")
                    KeyValue("القيمة المخففة (FDV)", i.fdv?.let { "$" + Fmt.big(it) } ?: "—")
                    KeyValue("العرض المتداول", Fmt.big(i.circulating))
                    KeyValue("العرض الكلي", Fmt.big(i.total))
                    KeyValue("أقصى عرض", i.max?.let { Fmt.big(it) } ?: "غير محدود")
                    KeyValue("أعلى سعر تاريخي", "${Fmt.price(i.ath)}  ${i.athDate ?: ""}")
                    KeyValue("أدنى سعر تاريخي", "${Fmt.price(i.atl)}  ${i.atlDate ?: ""}")
                    KeyValue("تاريخ الإطلاق", i.genesis ?: "—")
                }
            }
            if (i.description.isNotBlank()) {
                item { SectionTitleP("عن ${s.base}") }
                item { Box(Modifier.padding(horizontal = 12.dp)) { Description(i.description) } }
            }
            if (i.links.isNotEmpty()) {
                item { SectionTitleP("روابط") }
                item { Links(i.links) }
            }
            item {
                Text("المصدر: CoinGecko (${i.id}). تأكّد أن الاسم يطابق العملة نفسها في Gate.io.",
                    color = C.Muted, fontSize = 11.sp, modifier = Modifier.padding(16.dp))
            }
        }
        s.infoState == "loading" || s.infoState == null -> item { Loading() }
        else -> item { Box(Modifier.padding(12.dp)) { ErrorBox(s.infoState ?: "") { vm.loadInfo() } } }
    }
}

@Composable
private fun Description(text: String) {
    var open by remember { mutableStateOf(false) }
    Card {
        Text(text, fontSize = 13.sp, color = C.Text, maxLines = if (open) Int.MAX_VALUE else 5, overflow = TextOverflow.Ellipsis)
        Text(if (open) "أقل ▲" else "المزيد ▼", color = C.Blue, fontSize = 12.sp, modifier = Modifier.clickable { open = !open }.padding(top = 6.dp))
    }
}

@Composable
private fun Links(links: List<Pair<String, String>>) {
    val uri = LocalUriHandler.current
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        for ((name, url) in links) Chip(name, false) { runCatching { uri.openUri(url) } }
    }
}

// ------------------------------------------------------------- analysis tab
private fun LazyListScope.analysisTab(s: DetailState) {
    val g = s.forecast?.signals
    item { SectionTitleP("الإشارات الفنية (شموع الساعة)") }
    if (g == null) item { Loading() } else item { Box(Modifier.padding(horizontal = 12.dp)) { ReasonsCard(g) } }
    item { SectionTitleP("سوق العقود (Gate.io Futures)") }
    item {
        Column(Modifier.padding(horizontal = 16.dp)) {
            val fu = s.futures
            if (fu == null) Text(if (s.analysisLoaded) "لا توجد عقود دائمة لهذه العملة أو تعذّر التحميل." else "…", color = C.Muted, fontSize = 12.sp)
            else {
                KeyValue("معدل التمويل", fu.fundingRate?.let { Fmt.pct(it * 100, digits = 4) } ?: "—", changeColor(fu.fundingRate ?: 0.0))
                KeyValue("العقود المفتوحة", fu.openInterestUsd?.let { "$" + Fmt.big(it) } ?: "—")
                KeyValue("نسبة الحسابات شراء/بيع", fu.longShortRatio?.let { "%.2f".format(java.util.Locale.US, it) } ?: "—")
            }
        }
    }
    item { SectionTitleP("مزاج السوق العام") }
    item {
        Column(Modifier.padding(horizontal = 16.dp)) {
            val fg = s.fearGreed
            if (fg == null) Text("…", color = C.Muted)
            else {
                KeyValue("مؤشر الخوف والطمع", "${fg.value} / 100 · ${fgLabel(fg.value)}", if (fg.value < 45) C.Down else if (fg.value > 55) C.Up else C.Side)
                Row(Modifier.fillMaxWidth().height(8.dp).clip(RoundedCornerShape(4.dp))) {
                    Box(Modifier.weight(fg.value.coerceIn(1, 99).toFloat()).height(8.dp).background(C.Down.copy(alpha = 0.6f)))
                    Box(Modifier.width(4.dp).height(8.dp).background(C.Text))
                    Box(Modifier.weight((100 - fg.value).coerceIn(1, 99).toFloat()).height(8.dp).background(C.Up.copy(alpha = 0.6f)))
                }
                Text("المصدر: alternative.me (لسوق العملات كله).", color = C.Muted, fontSize = 11.sp, modifier = Modifier.padding(top = 4.dp))
            }
        }
    }
    item { SectionTitleP("تحذير المخاطر") }
    item {
        Box(Modifier.padding(horizontal = 12.dp)) {
            Card(color = Color(0xFFFDEEF0)) {
                val w = ArrayList<String>()
                if (g != null) {
                    if (g.volatilityAlert) w += "تقلب غير طبيعي في الساعة الأخيرة."
                    if (g.atrPct > 2) w += "التقلب مرتفع (ATR ${Fmt.pct(g.atrPct, sign = false)} في الساعة)."
                    if (g.rsi >= 70) w += "RSI في منطقة التشبع الشرائي."
                    if (g.rsi <= 30) w += "RSI في منطقة التشبع البيعي."
                }
                val hh = s.forecast?.historyHours ?: 0
                if (hh in 1..799) w += "تاريخ العملة قصير ($hh ساعة)، فالمؤشرات الطويلة أقل دقة."
                s.forecast?.forecasts?.filter { it.validationAccuracy >= 0 && !it.beatsBaseline }?.let { bad ->
                    if (bad.isNotEmpty()) w += "النموذج لم يتفوّق على التخمين في الاختبار لمدد: " + bad.joinToString("، ") { shortH(it.hours) } + "."
                }
                w += "التوقعات احتمالات وليست نصيحة مالية."
                for (x in w) Text("• $x", color = C.Text, fontSize = 13.sp, modifier = Modifier.padding(vertical = 2.dp))
            }
        }
    }
}

private fun fgLabel(v: Int) = when {
    v < 25 -> "خوف شديد"; v < 45 -> "خوف"; v <= 55 -> "محايد"; v <= 75 -> "طمع"; else -> "طمع شديد"
}

// ----------------------------------------------------------------- news tab
private fun LazyListScope.newsTab(s: DetailState, vm: DetailViewModel) {
    val n = s.news
    when {
        n != null && n.isNotEmpty() -> {
            if (n.none { it.matchesCoin }) item { Banner("لا توجد أخبار حديثة تذكر ${s.base}. هذه أخبار عامة لسوق العملات.") }
            items(n, key = { "n" + it.link }) { item -> NewsRow(item) }
        }
        s.newsError != null -> item { Box(Modifier.padding(12.dp)) { ErrorBox(s.newsError ?: "") { vm.loadNews() } } }
        else -> item { Loading() }
    }
}

@Composable
private fun NewsRow(n: com.cryptopulse.ai.data.NewsItem) {
    val uri = LocalUriHandler.current
    Column(Modifier.fillMaxWidth().clickable { runCatching { uri.openUri(n.link) } }.padding(horizontal = 16.dp, vertical = 10.dp)) {
        Text(n.title, color = C.Text, fontSize = 14.sp, fontWeight = if (n.matchesCoin) FontWeight.Bold else FontWeight.Normal)
        Text("${n.source} · ${if (n.time > 0) Fmt.ago(n.time) else ""} · افتح الرابط ↗", color = C.Muted, fontSize = 11.sp, modifier = Modifier.padding(top = 3.dp))
    }
    HorizontalDivider(color = C.Border, modifier = Modifier.padding(horizontal = 16.dp))
}
