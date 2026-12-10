package com.cryptopulse.ai.data

import android.util.Xml
import com.cryptopulse.ai.engine.Candle
import org.json.JSONArray
import org.json.JSONObject
import org.xmlpull.v1.XmlPullParser
import java.net.URLEncoder
import java.text.SimpleDateFormat
import java.util.Locale

data class Ticker(
    val base: String,
    val last: Double,
    val changePct: Double,
    val high24: Double,
    val low24: Double,
    val baseVolume: Double,
    val quoteVolume: Double,
    val bid: Double,
    val ask: Double,
)

data class PairInfo(val base: String, val name: String, val tradable: Boolean)

data class ChartCandle(val c: Candle, val closed: Boolean)

data class FuturesInfo(val fundingRate: Double?, val openInterestUsd: Double?, val longShortRatio: Double?)

data class CoinInfo(
    val id: String,
    val name: String,
    val rank: Int?,
    val marketCap: Double?,
    val fdv: Double?,
    val circulating: Double?,
    val total: Double?,
    val max: Double?,
    val ath: Double?,
    val athDate: String?,
    val atl: Double?,
    val atlDate: String?,
    val genesis: String?,
    val description: String,
    val links: List<Pair<String, String>>,
)

data class NewsItem(val title: String, val link: String, val source: String, val time: Long, val matchesCoin: Boolean)

data class FearGreed(val value: Int, val label: String)

private fun JSONObject.dbl(k: String): Double = optString(k, "").toDoubleOrNull() ?: Double.NaN

/** Gate.io public Spot / Futures API v4 — no key needed. */
class GateApi(private val net: Net) {
    private val host = "https://api.gateio.ws/api/v4"

    /** All USDT tickers (about 1 MB — used for search only). */
    suspend fun tickers(): Pair<List<Ticker>, Fetched> = parseTickers(net.get("$host/spot/tickers"))

    /** One pair's ticker (small request, used for live prices). */
    suspend fun ticker(base: String): Pair<Ticker?, Fetched> {
        val (l, f) = parseTickers(net.get("$host/spot/tickers?currency_pair=${base}_USDT"))
        return l.firstOrNull() to f
    }

    private fun parseTickers(f: Fetched): Pair<List<Ticker>, Fetched> {
        val arr = JSONArray(f.text)
        val out = ArrayList<Ticker>(arr.length())
        for (i in 0 until arr.length()) {
            val o = arr.getJSONObject(i)
            val pair = o.optString("currency_pair")
            if (!pair.endsWith("_USDT")) continue
            out += Ticker(
                base = pair.removeSuffix("_USDT"),
                last = o.dbl("last"), changePct = o.dbl("change_percentage"),
                high24 = o.dbl("high_24h"), low24 = o.dbl("low_24h"),
                baseVolume = o.dbl("base_volume"), quoteVolume = o.dbl("quote_volume"),
                bid = o.dbl("highest_bid"), ask = o.dbl("lowest_ask"),
            )
        }
        return out to f
    }

    suspend fun pairs(): List<PairInfo> {
        val arr = JSONArray(net.get("$host/spot/currency_pairs").text)
        val out = ArrayList<PairInfo>(arr.length())
        for (i in 0 until arr.length()) {
            val o = arr.getJSONObject(i)
            if (o.optString("quote") != "USDT") continue
            out += PairInfo(o.optString("base"), o.optString("base_name", ""), o.optString("trade_status") == "tradable")
        }
        return out
    }

    /** Most recent candles, oldest first. interval: 1m 15m 1h 4h 1d 7d. Max 1000. */
    suspend fun candles(base: String, interval: String, limit: Int): List<ChartCandle> {
        val f = net.get("$host/spot/candlesticks?currency_pair=${base}_USDT&interval=$interval&limit=$limit")
        return parseCandles(f.text)
    }

