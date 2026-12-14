package com.cryptopulse.ai.data

import com.cryptopulse.ai.engine.Candle
import com.cryptopulse.ai.ui.Fmt
import org.json.JSONObject
import java.net.URLEncoder

/** Quote summary for the list (from the 1-year daily chart). */
data class Quote(
    val symbol: String,
    val name: String,
    val currency: String,
    val price: Double,
    val prevClose: Double,
    val ret1y: Double?,
    val exchange: String,
) {
    val dayPct: Double get() = if (prevClose > 0) (price / prevClose - 1.0) * 100.0 else 0.0
}

data class SearchHit(val symbol: String, val name: String, val exchange: String)

/** Daily bars + metadata from Yahoo Finance's public chart endpoint (no key). */
class YahooApi(private val net: Net) {
    private val hosts = listOf("https://query1.finance.yahoo.com", "https://query2.finance.yahoo.com")

    private suspend fun chartText(symbol: String, range: String): Fetched {
        val sym = URLEncoder.encode(symbol, "UTF-8")
        var last: Exception? = null
        for (h in hosts) {
            try {
                return net.get("$h/v8/finance/chart/$sym?" + (if (range == "max") "period1=315532800&period2=${System.currentTimeMillis() / 1000 + 86400}" else "range=$range") + "&interval=1d&includeAdjustedClose=true")
            } catch (e: ApiException) {
                last = e
                if (e.code == 404) break
            } catch (e: OfflineException) {
                last = e
            }
        }
        throw last ?: OfflineException("offline")
    }

    private suspend fun getPath(path: String, cache: Boolean): Fetched {
        var last: Exception? = null
        for (h in hosts) {
            try {
                return net.get(h + path, allowCache = cache)
            } catch (e: ApiException) {
                last = e
                if (e.code == 404) break
            } catch (e: OfflineException) {
                last = e
            }
        }
        throw last ?: OfflineException("offline")
    }

    /** Bars of any size for the chart (intraday bars are not adjusted). Includes the current unfinished bar. */
    suspend fun bars(symbol: String, iv: Interval): List<Candle> {
        val sym = URLEncoder.encode(symbol, "UTF-8")
        val span = if (iv.fetchRange == "max") "period1=315532800&period2=${(System.currentTimeMillis() / 1000 / 86400 + 2) * 86400}"
        else "range=${iv.fetchRange}"
        val text = getPath("/v8/finance/chart/$sym?$span&interval=${iv.yahoo}&includeAdjustedClose=true", true).text
        val b = parseBars(text, dropToday = false)
        return if (iv.group > 1) ChartData.group(b, iv.group * 3600L) else b
    }

    /** Small request (one bar) read only for its price metadata; polled every 2 seconds. */
    suspend fun live(symbol: String): Live {
        val sym = URLEncoder.encode(symbol, "UTF-8")
        val text = getPath("/v8/finance/chart/$sym?range=1d&interval=1d", false).text
        val meta = JSONObject(text).getJSONObject("chart").getJSONArray("result").getJSONObject(0).getJSONObject("meta")
        val price = meta.optDouble("regularMarketPrice", Double.NaN)
        if (price.isNaN()) throw ApiException(404, "no price")
        val pc = meta.optDouble("chartPreviousClose", meta.optDouble("previousClose", price))
        // open = now is inside the exchange's regular session (from Yahoo's own trading hours; holidays are not known)
        val now = System.currentTimeMillis() / 1000L
        val reg = meta.optJSONObject("currentTradingPeriod")?.optJSONObject("regular")
        val open = if (reg == null || reg.optLong("end", 0L) <= 0L) null else now >= reg.optLong("start", 0L) && now < reg.optLong("end", 0L)
        return Live(price, meta.optLong("regularMarketTime", now), if (pc.isNaN() || pc <= 0.0) price else pc, open,
            if (open == false && reg != null) nextOpenAt(symbol, reg.optLong("start", 0L), now, meta.optLong("gmtoffset", 0L)) else null)
    }

    /** Full daily history (adjusted), today's unfinished bar dropped. */
    /** Start of the next regular session (epoch seconds): today's start if it is still ahead, else the next trading weekday. */
    private fun nextOpenAt(symbol: String, start: Long, now: Long, gmtOffset: Long): Long? {
        if (start <= 0L) return null
        if (start > now) return start
        val saudi = symbol.endsWith(".SR")
        var t = start
        var guard = 0
        while ((t <= now || isWeekend(t + gmtOffset, saudi)) && guard++ < 14) t += 86400L
        return t
    }

    private fun isWeekend(localSec: Long, saudi: Boolean): Boolean {
        val dow = (Math.floorDiv(localSec, 86400L) + 4L).mod(7L).toInt()   // 0 = Sunday ... 6 = Saturday
        return if (saudi) dow == 5 || dow == 6 else dow == 0 || dow == 6
    }

    suspend fun daily(symbol: String): List<Candle> = parseBars(chartText(symbol, "max").text)

