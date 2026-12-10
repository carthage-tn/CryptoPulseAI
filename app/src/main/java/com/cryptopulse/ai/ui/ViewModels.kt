package com.cryptopulse.ai.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import com.cryptopulse.ai.CryptoPulseApp
import com.cryptopulse.ai.data.AlertLog
import com.cryptopulse.ai.data.ChartCandle
import com.cryptopulse.ai.data.CoinInfo
import com.cryptopulse.ai.data.FearGreed
import com.cryptopulse.ai.data.ForecastResult
import com.cryptopulse.ai.data.FuturesInfo
import com.cryptopulse.ai.data.NewsItem
import com.cryptopulse.ai.data.PredictionRecord
import com.cryptopulse.ai.data.Ticker
import com.cryptopulse.ai.engine.Forecast
import com.cryptopulse.ai.work.AlertWorker
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject

private val Application.repo get() = (this as CryptoPulseApp).repo

// ===================================================================== Market
data class MarketRow(val base: String, val name: String, val ticker: Ticker?, val available: Boolean, val forecast: Forecast?, val inList: Boolean = true)

data class PanelData(
    val candles: List<ChartCandle>? = null,
    val failed: Boolean = false,
    val rank: Int? = null,
    val cap: Double? = null,
    val infoDone: Boolean = false,
)

data class MarketState(
    val rows: List<MarketRow> = emptyList(),
    val loading: Boolean = true,
    val error: String? = null,
    val fromCache: Boolean = false,
    val updatedAt: Long = 0,
    val query: String = "",
    val results: List<MarketRow> = emptyList(),
    val forecastHours: Int = 6,
    val modelProblem: String? = null,
    /** 0 = my order, 1 = volume, 2 = price, 3 = change; negative = ascending. */
    val sort: Int = 0,
    /** Search tab: 0 = all, 1 = most traded, 2 = top gainers. */
    val searchTab: Int = 0,
    val snack: String? = null,
    val undo: Pair<String, Int>? = null,
)

class MarketViewModel(app: Application) : AndroidViewModel(app) {
    private val repo = app.repo
    private val _s = MutableStateFlow(MarketState(forecastHours = repo.settings.alertHours))
    val state: StateFlow<MarketState> = _s
    private var tickers: Map<String, Ticker> = emptyMap()
    private var tradable: Set<String> = emptySet()
    private var names: Map<String, String> = emptyMap()
    private val forecasts = HashMap<String, Pair<Long, Forecast?>>()
    private var loop: Job? = null

    fun start() {
        if (loop?.isActive == true) return
        loop = viewModelScope.launch {
            while (isActive) {
                refresh()
                delay(3_000)
            }
        }
    }

    fun stop() { loop?.cancel() }

    private val _panels = MutableStateFlow<Map<String, PanelData>>(emptyMap())
    val panels: StateFlow<Map<String, PanelData>> = _panels
    private val panelAt = HashMap<String, Long>()

    /** Loads the expandable analysis panel: last 24h of 15m candles (Gate) + rank/market cap (CoinGecko). */
    fun loadPanel(base: String) {
        val now = System.currentTimeMillis()
        if (now - (panelAt[base] ?: 0L) < 60_000 && _panels.value[base]?.candles != null) return
        panelAt[base] = now
        viewModelScope.launch {
            val c = runCatching { withContext(Dispatchers.IO) { repo.gate.candles(base, "15m", 96) } }.getOrNull()
            _panels.update { it + (base to (it[base] ?: PanelData()).copy(candles = c, failed = c == null || c.size < 2)) }
            if (_panels.value[base]?.infoDone != true) {
                val i = runCatching { withContext(Dispatchers.IO) { repo.info.coinInfo(base) } }.getOrNull()
                _panels.update { it + (base to (it[base] ?: PanelData()).copy(rank = i?.rank, cap = i?.marketCap, infoDone = true)) }
            }
        }
    }

    fun retry() {
        _s.update { it.copy(loading = true, error = null) }
        viewModelScope.launch { refresh() }
    }

    private var allTickersAt = 0L

