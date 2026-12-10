package com.cryptopulse.ai.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.absoluteOffset
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.LifecycleStartEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.cryptopulse.ai.engine.Predictor
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

@Composable
fun MarketScreen(onOpen: (String) -> Unit) {
    val vm: MarketViewModel = viewModel()
    val s by vm.state.collectAsStateWithLifecycle()
    val panels by vm.panels.collectAsStateWithLifecycle()
    var expanded by remember { mutableStateOf<String?>(null) }
    LifecycleStartEffect(Unit) {
        vm.start()
        onStopOrDispose { vm.stop() }
    }

    Box(Modifier.fillMaxSize()) {
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 80.dp)) {
            item {
                Row(Modifier.fillMaxWidth().padding(16.dp, 14.dp, 16.dp, 6.dp), verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween) {
                    Text("Crypto Pulse AI", fontWeight = FontWeight.Bold, fontSize = 21.sp, color = C.Text)
                    Text(
                        if (s.fromCache) "● غير متصل · ${Fmt.ago(s.updatedAt)}" else "● مباشر من Gate.io",
                        color = if (s.fromCache) C.Down else C.Up, fontSize = 12.sp,
                    )
                }
            }
            if (s.fromCache) item { Banner("لا يوجد اتصال. تُعرض آخر أسعار محفوظة.") }
            s.modelProblem?.let { p -> item { Banner(p) } }
            item {
                OutlinedTextField(
                    value = s.query, onValueChange = vm::setQuery,
                    placeholder = { Text("🔍  ابحث عن أي عملة في Gate.io…", color = C.Muted) },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Characters),
                    trailingIcon = {
                        if (s.query.isNotEmpty()) Text("✕", color = C.Muted, modifier = Modifier.clickable { vm.setQuery("") }.padding(8.dp))
                    },
                    colors = OutlinedTextFieldDefaults.colors(unfocusedBorderColor = C.Border, focusedBorderColor = C.Blue,
                        unfocusedContainerColor = C.Card, focusedContainerColor = Color.White),
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp),
                )
            }
            if (s.query.isNotBlank()) {
                item {
                    Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf("الكل (USDT)", "الأكثر تداولاً", "الأكثر ارتفاعاً").forEachIndexed { i, t ->
                            Chip(t, s.searchTab == i) { vm.setSearchTab(i) }
                        }
                    }
                }
                if (s.results.isEmpty()) item { Text("لا توجد نتيجة", color = C.Muted, modifier = Modifier.padding(16.dp)) }
                items(s.results, key = { "r_" + it.base }) { r ->
                    SearchRow(r, onOpen = { onOpen(r.base) }, onAdd = { vm.add(r.base) }, onRemove = { vm.remove(r.base) })
                }
                item {
                    Text("+ يضيف العملة إلى قائمتك · ✓ موجودة (اضغطها لحذفها) · اضغط السطر لفتح العملة",
                        color = C.Muted, fontSize = 11.sp, modifier = Modifier.padding(14.dp))
                }
            } else {
                item {
                    Row(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 2.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text("قائمتي ★ · الشريط = توقع ${Fmt.hours(s.forecastHours)}", fontWeight = FontWeight.Bold, fontSize = 13.sp, color = C.Text)
                        Text("اضغط العملة للتحليل · اسحبها لليمين →", color = C.Muted, fontSize = 11.sp)
                    }
                }
                item { Header(s.sort, vm::sortBy) }
                if (s.loading) item { Loading() }
                s.error?.let { e -> item { Column(Modifier.padding(12.dp)) { ErrorBox(e) { vm.retry() } } } }
                if (!s.loading && s.rows.isEmpty()) item {
                    Text("قائمتك فارغة. ابحث عن عملة واضغط + لإضافتها.", color = C.Muted, modifier = Modifier.padding(16.dp))
                }
                items(s.rows, key = { it.base }) { r ->
                    Column(Modifier.fillMaxWidth()) {
                        SwipeRow(
                            onDelete = { vm.remove(r.base) },
                            onAlert = { vm.watch(r.base) },
                            onOpen = { onOpen(r.base) },
                        ) {
                            CoinRow(r) {
                                if (!r.available) return@CoinRow
                                if (expanded == r.base) expanded = null else { expanded = r.base; vm.loadPanel(r.base) }
                            }
                        }
                        if (expanded == r.base && r.available) {
                            AnalysisPanel(r, panels[r.base]) { onOpen(r.base) }
                            HorizontalDivider(color = C.Border.copy(alpha = 0.6f))
                        }
                    }
                }
                item {
                    Text("التوقعات احتمالات إحصائية وليست نصيحة مالية.", color = C.Muted, fontSize = 11.sp,
                        modifier = Modifier.padding(16.dp))
                }
            }
        }
        val snack = s.snack
        if (snack != null) {
            Row(
                Modifier.align(Alignment.BottomCenter).padding(12.dp).fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp)).background(C.Text).padding(horizontal = 16.dp, vertical = 13.dp),
                horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(snack, color = Color.White, fontSize = 14.sp)
                if (s.undo != null) Text("تراجع", color = C.Gold, fontWeight = FontWeight.Bold,
                    modifier = Modifier.clickable { vm.undo() }.padding(4.dp))
            }
        }
    }
}