    /**
     * Latest perpetual funding settlements for BASE_USDT, ascending (unix seconds, rate).
     * Empty when the coin has no perpetual or the call fails: the model then runs with has_fund = 0,
     * exactly as it was trained for such coins.
     */
    suspend fun funding(base: String): List<Pair<Long, Double>> = runCatching {
        val arr = JSONArray(net.get("$host/futures/usdt/funding_rate?contract=${base}_USDT&limit=30").text)
        val out = ArrayList<Pair<Long, Double>>(arr.length())
        for (i in 0 until arr.length()) {
            val o = arr.getJSONObject(i)
            out += o.getLong("t") to o.getString("r").toDouble()
        }
        out.sortBy { it.first }
        out as List<Pair<Long, Double>>
    }.getOrDefault(emptyList())

    /** Candles in a time range (unix seconds), max 1000 points. */
    suspend fun candlesRange(base: String, interval: String, from: Long, to: Long): List<ChartCandle> {
        val f = net.get("$host/spot/candlesticks?currency_pair=${base}_USDT&interval=$interval&from=$from&to=$to", allowCache = false)
        return parseCandles(f.text)
    }

    private fun parseCandles(text: String): List<ChartCandle> {
        val arr = JSONArray(text)
        val out = ArrayList<ChartCandle>(arr.length())
        for (i in 0 until arr.length()) {
            val r = arr.getJSONArray(i)
            // [t, quote_volume, close, high, low, open, base_volume, window_closed]
            val closed = r.length() < 8 || r.optString(7) == "true"
            out += ChartCandle(
                Candle(
                    t = r.getString(0).toLong(),
                    o = r.getString(5).toDouble(), h = r.getString(3).toDouble(),
                    l = r.getString(4).toDouble(), c = r.getString(2).toDouble(),
                    v = r.getString(1).toDouble(),
                ), closed,
            )
        }
        return out.sortedBy { it.c.t }
    }

    suspend fun futures(base: String): FuturesInfo? {
        val c = runCatching { JSONObject(net.get("$host/futures/usdt/contracts/${base}_USDT").text) }.getOrNull() ?: return null
        val stats = runCatching {
            JSONArray(net.get("$host/futures/usdt/contract_stats?contract=${base}_USDT&interval=1h&limit=1").text)
        }.getOrNull()
        val s = if (stats != null && stats.length() > 0) stats.getJSONObject(stats.length() - 1) else null
        return FuturesInfo(
            fundingRate = c.optString("funding_rate").toDoubleOrNull(),
            openInterestUsd = s?.optString("open_interest_usd")?.toDoubleOrNull(),
            longShortRatio = s?.optString("lsr_account")?.toDoubleOrNull(),
        )
    }
}

/** Coin facts (CoinGecko), market mood (alternative.me) and news (RSS). */
class InfoApi(private val net: Net) {

    suspend fun coinInfo(symbol: String): CoinInfo? {
        val q = URLEncoder.encode(symbol, "UTF-8")
        val s = JSONObject(net.get("https://api.coingecko.com/api/v3/search?query=$q").text)
        val coins = s.optJSONArray("coins") ?: return null
        var best: JSONObject? = null
        for (i in 0 until coins.length()) {
            val o = coins.getJSONObject(i)
            if (!o.optString("symbol").equals(symbol, ignoreCase = true)) continue
            val r = o.optInt("market_cap_rank", Int.MAX_VALUE).let { if (it == 0) Int.MAX_VALUE else it }
            val br = best?.optInt("market_cap_rank", Int.MAX_VALUE)?.let { if (it == 0) Int.MAX_VALUE else it } ?: Int.MAX_VALUE
            if (best == null || r < br) best = o
        }
        val id = best?.optString("id") ?: return null
        val d = JSONObject(net.get("https://api.coingecko.com/api/v3/coins/$id?localization=false&tickers=false&market_data=true&community_data=false&developer_data=false&sparkline=false").text)
        val md = d.optJSONObject("market_data")
        fun usd(k: String): Double? = md?.optJSONObject(k)?.let { if (it.has("usd") && !it.isNull("usd")) it.getDouble("usd") else null }
        fun num(k: String): Double? = if (md != null && md.has(k) && !md.isNull(k)) md.getDouble(k) else null
        fun date(k: String): String? = md?.optJSONObject(k)?.optString("usd")?.take(10)?.ifBlank { null }
        val links = ArrayList<Pair<String, String>>()
        d.optJSONObject("links")?.let { l ->
            l.optJSONArray("homepage")?.optString(0)?.takeIf { it.isNotBlank() }?.let { links += "الموقع الرسمي" to it }
            l.optJSONArray("blockchain_site")?.optString(0)?.takeIf { it.isNotBlank() }?.let { links += "مستكشف الكتل" to it }
            l.optJSONObject("repos_url")?.optJSONArray("github")?.optString(0)?.takeIf { it.isNotBlank() }?.let { links += "GitHub" to it }
            l.optString("whitepaper").takeIf { it.isNotBlank() && it != "null" }?.let { links += "الورقة البيضاء" to it }
        }
        val desc = d.optJSONObject("description")?.let { it.optString("ar").ifBlank { it.optString("en") } } ?: ""
        return CoinInfo(
            id = id, name = d.optString("name"),
            rank = if (d.has("market_cap_rank") && !d.isNull("market_cap_rank")) d.getInt("market_cap_rank") else null,
            marketCap = usd("market_cap"), fdv = usd("fully_diluted_valuation"),
            circulating = num("circulating_supply"), total = num("total_supply"), max = num("max_supply"),
            ath = usd("ath"), athDate = date("ath_date"), atl = usd("atl"), atlDate = date("atl_date"),
            genesis = d.optString("genesis_date").takeIf { it.isNotBlank() && it != "null" },
            description = desc.replace(Regex("<[^>]*>"), "").trim(),
            links = links,
        )
    }