    suspend fun refresh() {
        try {
            if (tradable.isEmpty()) runCatching { repo.pairs() }.onSuccess { ps ->
                tradable = ps.filter { it.tradable }.map { it.base }.toSet()
                names = ps.associate { it.base to it.name }
            }
            val coins = repo.settings.homeCoins
            val got = coroutineScope {
                coins.map { b -> async { b to runCatching { repo.gate.ticker(b) } } }.awaitAll()
            }
            val map = HashMap(tickers)
            var anyOk = false
            var cache = false
            var savedAt = 0L
            var firstError: Throwable? = null
            for ((b, r) in got) {
                r.onSuccess { (t, f) ->
                    anyOk = true; cache = cache || f.fromCache; savedAt = maxOf(savedAt, f.savedAt)
                    if (t != null) map[b] = t else map.remove(b)
                }.onFailure { if (firstError == null && it !is com.cryptopulse.ai.data.ApiException) firstError = it; if (it is com.cryptopulse.ai.data.ApiException) map.remove(b) }
            }
            tickers = map
            if (!anyOk && firstError != null) throw firstError!!
            _s.update { it.copy(loading = false, error = null, fromCache = cache, updatedAt = savedAt) }
            rebuild()
            loadForecasts()
        } catch (e: Exception) {
            _s.update { it.copy(loading = false, error = errorText(e)) }
        }
    }

    private fun available(base: String) = tickers[base]?.last?.let { !it.isNaN() && it > 0 } == true &&
        (tradable.isEmpty() || base in tradable)

    private fun rebuild() {
        val h = repo.settings.alertHours
        var rows = repo.settings.homeCoins.map { b -> MarketRow(b, names[b].orEmpty(), tickers[b], available(b), forecasts[b]?.second) }
        val so = _s.value.sort
        if (so != 0) {
            val key: (MarketRow) -> Double = when (kotlin.math.abs(so)) {
                1 -> { r -> r.ticker?.quoteVolume ?: -1.0 }
                2 -> { r -> r.ticker?.last ?: -1.0 }
                else -> { r -> r.ticker?.changePct ?: -1e9 }
            }
            rows = if (so > 0) rows.sortedByDescending(key) else rows.sortedBy(key)
        }
        _s.update { it.copy(rows = rows, forecastHours = h, results = search(it.query, it.searchTab)) }
    }

    /** Tap a column header: descending → ascending → my order. */
    fun sortBy(col: Int) {
        val cur = _s.value.sort
        val next = when (cur) { col -> -col; -col -> 0; else -> col }
        _s.update { it.copy(sort = next) }
        rebuild()
    }

    fun setSearchTab(t: Int) {
        _s.update { it.copy(searchTab = t, results = search(it.query, t)) }
    }

    fun remove(base: String) {
        val cur = repo.settings.homeCoins
        val idx = cur.indexOf(base)
        if (idx < 0) return
        repo.settings.homeCoins = cur - base
        _s.update { it.copy(snack = "تم حذف $base من قائمتك", undo = base to idx) }
        rebuild()
        hideSnackLater()
    }

    fun undo() {
        val u = _s.value.undo ?: return
        val cur = repo.settings.homeCoins.toMutableList()
        if (u.first !in cur) cur.add(u.second.coerceIn(0, cur.size), u.first)
        repo.settings.homeCoins = cur
        _s.update { it.copy(snack = null, undo = null) }
        rebuild()
        viewModelScope.launch { loadForecasts() }
    }

    fun add(base: String) {
        val cur = repo.settings.homeCoins
        if (base !in cur) repo.settings.homeCoins = cur + base
        _s.update { it.copy(snack = "أُضيفت $base إلى قائمتك", undo = null) }
        rebuild()
        hideSnackLater()
        viewModelScope.launch { loadForecasts() }
    }

    fun watch(base: String) {
        val w = repo.settings.watched
        val on = base !in w
        repo.settings.watched = if (on) w + base else w - base
        _s.update { it.copy(snack = if (on) "سيصلك تنبيه عن $base" else "أُوقفت تنبيهات $base", undo = null) }
        hideSnackLater()
    }

    fun isWatched(base: String) = base in repo.settings.watched

    private var snackJob: Job? = null
    private fun hideSnackLater() {
        snackJob?.cancel()
        snackJob = viewModelScope.launch {
            delay(4000)
            _s.update { it.copy(snack = null, undo = null) }
        }
    }

