package com.cryptopulse.ai.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import org.json.JSONObject
import kotlin.math.roundToInt

@Composable
fun AccuracyScreen() {
    val vm: AccuracyViewModel = viewModel()
    val s by vm.state.collectAsStateWithLifecycle()
    var hSel by rememberSaveable { mutableStateOf(6) }

    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(12.dp)) {
        item {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Text("دقة التوقعات", fontWeight = FontWeight.Bold, fontSize = 21.sp, color = C.Text)
                Text("تحديث ↻", color = C.Blue, modifier = Modifier.clickable { vm.refresh() }.padding(6.dp))
            }
        }
        // -------- live results on this phone
        item { SectionTitle("النتائج الحقيقية على هاتفك") }
        val live = s.live
        if (s.loading) item { Loading() }
        else if (live == null || live.total == 0) item {
            Card {
                Text("لا توجد نتائج بعد. كل توقع يظهر في التطبيق يُحفظ مع وقته وسعره، ثم يُقارن بالسعر الحقيقي في Gate.io عند انتهاء مدته.",
                    fontSize = 13.sp, color = C.Text)
                Text("بانتظار النتيجة: ${s.pending} توقع", fontSize = 12.sp, color = C.Muted)
            }
        } else {
            item {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Stat("نسبة النجاح", pct(live.ok, live.total), C.Gold, Modifier.weight(1f))
                    Stat("ناجحة", "${live.ok}", C.Up, Modifier.weight(1f))
                    Stat("فاشلة", "${live.total - live.ok}", C.Down, Modifier.weight(1f))
                }
            }
            item { Text("بانتظار النتيجة: ${s.pending} توقع", fontSize = 12.sp, color = C.Muted, modifier = Modifier.padding(top = 6.dp)) }
            item {
                Card(Modifier.padding(top = 8.dp)) {
                    Text("حسب المدة", fontWeight = FontWeight.Bold, color = C.Text)
                    TableRow(listOf("المدة", "ناجحة", "فاشلة", "الدقة"), header = true)
                    for ((h, v) in live.byHours) TableRow(listOf(hName(h), "${v.second}", "${v.first - v.second}", pct(v.second, v.first)))
                }
            }
            item {
                Card(Modifier.padding(top = 8.dp)) {
                    Text("حسب العملة", fontWeight = FontWeight.Bold, color = C.Text)
                    TableRow(listOf("العملة", "ناجحة", "فاشلة", "الدقة"), header = true)
                    for ((c, v) in live.byCoin) TableRow(listOf(c, "${v.second}", "${v.first - v.second}", pct(v.second, v.first)))
                }
            }
        }

        // -------- walk-forward backtest
        item { SectionTitle("الاختبار التاريخي (Walk-forward)") }
        val m = s.metrics
        if (m == null) item {
            Card { Text("لم يُدرَّب النموذج بعد، فلا توجد نتائج اختبار. شغّل «Train model» في GitHub Actions.", fontSize = 13.sp, color = C.WarnText) }
        } else {
            item { Backtest(m, hSel) { hSel = it } }
        }
        item {
            Card(Modifier.padding(top = 10.dp)) {
                Text("كيف نحسب النجاح؟", fontWeight = FontWeight.Bold, color = C.Text)
                Text("التوقع «ناجح» إذا تحقق الاتجاه الأرجح: صعود أو هبوط أكبر من عتبة التقلب، أو بقاء السعر داخلها (جانبي). " +
                    "«خط الأساس» هو دقة تخمين بسيط يكرر الاتجاه الأكثر حدوثاً؛ النموذج مفيد فقط إذا تفوّق عليه في بيانات لم يرها.",
                    fontSize = 12.sp, color = C.Muted)
            }
        }
    }
}