    /** List summary: price, previous close and 1-year return from the 1-year daily chart. */
    suspend fun quote(symbol: String): Quote {
        val text = chartText(symbol, "1y").text
        val bars = parseBars(text, dropToday = false)
        val meta = JSONObject(text).getJSONObject("chart").getJSONArray("result").getJSONObject(0).getJSONObject("meta")
        val price = meta.optDouble("regularMarketPrice", bars.lastOrNull()?.c ?: Double.NaN)
        if (price.isNaN()) throw ApiException(404, "no price")
        // yesterday's close: the bar before today's, or the last bar if today has none yet
        val tradeDay = meta.optLong("regularMarketTime", 0L) / 86400L
        val prev = when {
            bars.isEmpty() -> price
            bars.last().t / 86400L >= tradeDay && bars.size >= 2 -> bars[bars.size - 2].c
            else -> bars.last().c
        }
        val ret = if (bars.size > 200) (bars.last().c / bars.first().c - 1.0) * 100.0 else null
        return Quote(
            symbol = symbol,
            name = meta.optString("longName", meta.optString("shortName", symbol)).ifBlank { symbol },
            currency = meta.optString("currency", ""),
            price = price, prevClose = prev, ret1y = ret,
            exchange = meta.optString("fullExchangeName", meta.optString("exchangeName", "")),
        )
    }

    suspend fun search(q: String): List<SearchHit> {
        val enc = URLEncoder.encode(q, "UTF-8")
        val text = net.get("${hosts[1]}/v1/finance/search?q=$enc&quotesCount=12&newsCount=0", allowCache = false).text
        val arr = JSONObject(text).optJSONArray("quotes") ?: return emptyList()
        val out = ArrayList<SearchHit>()
        for (i in 0 until arr.length()) {
            val o = arr.getJSONObject(i)
            if (o.optString("quoteType") != "EQUITY") continue
            val sym = o.optString("symbol")
            if (sym.isBlank()) continue
            out += SearchHit(sym, o.optString("longname", o.optString("shortname", sym)), o.optString("exchDisp"))
        }
        return out
    }

    companion object {
        fun parseBars(text: String, dropToday: Boolean = true): List<Candle> {
            val res = JSONObject(text).optJSONObject("chart")?.optJSONArray("result")
            if (res == null || res.length() == 0) throw ApiException(404, "no result")
            val r0 = res.getJSONObject(0)
            val ts = r0.optJSONArray("timestamp") ?: return emptyList()
            val ind = r0.getJSONObject("indicators")
            val q = ind.getJSONArray("quote").getJSONObject(0)
            val adj = ind.optJSONArray("adjclose")?.optJSONObject(0)?.optJSONArray("adjclose")
            val o = q.optJSONArray("open"); val h = q.optJSONArray("high"); val l = q.optJSONArray("low")
            val c = q.optJSONArray("close"); val v = q.optJSONArray("volume")
            if (o == null || h == null || l == null || c == null) return emptyList()
            val out = ArrayList<Candle>(ts.length())
            var lastDay = Long.MIN_VALUE
            for (i in 0 until ts.length()) {
                if (o.isNull(i) || h.isNull(i) || l.isNull(i) || c.isNull(i)) continue
                val cl = c.getDouble(i)
                if (cl <= 0.0) continue
                val a = if (adj != null && i < adj.length() && !adj.isNull(i)) adj.getDouble(i) else cl
                val f = a / cl
                val t = ts.getLong(i)
                val day = t / 86400L
                if (day == lastDay) continue
                lastDay = day
                val vol = if (v != null && i < v.length() && !v.isNull(i)) v.getDouble(i) else 0.0
                out += Candle(t, o.getDouble(i) * f, h.getDouble(i) * f, l.getDouble(i) * f, a, vol)
            }
            if (dropToday && out.isNotEmpty() && out.last().t / 86400L >= System.currentTimeMillis() / 1000L / 86400L) {
                out.removeAt(out.size - 1)
            }
            return out
        }
    }
}

/** One fundamentals line with a plain colour grade: 1 good, 0 neutral, -1 weak. Descriptive only, never a forecast. */
data class FundItem(val label: String, val value: String, val grade: Int, val note: String)

data class Fundamentals(val items: List<FundItem>, val period: String, val source: String)

/** US company fundamentals from SEC EDGAR "company facts" (free, no key). */
class SecApi(private val net: Net) {
    private val headers = mapOf("User-Agent" to "StockPulseAI/1.0 (carthage-tn@users.noreply.github.com)")
    private var tickerMap: Map<String, Long>? = null

    private suspend fun cik(symbol: String): Long? {
        if (tickerMap == null) {
            val text = net.get("https://www.sec.gov/files/company_tickers.json", headers = headers).text
            val j = JSONObject(text)
            val m = HashMap<String, Long>()
            for (k in j.keys()) {
                val o = j.getJSONObject(k)
                m[o.getString("ticker").uppercase()] = o.getLong("cik_str")
            }
            tickerMap = m
        }
        val m = tickerMap!!
        val up = symbol.uppercase()
        return m[up] ?: m[up.replace('.', '-')]
    }

