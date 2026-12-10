package com.cryptopulse.ai.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import kotlin.math.roundToInt

@Composable
fun AlertsScreen() {
    val vm: AlertsViewModel = viewModel()
    val s by vm.state.collectAsStateWithLifecycle()

    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(12.dp)) {
        item { Text("التنبيهات", fontWeight = FontWeight.Bold, fontSize = 21.sp, color = C.Text) }
        item { Toggle("احتمال صعود قوي", "عندما يتجاوز احتمال الصعود الحدّ", C.Up, s.up) { vm.set(up = it) } }
        item { Toggle("خطر هبوط", "عندما يتجاوز احتمال الهبوط الحدّ", C.Down, s.down) { vm.set(down = it) } }
        item { Toggle("تغيّر الاتجاه", "من صاعد إلى هابط أو العكس", C.Gold, s.trend) { vm.set(trend = it) } }
        item { Toggle("تقلبات غير طبيعية", "حركة أكبر من 3× التقلب المعتاد أو حجم أكبر من 5× المتوسط", C.Gold, s.vol) { vm.set(vol = it) } }
        item {
            Card(Modifier.padding(top = 8.dp)) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text("حدّ التنبيه", color = C.Text)
                    Text("${(s.threshold * 100).roundToInt()}%", color = C.Gold, fontWeight = FontWeight.Bold)
                }
                Slider(
                    value = s.threshold, onValueChange = { vm.set(threshold = (it * 20).roundToInt() / 20f) },
                    valueRange = 0.4f..0.9f, steps = 9,
                    colors = SliderDefaults.colors(thumbColor = C.Gold, activeTrackColor = C.Gold),
                )
                Text("مدة التوقع المستعملة للتنبيه", color = C.Text, fontSize = 13.sp)
                Spacer(Modifier.height(6.dp))
                Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    for (h in listOf(1, 3, 6, 12, 24)) Chip("${h}س", h == s.hours) { vm.set(hours = h) }
                }
            }
        }
        item {
            Card(Modifier.padding(top = 8.dp)) {
                Text("العملات المراقَبة", fontWeight = FontWeight.Bold, color = C.Text)
                Spacer(Modifier.height(6.dp))
                Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    for (c in s.candidates) Chip(c, c in s.watched) { vm.toggleWatch(c) }
                }
                Text("أضف عملات أخرى من زر 🔔 في صفحة العملة.", color = C.Muted, fontSize = 11.sp, modifier = Modifier.padding(top = 6.dp))
            }
        }
        item {
            Card(Modifier.padding(top = 8.dp)) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("الفحص في الخلفية كل 15 دقيقة", color = C.Text)
                        Text("قد يؤخره Android لتوفير البطارية. لنتيجة أدق: استثنِ التطبيق من «تحسين البطارية».", color = C.Muted, fontSize = 11.sp)
                    }
                    Text(if (s.checking) "يفحص…" else "افحص الآن", color = C.Blue, fontWeight = FontWeight.Bold,
                        modifier = Modifier.clickable(enabled = !s.checking) { vm.checkNow() }.padding(8.dp))
                }
            }
        }
        item { SectionTitle("آخر التنبيهات") }
        if (s.log.isEmpty()) item { Text("لا توجد تنبيهات بعد.", color = C.Muted, fontSize = 13.sp) }
        items(s.log) { a ->
            Column(Modifier.fillMaxWidth().padding(vertical = 8.dp)) {
                Text(a.text, color = when (a.type) { "up" -> C.Up; "down" -> C.Down; else -> C.WarnText }, fontSize = 13.sp)
                Text(Fmt.time(a.time / 1000, "MM/dd HH:mm"), color = C.Muted, fontSize = 11.sp)
            }
            HorizontalDivider(color = C.Border)
        }
    }
}

@Composable
private fun Toggle(title: String, sub: String, color: Color, value: Boolean, onChange: (Boolean) -> Unit) {
    Card(Modifier.padding(top = 8.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(title, color = color, fontWeight = FontWeight.Bold)
                Text(sub, color = C.Muted, fontSize = 12.sp)
            }
            Switch(checked = value, onCheckedChange = onChange,
                colors = SwitchDefaults.colors(checkedTrackColor = C.Gold, checkedThumbColor = Color.White))
        }
    }
}
