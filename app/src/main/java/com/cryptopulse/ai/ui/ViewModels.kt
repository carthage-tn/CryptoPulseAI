package com.cryptopulse.ai.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.cryptopulse.ai.CryptoPulseApp
import com.cryptopulse.ai.data.ChartData
import com.cryptopulse.ai.data.ChartRange
import com.cryptopulse.ai.data.Fundamentals
import com.cryptopulse.ai.data.Interval
import com.cryptopulse.ai.data.Live
import com.cryptopulse.ai.engine.Candle
import kotlinx.coroutines.isActive
import com.cryptopulse.ai.data.Group
import com.cryptopulse.ai.data.MARKET_SYMBOL
import com.cryptopulse.ai.data.Quote
import com.cryptopulse.ai.data.SearchHit
import com.cryptopulse.ai.data.StockResult
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay

private val Application.repo get() = (this as CryptoPulseApp).repo

// ===================================================================== Home
/** tab: 0 = favourites, 1.. = Group.entries[tab - 1]. */
data class HomeState(
    val tab: Int = 1,
    val quotes: Map<String, Quote> = emptyMap(),
    val failed: Set<String> = emptySet(),
    val favorites: List<String> = emptyList(),
    /** 1-year return of each market index, keyed by index symbol. */
    val marketRets: Map<String, Double> = emptyMap(),
    /** true = the stock's market is open now, false = closed (unknown until the first live check). */
    val open: Map<String, Boolean> = emptyMap(),
    /** When a closed market opens next (epoch seconds), keyed by stock symbol. */
    val nextOpen: Map<String, Long> = emptyMap(),
    val loading: Boolean = true,
    val query: String = "",
    val hits: List<SearchHit> = emptyList(),
    val searching: Boolean = false,
    val searchError: String? = null,
)

class HomeViewModel(app: Application) : AndroidViewModel(app) {
    private val repo = app.repo
    private val _state = MutableStateFlow(HomeState(favorites = repo.settings.favorites()))
    val state: StateFlow<HomeState> = _state
    private var searchJob: Job? = null
    private val gate = Semaphore(4)

    init {
        load()
    }

    fun symbolsOf(tab: Int, favorites: List<String>): List<String> =
        if (tab == 0) favorites else Group.entries[tab - 1].symbols

    /** Re-reads the saved favourites (they change in the detail screen) and loads any new ones. */
    fun syncFavorites() {
        val f = repo.settings.favorites()
        if (f != _state.value.favorites) {
            _state.update { it.copy(favorites = f) }
            load()
        }
    }

    fun setTab(t: Int) {
        _state.update { it.copy(tab = t) }
        load()
    }

    fun refresh() {
        _state.update { it.copy(quotes = emptyMap(), failed = emptySet(), marketRets = emptyMap()) }
        load(force = true)
    }

    fun load(force: Boolean = false) {
        val s = _state.value
        val need = (symbolsOf(s.tab, s.favorites) + s.hits.map { it.symbol }).filter { force || it !in s.quotes }
        if (need.isEmpty()) { _state.update { it.copy(loading = false) }; return }
        _state.update { it.copy(loading = true) }
        val benches = need.mapNotNull { com.cryptopulse.ai.data.Regions.benchmark(it) }.distinct().filter { it !in s.marketRets }
        for (b in benches) {
            viewModelScope.launch {
                runCatching { repo.quote(b) }.onSuccess { q ->
                    q.ret1y?.let { r -> _state.update { st -> st.copy(marketRets = st.marketRets + (b to r)) } }
                }
            }
        }
        viewModelScope.launch {
            coroutineScope {
                need.map { sym ->
                    async {
                        gate.withPermit {
                            runCatching { repo.quote(sym) }
                                .onSuccess { q -> _state.update { st -> st.copy(quotes = st.quotes + (sym to q), failed = st.failed - sym) } }
                                .onFailure { _state.update { st -> st.copy(failed = st.failed + sym) } }
                        }
                    }
                }.awaitAll()
            }
            _state.update { it.copy(loading = false) }
        }
    }

    private var liveJob: Job? = null

    /** Refreshes the prices of open markets every second while the screen is shown; closed ones are re-checked every 30 s. */
    fun startLive() {
        if (liveJob?.isActive == true) return
        liveJob = viewModelScope.launch {
            var tick = 0
            while (isActive) {
                delay(1000)
                tick++
                val s = _state.value
                val syms = (symbolsOf(s.tab, s.favorites) + s.hits.map { it.symbol }).distinct().filter { it in s.quotes }.take(16)
                    .filter { s.open[it] != false || tick % 30 == 0 }
                coroutineScope {
                    syms.map { sym ->
                        async {
                            gate.withPermit {
                                runCatching { repo.yahoo.live(sym) }.onSuccess { l ->
                                    _state.update { st ->
                                        val q = st.quotes[sym]
                                        if (q == null) st
                                        else st.copy(
                                            quotes = st.quotes + (sym to q.copy(
                                                price = l.price, prevClose = if (l.prevClose > 0.0) l.prevClose else q.prevClose)),
                                            open = if (l.open != null) st.open + (sym to l.open) else st.open,
                                            nextOpen = if (l.nextOpen != null) st.nextOpen + (sym to l.nextOpen) else st.nextOpen - sym)
                                    }
                                }
                            }
                        }
                    }.awaitAll()
                }
            }
        }
    }

    fun stopLive() {
        liveJob?.cancel()
        liveJob = null
    }

    fun toggleFavorite(sym: String) {
        val l = repo.settings.toggleFavorite(sym)
        _state.update { it.copy(favorites = l) }
    }