@Composable
private fun Header(sort: Int, onSort: (Int) -> Unit) {
    fun arrow(c: Int) = when (sort) { c -> " ↓"; -c -> " ↑"; else -> " ⇅" }
    Row(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 8.dp)) {
        Text("العملة / الحجم" + arrow(1), color = C.Muted, fontSize = 11.5.sp, modifier = Modifier.weight(1f).clickable { onSort(1) })
        Text("السعر" + arrow(2), color = C.Muted, fontSize = 11.5.sp, textAlign = TextAlign.End,
            modifier = Modifier.width(104.dp).clickable { onSort(2) })
        Text("التغير 24س" + arrow(3), color = C.Muted, fontSize = 11.5.sp, textAlign = TextAlign.End,
            modifier = Modifier.width(92.dp).clickable { onSort(3) })
    }
    HorizontalDivider(color = C.Border)
}

private val palette = listOf(0xFFF7931A, 0xFF627EEA, 0xFF9945FF, 0xFFFF5F3A, 0xFF2BB673, 0xFF00ADEF, 0xFFC48A2C, 0xFF1A1A6B, 0xFFE84142, 0xFF26A17B)

@Composable
fun CoinIcon(base: String, size: Int = 38) {
    val c = Color(palette[Math.floorMod(base.hashCode(), palette.size)])
    Box(Modifier.size(size.dp).clip(CircleShape).background(c), contentAlignment = Alignment.Center) {
        Text(base.take(1), color = Color.White, fontWeight = FontWeight.Bold, fontSize = (size / 2.8).sp)
    }
}

@Composable
private fun PairName(r: MarketRow) {
    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
        Row(verticalAlignment = Alignment.Bottom) {
            Text(r.base, fontWeight = FontWeight.Bold, fontSize = 16.sp, color = if (r.available) C.Text else C.Muted)
            Text(" / USDT", fontSize = 11.sp, color = C.Muted)
        }
    }
    val sub = listOf(r.name, r.ticker?.let { Fmt.big(it.quoteVolume) }.orEmpty()).filter { it.isNotBlank() }.joinToString(" · ")
    if (sub.isNotEmpty()) Text(sub, fontSize = 11.sp, color = C.Muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
}

@Composable
private fun CoinRow(r: MarketRow, onClick: () -> Unit) {
    Column(Modifier.fillMaxWidth().background(Color.White).clickable(onClick = onClick)) {
        Row(Modifier.fillMaxWidth().padding(14.dp, 10.dp, 14.dp, 6.dp), verticalAlignment = Alignment.CenterVertically) {
            CoinIcon(r.base)
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) { PairName(r) }
            val t = r.ticker
            if (r.available && t != null) {
                Column(Modifier.widthIn(min = 96.dp), horizontalAlignment = Alignment.End) {
                    Text(Fmt.price(t.last), fontWeight = FontWeight.Bold, fontSize = 15.sp, color = C.Text)
                    Text("≈ $" + Fmt.price(t.last), fontSize = 11.sp, color = C.Muted)
                }
                Spacer(Modifier.width(8.dp))
                Box(Modifier.width(84.dp).clip(RoundedCornerShape(6.dp)).background(if (t.changePct < 0) C.Down else C.Up)
                    .padding(vertical = 8.dp), contentAlignment = Alignment.Center) {
                    Text(Fmt.pct(t.changePct), color = Color.White, fontWeight = FontWeight.Bold, fontSize = 14.sp)
                }
            } else {
                Text("غير متاحة للتداول في Gate.io", fontSize = 12.sp, color = C.WarnText)
            }
        }
        val f = r.forecast
        if (r.available && f != null) {
            ProbBar(f.pDown, f.pSide, f.pUp, Modifier.padding(horizontal = 14.dp))
            val p = Predictor.percents(f.pDown, f.pSide, f.pUp)
            Row(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 3.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                Text("صعود ${p[2]}%", color = C.Up, fontSize = 11.sp)
                Text("جانبي ${p[1]}%", color = C.Side, fontSize = 11.sp)
                Text("هبوط ${p[0]}%", color = C.Down, fontSize = 11.sp)
            }
        }
        Spacer(Modifier.height(4.dp))
        HorizontalDivider(color = C.Border.copy(alpha = 0.6f))
    }
}