    suspend fun fearGreed(): FearGreed? {
        val o = JSONObject(net.get("https://api.alternative.me/fng/?limit=1").text)
        val d = o.optJSONArray("data")?.optJSONObject(0) ?: return null
        return FearGreed(d.optString("value").toIntOrNull() ?: return null, d.optString("value_classification"))
    }

    private val feeds = listOf(
        "Cointelegraph" to "https://cointelegraph.com/rss",
        "CoinDesk" to "https://www.coindesk.com/arc/outboundfeeds/rss/",
        "Decrypt" to "https://decrypt.co/feed",
    )

    suspend fun news(symbol: String, name: String?): List<NewsItem> {
        val words = listOfNotNull(symbol, name).filter { it.length >= 3 }.map { it.lowercase() }
        val all = ArrayList<NewsItem>()
        for ((src, url) in feeds) {
            val text = runCatching { net.get(url).text }.getOrNull() ?: continue
            all += runCatching { parseRss(text, src, words) }.getOrDefault(emptyList())
        }
        return all.distinctBy { it.link }.sortedWith(compareByDescending<NewsItem> { it.matchesCoin }.thenByDescending { it.time }).take(40)
    }

    private fun parseRss(xml: String, source: String, words: List<String>): List<NewsItem> {
        val p = Xml.newPullParser()
        p.setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, false)
        p.setInput(xml.reader())
        val out = ArrayList<NewsItem>()
        var inItem = false
        var title = ""
        var link = ""
        var date = ""
        var tag = ""
        val fmt = SimpleDateFormat("EEE, dd MMM yyyy HH:mm:ss Z", Locale.ENGLISH)
        while (p.eventType != XmlPullParser.END_DOCUMENT) {
            when (p.eventType) {
                XmlPullParser.START_TAG -> {
                    tag = p.name
                    if (tag == "item") { inItem = true; title = ""; link = ""; date = "" }
                }
                XmlPullParser.TEXT, XmlPullParser.CDSECT -> if (inItem) when (tag) {
                    "title" -> title += p.text
                    "link" -> link += p.text
                    "pubDate" -> date += p.text
                }
                XmlPullParser.END_TAG -> {
                    if (p.name == "item" && inItem) {
                        val t = title.trim()
                        val low = " " + t.lowercase() + " "
                        val match = words.any { w -> Regex("[^a-z0-9]" + Regex.escape(w) + "[^a-z0-9]").containsMatchIn(low) }
                        val time = runCatching { fmt.parse(date.trim())!!.time }.getOrDefault(0L)
                        if (t.isNotEmpty() && link.isNotBlank()) out += NewsItem(t, link.trim(), source, time, match)
                        inItem = false
                    }
                    tag = ""
                }
            }
            p.nextToken()
        }
        return out
    }
}