    /** One model run per coin at most every 10 minutes (they are also logged for the accuracy screen). */
    private suspend fun loadForecasts() {
        if (repo.model() == null) {
            _s.update { it.copy(modelProblem = repo.modelProblem) }
            return
        }
        val h = repo.settings.alertHours
        for (b in repo.settings.homeCoins) {
            if (!available(b)) continue
            val old = forecasts[b]
            if (old != null && System.currentTimeMillis() - old.first < 10 * 60_000) continue
            val r = runCatching { repo.forecast(b) }.getOrNull() ?: continue
            forecasts[b] = System.currentTimeMillis() to r.forecasts?.firstOrNull { it.hours == h }
            rebuild()
        }
    }

    fun setQuery(q: String) {
        _s.update { it.copy(query = q, results = search(q, it.searchTab)) }
        if (q.isNotBlank() && System.currentTimeMillis() - allTickersAt > 120_000) {
            allTickersAt = System.currentTimeMillis()
            viewModelScope.launch {
                runCatching { repo.gate.tickers() }.onSuccess { (list, _) ->
                    val m = HashMap(tickers)
                    for (t in list) if (t.base !in repo.settings.homeCoins) m[t.base] = t
                    tickers = m
                    _s.update { it.copy(results = search(it.query, it.searchTab)) }
                }
            }
        }
    }

    private fun search(q: String, tab: Int): List<MarketRow> {
        val k = q.trim().uppercase()
        if (k.isEmpty()) return emptyList()
        val bases = (if (tradable.isNotEmpty()) tradable else tickers.keys)
        val home = repo.settings.homeCoins
        val found = bases.filter { it.contains(k) || names[it].orEmpty().uppercase().contains(k) }
        val sorted = when (tab) {
            1 -> found.sortedByDescending { tickers[it]?.quoteVolume ?: 0.0 }
            2 -> found.sortedByDescending { tickers[it]?.changePct ?: -1e9 }
            else -> found.sortedWith(compareBy<String> { if (it == k) 0 else if (it.startsWith(k)) 1 else 2 }
                .thenByDescending { tickers[it]?.quoteVolume ?: 0.0 })
        }
        return sorted.take(60).map { MarketRow(it, names[it].orEmpty(), tickers[it], available(it), null, it in home) }
    }

}

// ===================================================================== Detail
data class DetailState(
    val base: String,
    val ticker: Ticker? = null,
    val interval: String = "1h",
    val chart: List<ChartCandle> = emptyList(),
    val chartError: String? = null,
    val forecast: ForecastResult? = null,
    val forecastLoading: Boolean = true,
    val forecastError: String? = null,
    /** Extent of the forecast zone in hours (chips: 1h … 6 months). */
    val selectedHours: Int = 24,
    /** Forecast cursor, minutes after the model's anchor; 0 = no cursor. Moves by the chart interval. */
    val cursorMin: Int = 0,
    val live: Boolean = false,
    val tab: Int = 0,
    val info: CoinInfo? = null,
    val infoState: String? = null,
    val futures: FuturesInfo? = null,
    val fearGreed: FearGreed? = null,
    val analysisLoaded: Boolean = false,
    val news: List<NewsItem>? = null,
    val newsError: String? = null,
    val history: List<PredictionRecord> = emptyList(),
    val fromCache: Boolean = false,
    val isHome: Boolean = false,
    val isWatched: Boolean = false,
)

class DetailViewModel(app: Application, private val base: String) : AndroidViewModel(app) {
    private val repo = app.repo
    private val _s = MutableStateFlow(
        DetailState(base, isHome = base in repo.settings.homeCoins, isWatched = base in repo.settings.watched)
    )
    val state: StateFlow<DetailState> = _s
    private var loop: Job? = null

    private var forecastAt = 0L

    init {
        loadForecast()
    }

    fun start() {
        if (System.currentTimeMillis() - forecastAt > 5 * 60_000 && !_s.value.forecastLoading) loadForecast()
        if (loop?.isActive == true) return
        loop = viewModelScope.launch {
            var n = 0
            while (isActive) {
                // price every ~2 s (small request); candles every ~10 s (or at once when empty)
                if (n % 5 == 0 || _s.value.chart.isEmpty()) loadLive() else tickLive()
                n++
                delay(2_000)
            }
        }
    }

    fun stop() { loop?.cancel(); _s.update { it.copy(live = false) } }

