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
}

data class StockResult(
    val forecasts: List<Forecast>?,
    /** Why there is no forecast, in Arabic. */
    val reason: String?,
    val bars: List<Candle>,
    val isUs: Boolean,
)

class Repository(private val context: Context) {
    val net = Net(context)
    val yahoo = YahooApi(net)
    val sec = SecApi(net)
    val settings = Settings(context)

    private val lock = Mutex()
    private var modelLoaded = false
    private var modelCache: PredictionModel? = null
    var modelProblem: String? = null
        private set
    private var mktCache: Pair<Long, Map<Long, Double>>? = null

    suspend fun model(): PredictionModel? = lock.withLock {
        if (!modelLoaded) {
            modelLoaded = true
            withContext(Dispatchers.IO) {
                val m = metrics()
                if (m == null) {
                    modelProblem = "النموذج لم يُدرَّب بعد. شغّل «Train model» في GitHub Actions."
                } else if (m.optBoolean("synthetic", false)) {
                    modelProblem = "هذا نموذج اختبار على بيانات مصطنعة، ولا يُستعمل للتوقع."
                } else {
                    modelCache = runCatching {
                        PredictionModel.parse(context.assets.open("model.txt").bufferedReader().use { it.readText() })
                    }.onFailure { modelProblem = "تعذّر تحميل النموذج: ${it.message}" }.getOrNull()
                    val mc = modelCache
                    if (mc != null && mc.horizons.map { it.days } != com.cryptopulse.ai.engine.Features.HORIZONS.toList()) {
                        modelCache = null
                        modelProblem = "نموذج قديم لا يطابق التطبيق (عملات رقمية). شغّل التدريب ثم حدّث MODEL_TAG."
                    }
                }
            }
        }
        modelCache
    }

    /** Walk-forward results written by ml/train.py. */
    fun metrics(): JSONObject? = runCatching {
        JSONObject(context.assets.open("metrics.json").bufferedReader().use { it.readText() })
    }.getOrNull()

    private suspend fun marketMap(): Map<Long, Double> {
        val now = System.currentTimeMillis()
        mktCache?.let { if (now - it.first < 3600_000) return it.second }
        val m = HashMap<Long, Double>()
        for (c in yahoo.daily(MARKET_SYMBOL)) m[c.t / 86400L] = c.c
        mktCache = now to m
        return m
    }

    suspend fun quote(symbol: String): Quote = yahoo.quote(symbol)

    fun isUs(symbol: String) = !symbol.contains('.') || symbol.endsWith(".US") || symbol.matches(Regex("[A-Z]{1,5}\\.[AB]"))

    suspend fun stock(symbol: String): StockResult {
        val bars = yahoo.daily(symbol)
        val us = isUs(symbol)
        val model = model()
        if (model == null) return StockResult(null, modelProblem ?: "النموذج غير متاح.", bars, us)
        if (bars.size < com.cryptopulse.ai.engine.Features.MIN_CANDLES) {
            return StockResult(null, "تاريخ السهم قصير (${bars.size} يوماً)؛ نحتاج ${com.cryptopulse.ai.engine.Features.MIN_CANDLES} على الأقل.", bars, us)
        }
        val f = Predictor.predict(model, bars, marketMap())
            ?: return StockResult(null, "بيانات السوق للمقارنة غير مكتملة اليوم.", bars, us)
        return StockResult(f, null, bars, us)
    }

    suspend fun fundamentals(symbol: String, price: Double): Fundamentals? = sec.fundamentals(symbol, price)
}