    /** Null when the company is not in the SEC list (non-US) or reports too little data. */
    suspend fun fundamentals(symbol: String, price: Double): Fundamentals? {
        val cik = cik(symbol) ?: return null
        val text = net.get("https://data.sec.gov/api/xbrl/companyfacts/CIK%010d.json".format(cik), headers = headers).text
        val facts = JSONObject(text).optJSONObject("facts")?.optJSONObject("us-gaap") ?: return null

        data class Pt(val end: String, val v: Double, val start: String?)

        fun series(vararg names: String, unit: String = "USD"): List<Pt> {
            for (n in names) {
                val arr = facts.optJSONObject(n)?.optJSONObject("units")?.optJSONArray(unit) ?: continue
                val out = ArrayList<Pt>()
                for (i in 0 until arr.length()) {
                    val o = arr.getJSONObject(i)
                    val form = o.optString("form")
                    if (form != "10-K" && form != "10-Q") continue
                    out += Pt(o.getString("end"), o.getDouble("val"), o.optString("start").ifBlank { null })
                }
                if (out.isNotEmpty()) return out
            }
            return emptyList()
        }

        fun days(a: String, b: String): Long =
            (java.time.LocalDate.parse(b).toEpochDay() - java.time.LocalDate.parse(a).toEpochDay())

        /** Full-year (about 365 days) values keyed by period end, newest last. */
        fun annual(p: List<Pt>): List<Pair<String, Double>> =
            p.filter { it.start != null && days(it.start, it.end) in 340..380 }
                .groupBy { it.end }.map { (e, l) -> e to l.last().v }.sortedBy { it.first }

        fun instant(p: List<Pt>): List<Pair<String, Double>> =
            p.groupBy { it.end }.map { (e, l) -> e to l.last().v }.sortedBy { it.first }

        val revenue = annual(series("Revenues", "RevenueFromContractWithCustomerExcludingAssessedTax", "SalesRevenueNet"))
        val income = annual(series("NetIncomeLoss"))
        val eps = annual(series("EarningsPerShareDiluted", unit = "USD/shares"))
        val equity = instant(series("StockholdersEquity"))
        val liabilities = instant(series("Liabilities"))

        val items = ArrayList<FundItem>()
        var period = ""
        if (revenue.isNotEmpty()) period = revenue.last().first

        if (revenue.isNotEmpty() && income.isNotEmpty()) {
            val m = income.last().second / revenue.last().second * 100.0
            items += FundItem("هامش الربح الصافي", Fmt.pct(m, sign = false, digits = 1), if (m >= 15) 1 else if (m >= 5) 0 else -1,
                "كم يبقى ربحاً من كل 100 من المبيعات")
        }
        if (revenue.size >= 2) {
            val g = (revenue.last().second / revenue[revenue.size - 2].second - 1.0) * 100.0
            items += FundItem("نمو المبيعات (سنة)", Fmt.pct(g, digits = 1), if (g >= 8) 1 else if (g >= 0) 0 else -1, "مقارنة بالسنة السابقة")
        }
        if (eps.size >= 2 && eps[eps.size - 2].second > 0) {
            val g = (eps.last().second / eps[eps.size - 2].second - 1.0) * 100.0
            items += FundItem("نمو ربح السهم (سنة)", Fmt.pct(g, digits = 1), if (g >= 8) 1 else if (g >= 0) 0 else -1, "ربح السهم المخفّف مقارنة بالسنة السابقة")
        }
        if (income.isNotEmpty() && equity.isNotEmpty() && equity.last().second > 0) {
            val roe = income.last().second / equity.last().second * 100.0
            items += FundItem("العائد على حقوق المساهمين", Fmt.pct(roe, sign = false, digits = 1), if (roe >= 15) 1 else if (roe >= 5) 0 else -1,
                "كفاءة استخدام أموال المساهمين")
        }
        if (liabilities.isNotEmpty() && equity.isNotEmpty() && equity.last().second > 0) {
            val d = liabilities.last().second / equity.last().second
            items += FundItem("الديون ÷ حقوق المساهمين", String.format(java.util.Locale.US, "%.2f", d), if (d <= 1.0) 1 else if (d <= 2.5) 0 else -1,
                "كلما قلّ كان أمتن")
        }
        if (eps.isNotEmpty() && price > 0) {
            val e = eps.last().second
            if (e > 0) {
                val pe = price / e
                items += FundItem("مكرّر الربحية (P/E)", String.format(java.util.Locale.US, "%.1f", pe), if (pe <= 18) 1 else if (pe <= 35) 0 else -1,
                    "السعر ÷ ربح السهم لآخر سنة مالية")
            } else {
                items += FundItem("مكرّر الربحية (P/E)", "شركة خاسرة", -1, "ربح السهم سالب")
            }
        }
        if (items.isEmpty()) return null
        return Fundamentals(items, period, "SEC EDGAR")
    }
}