    fun setQuery(q: String) {
        _state.update { it.copy(query = q, searchError = null) }
        searchJob?.cancel()
        if (q.isBlank()) { _state.update { it.copy(hits = emptyList(), searching = false) }; return }
        searchJob = viewModelScope.launch {
            delay(450)
            _state.update { it.copy(searching = true) }
            runCatching { repo.yahoo.search(q.trim()) }
                .onSuccess { h -> _state.update { it.copy(hits = h, searching = false) }; load() }
                .onFailure { e -> _state.update { it.copy(searching = false, searchError = errorText(e)) } }
        }
    }
}

// ===================================================================== Detail
data class DetailState(
    val quote: Quote? = null,
    val result: StockResult? = null,
    val fundamentals: Fundamentals? = null,
    val fundamentalsNote: String? = null,
    val loading: Boolean = true,
    val error: String? = null,
    val horizonIndex: Int = 0,
    val favorite: Boolean = false,
    val range: ChartRange = ChartRange.R1Y,
    /** null = the range's default candle size. */
    val interval: Interval? = null,
    val candles: Boolean = false,
    val chartBars: List<Candle> = emptyList(),
    val chartLoading: Boolean = true,
    val chartError: String? = null,
    val chartNote: String? = null,
    val live: Live? = null,
) {
    val effInterval: Interval get() = interval ?: range.default
}

class DetailViewModel(app: Application, private val symbol: String) : AndroidViewModel(app) {
    private val repo = app.repo
    private val _state = MutableStateFlow(DetailState(favorite = repo.settings.isFavorite(symbol)))
    val state: StateFlow<DetailState> = _state
    private var chartJob: Job? = null
    private var liveJob: Job? = null

    init { load(); loadChart() }

    fun load() {
        _state.update { it.copy(loading = true, error = null) }
        viewModelScope.launch {
            val q = runCatching { repo.quote(symbol) }
            q.onSuccess { qq -> _state.update { it.copy(quote = qq) } }
            val r = runCatching { repo.stock(symbol) }
            r.onSuccess { rr -> _state.update { it.copy(result = rr, loading = false) } }
                .onFailure { e -> _state.update { it.copy(loading = false, error = errorText(e)) } }
            val us = r.getOrNull()?.isUs ?: repo.isUs(symbol)
            if (us) {
                val price = q.getOrNull()?.price ?: r.getOrNull()?.bars?.lastOrNull()?.c ?: 0.0
                runCatching { repo.fundamentals(symbol, price) }
                    .onSuccess { f -> _state.update { it.copy(fundamentals = f, fundamentalsNote = if (f == null) "لا تتوفر بيانات أساسية لهذا السهم." else null) } }
                    .onFailure { e -> _state.update { it.copy(fundamentalsNote = "تعذّر تحميل الأساسيات: " + errorText(e)) } }
            } else {
                _state.update { it.copy(fundamentalsNote = "الأساسيات متاحة للأسهم الأمريكية فقط في هذه النسخة.") }
            }
        }
    }

    fun loadChart() {
        chartJob?.cancel()
        val st = _state.value
        val iv = st.effInterval
        val rg = st.range
        _state.update { it.copy(chartLoading = true, chartError = null) }
        chartJob = viewModelScope.launch {
            runCatching { repo.yahoo.bars(symbol, iv) }
                .onSuccess { all ->
                    val clipped = ChartData.clip(all, rg)
                    var note: String? = null
                    if (rg.windowSec > 0 && all.isNotEmpty() && all.first().t > all.last().t - rg.windowSec + rg.windowSec / 5) {
                        note = "أقصى تاريخ متاح لهذا الفاصل أقصر من المدة المختارة."
                    }
                    _state.update { it.copy(chartBars = clipped, chartLoading = false, chartNote = note) }
                }
                .onFailure { e -> _state.update { it.copy(chartLoading = false, chartError = errorText(e), chartBars = emptyList()) } }
        }
    }

    fun setRange(r: ChartRange) {
        _state.update { it.copy(range = r, interval = null) }
        loadChart()
    }

    fun setInterval(i: Interval?) {
        _state.update { it.copy(interval = i) }
        loadChart()
    }

    fun toggleCandles() = _state.update { it.copy(candles = !it.candles) }

    /** Polls the latest price every second while the screen is visible. */
    fun startLive() {
        if (liveJob?.isActive == true) return
        liveJob = viewModelScope.launch {
            var tick = 0
            while (isActive) {
                runCatching { repo.yahoo.live(symbol) }.onSuccess { l -> _state.update { it.copy(live = l) } }
                tick++
                // refresh the candles of short intervals about once a minute so new bars appear
                if (tick % 60 == 0 && _state.value.effInterval.intraday) loadChartQuiet()
                delay(1000)
            }
        }
    }

    private suspend fun loadChartQuiet() {
        val st = _state.value
        runCatching { repo.yahoo.bars(symbol, st.effInterval) }.onSuccess { all ->
            _state.update { it.copy(chartBars = ChartData.clip(all, st.range)) }
        }
    }

    fun stopLive() {
        liveJob?.cancel()
        liveJob = null
    }

    fun setHorizon(i: Int) = _state.update { it.copy(horizonIndex = i) }

    fun toggleFavorite() {
        repo.settings.toggleFavorite(symbol)
        _state.update { it.copy(favorite = repo.settings.isFavorite(symbol)) }
    }
}

fun metricsOf(app: Application, region: com.cryptopulse.ai.data.Region = com.cryptopulse.ai.data.Regions.US) = app.repo.metrics(region)