@Composable
private fun Backtest(m: JSONObject, hSel: Int, onSel: (Int) -> Unit) {
    val hs = m.optJSONArray("horizons") ?: return
    Column {
        Text("تدريب: ${m.optString("trained")} · ${m.optJSONArray("coins_used")?.length() ?: 0} عملة", fontSize = 12.sp, color = C.Muted)
        Card(Modifier.padding(top = 6.dp)) {
            TableRow(listOf("المدة", "الدقة", "الأساس", "يتفوّق؟", "العدد"), header = true)
            for (i in 0 until hs.length()) {
                val o = hs.getJSONObject(i)
                val beats = o.optBoolean("beats_baseline")
                TableRow(
                    listOf(hName(o.optInt("hours")), pctD(o.optDouble("accuracy")), pctD(o.optDouble("baseline")),
                        if (beats) "نعم" else "لا", "${o.optInt("n")}"),
                    colors = listOf(C.Text, C.Text, C.Muted, if (beats) C.Up else C.Down, C.Muted),
                    modifier = Modifier.clickable { onSel(o.optInt("hours")) },
                    highlight = o.optInt("hours") == hSel,
                )
            }
        }
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            for (i in 0 until hs.length()) {
                val h = hs.getJSONObject(i).optInt("hours")
                Chip(hName(h), h == hSel) { onSel(h) }
            }
        }
        var o: JSONObject? = null
        for (i in 0 until hs.length()) if (hs.getJSONObject(i).optInt("hours") == hSel) o = hs.getJSONObject(i)
        val sel = o ?: return@Column
        Card {
            Text("تفاصيل ${hName(hSel)}", fontWeight = FontWeight.Bold, color = C.Text)
            KeyValue("ناجحة / فاشلة", "${sel.optInt("ok")} / ${sel.optInt("fail")}")
            KeyValue("دقة الاتجاه عند توقع صعود/هبوط", if (sel.isNull("direction_hit")) "—" else pctD(sel.optDouble("direction_hit")) + " من ${sel.optInt("direction_n")}")
            KeyValue("السعر داخل «المدى 80%»", pctD(sel.optDouble("range80_coverage")) + " (المفروض ≈80%)")
            val share = sel.optJSONArray("class_share")
            if (share != null) KeyValue("توزيع النتائج الفعلية", "هبوط ${pctD(share.optDouble(0))} · جانبي ${pctD(share.optDouble(1))} · صعود ${pctD(share.optDouble(2))}")
            Text("المعايرة: هل الثقة الأعلى تعني دقة أعلى؟", fontSize = 12.sp, color = C.Muted, modifier = Modifier.padding(top = 6.dp))
            TableRow(listOf("أعلى احتمال", "العدد", "الدقة الفعلية"), header = true)
            val cal = sel.optJSONArray("calibration")
            if (cal != null) for (i in 0 until cal.length()) {
                val c = cal.getJSONObject(i)
                if (c.optInt("n") == 0) continue
                TableRow(listOf("${pctD(c.optDouble("from"))}–${pctD(c.optDouble("to"))}", "${c.optInt("n")}",
                    if (c.isNull("acc")) "—" else pctD(c.optDouble("acc"))))
            }
        }
        val coins = sel.optJSONObject("coins")
        if (coins != null) Card(Modifier.padding(top = 8.dp)) {
            Text("نتائج كل عملة (${hName(hSel)})", fontWeight = FontWeight.Bold, color = C.Text)
            TableRow(listOf("العملة", "ناجحة", "فاشلة", "الدقة", "الأساس"), header = true)
            val keys = coins.keys().asSequence().toList().sorted()
            for (k in keys) {
                val c = coins.getJSONObject(k)
                val acc = c.optDouble("acc"); val b = c.optDouble("base")
                TableRow(listOf(k, "${c.optInt("ok")}", "${c.optInt("n") - c.optInt("ok")}", pctD(acc), pctD(b)),
                    colors = listOf(C.Text, C.Up, C.Down, if (acc > b) C.Up else C.Down, C.Muted))
            }
        }
    }
}

@Composable
private fun Stat(label: String, value: String, color: Color, modifier: Modifier) {
    Box(modifier) {
        Card {
            Text(value, color = color, fontSize = 22.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth())
            Text(label, color = C.Muted, fontSize = 12.sp, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth())
        }
    }
}

@Composable
private fun TableRow(cells: List<String>, header: Boolean = false, colors: List<Color>? = null,
                     modifier: Modifier = Modifier, highlight: Boolean = false) {
    Row(modifier.fillMaxWidth().padding(vertical = 6.dp)) {
        cells.forEachIndexed { i, t ->
            Text(t, modifier = Modifier.weight(1f), textAlign = TextAlign.Center,
                fontSize = if (header) 11.sp else 12.sp,
                fontWeight = if (highlight) FontWeight.Bold else FontWeight.Normal,
                color = if (header) C.Muted else colors?.getOrNull(i) ?: C.Text)
        }
    }
    if (!header) HorizontalDivider(color = C.Border)
}

private fun hName(h: Int) = if (h < 72) "$h ساعة" else "${h / 24} أيام"
private fun pct(a: Int, b: Int) = if (b == 0) "—" else "${(100.0 * a / b).roundToInt()}%"
private fun pctD(x: Double) = if (x.isNaN()) "—" else "${(x * 100).roundToInt()}%"
