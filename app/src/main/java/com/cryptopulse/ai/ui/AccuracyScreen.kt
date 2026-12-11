package com.cryptopulse.ai.ui

import android.app.Application
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.cryptopulse.ai.data.Regions

@Composable
fun AccuracyScreen() {
    val app = LocalContext.current.applicationContext as Application
    val all = remember { Regions.all.mapNotNull { r -> metricsOf(app, r)?.let { r to it } } }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(12.dp, 14.dp, 12.dp, 40.dp)) {
        Text("دقة النموذج (اختبار حقيقي)", fontWeight = FontWeight.Bold, fontSize = 20.sp, color = C.Text)
        Text("كل رقم هنا من اختبار على فترات لم يرها النموذج أثناء التدريب، مقارنةً بتخمين ساذج (اختيار الفئة الأكثر تكراراً). لكل سوق نموذجه ومؤشره.",
            color = C.Muted, fontSize = 12.sp, modifier = Modifier.padding(top = 4.dp, bottom = 8.dp))
        if (all.isEmpty()) {
            Card { Text("لا توجد نتائج بعد. شغّل التدريب في GitHub Actions.", color = C.Muted, fontSize = 13.sp) }
            return@Column
        }
        for ((region, m) in all) {
            Text(region.title + " · مقارنة بـ " + m.optString("market"), fontWeight = FontWeight.Bold, fontSize = 17.sp, color = C.Text,
                modifier = Modifier.padding(top = 14.dp))
            if (m.optBoolean("synthetic", false)) Banner("هذه نتائج على بيانات مصطنعة للاختبار فقط.")
            val arr = m.optJSONArray("horizons")
            if (arr != null) {
                for (i in 0 until arr.length()) {
                    val h = arr.getJSONObject(i)
                    val beats = h.optBoolean("beats_baseline", false)
                    SectionTitle("أفق ${horizonName(h.optInt("days"))}")
                    Card {
                        KeyValue("دقة النموذج", Fmt.pct(h.optDouble("accuracy") * 100, sign = false, digits = 1))
                        KeyValue("دقة التخمين الساذج", Fmt.pct(h.optDouble("baseline") * 100, sign = false, digits = 1))
                        KeyValue("هل تفوّق بوضوح؟", if (beats) "نعم" else "لا — لا إشارة موثوقة", if (beats) C.Up else C.WarnText)
                        KeyValue("تغطية النطاق (المستهدف 80%)", Fmt.pct(h.optDouble("range80_coverage") * 100, sign = false, digits = 0))
                        KeyValue("عدد حالات الاختبار", h.optInt("n").toString())
                    }
                }
            }
            Text("آخر تدريب: " + m.optString("trained"), color = C.Muted, fontSize = 11.sp, modifier = Modifier.padding(top = 6.dp))
        }
        Text("الأساسيات (أرباح، ديون…) تُعرض في صفحة السهم وصفاً فقط، وليست مدخلاً في النموذج بعد.", color = C.Muted, fontSize = 11.sp,
            modifier = Modifier.padding(top = 14.dp))
    }
}