/**
 * Swipe the row to the right to reveal Delete / Alert / Open on the left
 * (mirror of the left-swipe used by LTR apps). A long swipe deletes directly.
 */
@Composable
private fun SwipeRow(onDelete: () -> Unit, onAlert: () -> Unit, onOpen: () -> Unit, content: @Composable () -> Unit) {
    val density = LocalDensity.current
    val open = with(density) { 240.dp.toPx() }
    val anim = remember { Animatable(0f) }
    val scope = rememberCoroutineScope()
    fun close() = scope.launch { anim.animateTo(0f) }

    Box(Modifier.fillMaxWidth()) {
        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
            Row(Modifier.matchParentSize()) {
                Action("🗑", "حذف", C.Down) { close(); onDelete() }
                Action("🔔", "تنبيه", Color(0xFFF08C00)) { close(); onAlert() }
                Action("📈", "فتح", C.Blue) { close(); onOpen() }
            }
        }
        Box(
            Modifier
                .absoluteOffset { IntOffset(anim.value.roundToInt(), 0) }
                .draggable(
                    orientation = Orientation.Horizontal,
                    state = rememberDraggableState { d -> scope.launch { anim.snapTo((anim.value + d).coerceIn(0f, open * 1.35f)) } },
                    onDragStopped = { v ->
                        when {
                            anim.value > open * 1.2f -> { anim.animateTo(0f); onDelete() }
                            anim.value > open * 0.4f || v > 1500f -> anim.animateTo(open)
                            else -> anim.animateTo(0f)
                        }
                    },
                ),
        ) { content() }
    }
}

@Composable
private fun Action(icon: String, label: String, color: Color, onClick: () -> Unit) {
    Column(
        Modifier.width(80.dp).fillMaxHeight().background(color).clickable(onClick = onClick),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center,
    ) {
        Text(icon, fontSize = 20.sp)
        Text(label, color = Color.White, fontSize = 12.sp)
    }
}

@Composable
private fun SearchRow(r: MarketRow, onOpen: () -> Unit, onAdd: () -> Unit, onRemove: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(enabled = r.available, onClick = onOpen).padding(horizontal = 14.dp, vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        CoinIcon(r.base)
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) { PairName(r) }
        val t = r.ticker
        if (t != null) Column(Modifier.widthIn(min = 90.dp), horizontalAlignment = Alignment.End) {
            Text(Fmt.price(t.last), fontWeight = FontWeight.Bold, fontSize = 14.sp, color = C.Text)
            Text(Fmt.pct(t.changePct), fontSize = 11.sp, color = changeColor(t.changePct))
        }
        Spacer(Modifier.width(10.dp))
        if (r.inList) {
            Text("✓", color = C.Up, fontSize = 24.sp, modifier = Modifier.clickable(onClick = onRemove).padding(6.dp))
        } else {
            Box(Modifier.size(32.dp).clip(CircleShape).border(1.5.dp, C.Text, CircleShape).clickable(enabled = r.available, onClick = onAdd),
                contentAlignment = Alignment.Center) {
                Text("+", fontSize = 20.sp, color = if (r.available) C.Text else C.Muted)
            }
        }
    }
    HorizontalDivider(color = C.Border.copy(alpha = 0.6f))
}
