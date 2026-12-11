package com.cryptopulse.ai.data

import android.content.Context
import com.cryptopulse.ai.engine.Candle
import com.cryptopulse.ai.engine.Forecast
import com.cryptopulse.ai.engine.Predictor
import com.cryptopulse.ai.engine.PredictionModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONObject

const val MARKET_SYMBOL = "SPY"

/** Which list a stock belongs to in the home tabs. */
enum class Group(val title: String, val symbols: List<String>) {
    NYSE("نيويورك NYSE", listOf("JPM", "V", "WMT", "JNJ", "PG", "XOM", "HD", "BAC", "KO", "DIS", "CVX", "MCD", "NKE", "CAT", "GS", "BA", "IBM", "T", "PFE", "UNH")),
    NASDAQ("ناسداك", listOf("AAPL", "MSFT", "NVDA", "AMZN", "GOOGL", "META", "TSLA", "AVGO", "COST", "NFLX", "AMD", "ADBE", "PEP", "CSCO", "INTC", "QCOM")),
    EUROPE("أوروبا", listOf("ASML.AS", "SAP.DE", "MC.PA", "SIE.DE", "OR.PA", "AIR.PA", "NESN.SW", "AZN.L", "SHEL.L", "HSBA.L")),
    GULF("الخليج", listOf("2222.SR", "1120.SR", "2010.SR", "7010.SR", "1180.SR", "2280.SR")),
    ASIA("آسيا", listOf("7203.T", "6758.T", "9984.T", "0700.HK", "9988.HK", "RELIANCE.NS", "TCS.NS", "005930.KS")),
    AFRICA("أفريقيا", listOf("NPN.JO", "SBK.JO", "MTN.JO", "AGL.JO", "FSR.JO", "COMI.CA", "EAST.CA")),
}

data class StockResult(
    val forecasts: List<Forecast>?,
    /** Why there is no forecast, in Arabic. */
    val reason: String?,
    val bars: List<Candle>,
    val isUs: Boolean,
    val region: Region? = null,
)

class Repository(private val context: Context) {
    val net = Net(context)
    val yahoo = YahooApi(net)
    val sec = SecApi(net)
    val settings = Settings(context)

    private val lock = Mutex()
    private val models = HashMap<String, PredictionModel?>()
    private val problems = HashMap<String, String>()
    private val mktCache = HashMap<String, Pair<Long, Map<Long, Double>>>()

    /** The trained model of one market (null with a reason in [problemOf] when missing or unusable). */
    suspend fun model(region: Region): PredictionModel? = lock.withLock {
        if (!models.containsKey(region.id)) {
            models[region.id] = withContext(Dispatchers.IO) { loadModel(region) }
        }
        models[region.id]
    }

    fun problemOf(region: Region): String? = problems[region.id]

    private fun loadModel(region: Region): PredictionModel? {
        val m = metrics(region)
        if (m == null) {
            problems[region.id] = if (region == Regions.US) "النموذج لم يُدرَّب بعد. شغّل «Train model» في GitHub Actions."
            else "لم يُدرَّب بعد نموذج سوق «${region.title}». يُدرَّب من GitHub Actions ثم يظهر التوقع هنا."
            return null
        }
        if (m.optBoolean("synthetic", false)) {
            problems[region.id] = "هذا نموذج اختبار على بيانات مصطنعة، ولا يُستعمل للتوقع."
            return null
        }
        val model = runCatching {
            PredictionModel.parse(context.assets.open(region.modelFile).bufferedReader().use { it.readText() })
        }.onFailure { problems[region.id] = "تعذّر تحميل النموذج: ${it.message}" }.getOrNull() ?: return null
        if (model.horizons.map { it.days } != com.cryptopulse.ai.engine.Features.HORIZONS.toList()) {
            problems[region.id] = "نموذج قديم لا يطابق التطبيق. شغّل التدريب ثم حدّث MODEL_TAG."
            return null
        }
        return model
    }

    /** Walk-forward results written by ml/train.py for one market. */
    fun metrics(region: Region = Regions.US): JSONObject? = runCatching {
        JSONObject(context.assets.open(region.metricsFile).bufferedReader().use { it.readText() })
    }.getOrNull()

    private suspend fun marketMap(bench: String): Map<Long, Double> {
        val now = System.currentTimeMillis()
        mktCache[bench]?.let { if (now - it.first < 3600_000) return it.second }
        val m = HashMap<Long, Double>()
        for (c in yahoo.daily(bench)) m[c.t / 86400L] = c.c
        mktCache[bench] = now to m
        return m
    }

    suspend fun quote(symbol: String): Quote = yahoo.quote(symbol)

    fun isUs(symbol: String) = Regions.of(symbol) == Regions.US

    suspend fun stock(symbol: String): StockResult {
        val bars = yahoo.daily(symbol)
        val us = isUs(symbol)
        val region = Regions.of(symbol)
        val bench = Regions.benchmark(symbol)
        if (region == null || bench == null) {
            return StockResult(null, "لا يوجد نموذج توقع لبورصة هذا السهم بعد. يظهر السعر والرسم فقط.", bars, us, null)
        }
        val model = model(region) ?: return StockResult(null, problemOf(region) ?: "النموذج غير متاح.", bars, us, region)
        if (bars.size < com.cryptopulse.ai.engine.Features.MIN_CANDLES) {
            return StockResult(null,
                "تاريخ السهم قصير (${bars.size} يوماً). النموذج يحتاج ${com.cryptopulse.ai.engine.Features.MIN_CANDLES} يوم تداول على الأقل " +
                    "ليحسب مؤشراته، فلا يظهر توقع الآن. يظهر السعر والرسم فقط.", bars, us, region)
        }
        val f = Predictor.predict(model, bars, marketMap(bench))
            ?: return StockResult(null, "بيانات مؤشر السوق ($bench) للمقارنة غير مكتملة اليوم.", bars, us, region)
        return StockResult(f, null, bars, us, region)
    }

    suspend fun fundamentals(symbol: String, price: Double): Fundamentals? = sec.fundamentals(symbol, price)
}
