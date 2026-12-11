package com.cryptopulse.ai.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.cryptopulse.ai.CryptoPulseApp
import com.cryptopulse.ai.data.Fundamentals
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
    val marketRet1y: Double? = null,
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
        viewModelScope.launch {
            runCatching { repo.quote(MARKET_SYMBOL) }.onSuccess { q -> _state.update { it.copy(marketRet1y = q.ret1y) } }
        }
    }

    fun symbolsOf(tab: Int, favorites: List<String>): List<String> =
        if (tab == 0) favorites else Group.entries[tab - 1].symbols

    fun setTab(t: Int) {
        _state.update { it.copy(tab = t) }
        load()
    }

    fun refresh() {
        _state.update { it.copy(quotes = emptyMap(), failed = emptySet()) }
        load(force = true)
    }

    fun load(force: Boolean = false) {
        val s = _state.value
        val need = (symbolsOf(s.tab, s.favorites) + s.hits.map { it.symbol }).filter { force || it !in s.quotes }
        if (need.isEmpty()) { _state.update { it.copy(loading = false) }; return }
        _state.update { it.copy(loading = true) }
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
)

class DetailViewModel(app: Application, private val symbol: String) : AndroidViewModel(app) {
    private val repo = app.repo
    private val _state = MutableStateFlow(DetailState(favorite = repo.settings.isFavorite(symbol)))
    val state: StateFlow<DetailState> = _state

    init { load() }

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

    fun setHorizon(i: Int) = _state.update { it.copy(horizonIndex = i) }

    fun toggleFavorite() {
        repo.settings.toggleFavorite(symbol)
        _state.update { it.copy(favorite = repo.settings.isFavorite(symbol)) }
    }
}

fun metricsOf(app: Application) = app.repo.metrics()