    /** Light poll: only the ticker; the last candle's close follows the live price. */
    private suspend fun tickLive() {
        try {
            val (t, f) = repo.gate.ticker(base)
            if (t == null) return
            _s.update { st ->
                val ch = st.chart
                val patched = if (ch.isEmpty() || t.last.isNaN() || t.last <= 0) ch else {
                    val l = ch.last()
                    val k = l.c
                    ch.dropLast(1) + l.copy(c = k.copy(c = t.last, h = maxOf(k.h, t.last), l = minOf(k.l, t.last)))
                }
                st.copy(ticker = t, chart = patched, live = !f.fromCache, fromCache = f.fromCache)
            }
        } catch (e: Exception) {
            _s.update { it.copy(live = false) }
        }
    }

    private suspend fun loadLive() {
        try {
            val (t, f) = repo.gate.ticker(base)
            val ch = repo.gate.candles(base, apiInterval(_s.value.interval), 200)
            _s.update { it.copy(ticker = t, chart = ch, chartError = null, fromCache = f.fromCache, live = !f.fromCache) }
        } catch (e: Exception) {
            _s.update { it.copy(chartError = errorText(e), live = false) }
        }
    }

    fun loadForecast() {
        forecastAt = System.currentTimeMillis()
        _s.update { it.copy(forecastLoading = true, forecastError = null) }
        viewModelScope.launch {
            try {
                runCatching { repo.resolvePending() }
                val r = repo.forecast(base)
                val hist = withContext(Dispatchers.IO) { repo.db.forCoin(base) }
                _s.update { it.copy(forecast = r, forecastLoading = false, history = hist) }
            } catch (e: Exception) {
                _s.update { it.copy(forecastLoading = false, forecastError = errorText(e)) }
            }
        }
    }

    fun setInterval(i: String) {
        _s.update {
            val c = if (it.cursorMin > 0) com.cryptopulse.ai.engine.ForecastCurve.snap(it.cursorMin.toDouble(), com.cryptopulse.ai.engine.ForecastCurve.stepMinutes(i), it.selectedHours * 60) else 0
            it.copy(interval = i, chart = emptyList(), cursorMin = c)
        }
        viewModelScope.launch { loadLive() }
    }

    /** Chooses the extent of the forecast zone; the cursor jumps to its end. */
    fun selectHours(h: Int) = _s.update { it.copy(selectedHours = h, cursorMin = h * 60) }

    /** Finger drag/tap on the zone: snaps to the interval step. */
    fun setCursor(minutes: Double) = _s.update {
        val step = com.cryptopulse.ai.engine.ForecastCurve.stepMinutes(it.interval)
        it.copy(cursorMin = com.cryptopulse.ai.engine.ForecastCurve.snap(minutes, step, it.selectedHours * 60))
    }

    fun clearCursor() = _s.update { it.copy(cursorMin = 0) }

    /** ◀ ▶ buttons: exactly one interval step. */
    fun step(dir: Int) = _s.update {
        val step = com.cryptopulse.ai.engine.ForecastCurve.stepMinutes(it.interval)
        val max = it.selectedHours * 60
        val next = if (it.cursorMin == 0) (if (dir > 0) step else max) else it.cursorMin + dir * step
        it.copy(cursorMin = if (next < step) 0 else minOf(next, max).let { v -> if (v >= max) max else v })
    }

    fun setTab(t: Int) {
        _s.update { it.copy(tab = t) }
        val st = _s.value
        when (t) {
            1 -> if (st.info == null && st.infoState != "loading") loadInfo()
            2 -> if (!st.analysisLoaded) loadAnalysis()
            3 -> if (st.news == null) loadNews()
        }
    }

    fun loadInfo() {
        _s.update { it.copy(infoState = "loading") }
        viewModelScope.launch {
            try {
                val i = repo.info.coinInfo(base)
                _s.update { it.copy(info = i, infoState = if (i == null) "لم نجد هذه العملة في CoinGecko." else null) }
            } catch (e: Exception) {
                _s.update { it.copy(infoState = errorText(e)) }
            }
        }
    }

    private fun loadAnalysis() {
        _s.update { it.copy(analysisLoaded = true) }
        viewModelScope.launch {
            val fu = runCatching { repo.gate.futures(base) }.getOrNull()
            val fg = runCatching { repo.info.fearGreed() }.getOrNull()
            _s.update { it.copy(futures = fu, fearGreed = fg) }
        }
    }

    fun loadNews() {
        _s.update { it.copy(newsError = null) }
        viewModelScope.launch {
            try {
                val name = _s.value.info?.name ?: runCatching { repo.info.coinInfo(base) }.getOrNull()?.name
                val n = repo.info.news(base, name)
                _s.update { it.copy(news = n, newsError = if (n.isEmpty()) "تعذّر تحميل الأخبار." else null) }
            } catch (e: Exception) {
                _s.update { it.copy(newsError = errorText(e)) }
            }
        }
    }

    fun toggleHome() {
        val cur = repo.settings.homeCoins
        repo.settings.homeCoins = if (base in cur) cur - base else cur + base
        _s.update { it.copy(isHome = base in repo.settings.homeCoins) }
    }

    fun toggleWatch() {
        val cur = repo.settings.watched
        repo.settings.watched = if (base in cur) cur - base else cur + base
        _s.update { it.copy(isWatched = base in repo.settings.watched) }
    }

    companion object {
        val INTERVALS = listOf("1m", "15m", "1h", "4h", "1D", "1W")
        fun apiInterval(i: String) = when (i) { "1D" -> "1d"; "1W" -> "7d"; else -> i }
    }
}

// =================================================================== Accuracy
data class LiveStats(val total: Int, val ok: Int, val byHours: Map<Int, Pair<Int, Int>>, val byCoin: Map<String, Pair<Int, Int>>)

data class AccuracyState(val metrics: JSONObject? = null, val live: LiveStats? = null, val pending: Int = 0, val loading: Boolean = true)

class AccuracyViewModel(app: Application) : AndroidViewModel(app) {
    private val repo = app.repo
    private val _s = MutableStateFlow(AccuracyState())
    val state: StateFlow<AccuracyState> = _s

    init { refresh() }

    fun refresh() {
        _s.update { it.copy(loading = true) }
        viewModelScope.launch {
            runCatching { repo.resolvePending() }
            val all = withContext(Dispatchers.IO) { repo.db.resolvedAll() }
            val pending = withContext(Dispatchers.IO) { repo.db.pending(Long.MAX_VALUE / 4).size }
            fun agg(list: List<PredictionRecord>) = list.size to list.count { it.success == true }
            val live = LiveStats(
                total = all.size, ok = all.count { it.success == true },
                byHours = all.groupBy { it.hours }.mapValues { agg(it.value) }.toSortedMap(),
                byCoin = all.groupBy { it.coin }.mapValues { agg(it.value) }.toSortedMap(),
            )
            _s.update { it.copy(metrics = repo.metrics(), live = live, pending = pending, loading = false) }
        }
    }
}

// ===================================================================== Alerts
data class AlertsState(
    val up: Boolean, val down: Boolean, val trend: Boolean, val vol: Boolean,
    val threshold: Float, val hours: Int, val watched: Set<String>, val candidates: List<String>,
    val log: List<AlertLog> = emptyList(), val checking: Boolean = false,
)

class AlertsViewModel(app: Application) : AndroidViewModel(app) {
    private val repo = app.repo
    private val s = repo.settings
    private val _s = MutableStateFlow(read())
    val state: StateFlow<AlertsState> = _s

    init { loadLog() }

    private fun read() = AlertsState(s.alertUp, s.alertDown, s.alertTrend, s.alertVolatility, s.threshold, s.alertHours,
        s.watched, (s.homeCoins + s.watched).distinct())

    private fun loadLog() = viewModelScope.launch {
        val l = withContext(Dispatchers.IO) { repo.db.alerts() }
        _s.update { it.copy(log = l) }
    }

    fun set(up: Boolean? = null, down: Boolean? = null, trend: Boolean? = null, vol: Boolean? = null,
            threshold: Float? = null, hours: Int? = null) {
        up?.let { s.alertUp = it }; down?.let { s.alertDown = it }; trend?.let { s.alertTrend = it }
        vol?.let { s.alertVolatility = it }; threshold?.let { s.threshold = it }; hours?.let { s.alertHours = it }
        _s.update { read().copy(log = it.log) }
    }

    fun toggleWatch(c: String) {
        s.watched = if (c in s.watched) s.watched - c else s.watched + c
        _s.update { read().copy(log = it.log) }
    }

    fun checkNow() {
        WorkManager.getInstance(getApplication()).enqueue(OneTimeWorkRequestBuilder<AlertWorker>().build())
        _s.update { it.copy(checking = true) }
        viewModelScope.launch {
            delay(8000)
            loadLog()
            _s.update { it.copy(checking = false) }
        }
    }
}
