package com.cryptopulse.ai.data

import android.content.Context
import com.cryptopulse.ai.engine.Analysis
import com.cryptopulse.ai.engine.Candle
import com.cryptopulse.ai.engine.Features
import com.cryptopulse.ai.engine.Forecast
import com.cryptopulse.ai.engine.PredictionModel
import com.cryptopulse.ai.engine.Predictor
import com.cryptopulse.ai.engine.Signals
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONObject

/** Result of running the model for one coin. */
data class ForecastResult(
    val forecasts: List<Forecast>?,
    /** Why there is no forecast (no model, short history…), in Arabic. */
    val reason: String?,
    /** Open time of the last closed 1h candle used (unix seconds). */
    val candleT: Long,
    val historyHours: Int,
    val signals: Signals?,
    val hourly: List<Candle>,
)

class Repository(private val context: Context) {
    val net = Net(context)
    val gate = GateApi(net)
    val info = InfoApi(net)
    val db = Db(context)
    val settings = Settings(context)

    private val lock = Mutex()
    private var pairsCache: List<PairInfo>? = null
    private var btcCache: Pair<Long, Map<Long, Double>>? = null
    private var modelLoaded = false
    private var modelCache: PredictionModel? = null
    var modelProblem: String? = null
        private set

    // ------------------------------------------------------------------ model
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
                }
            }
        }
        modelCache
    }

    /** Walk-forward results written by ml/train.py (null before the first training). */
    fun metrics(): JSONObject? = runCatching {
        JSONObject(context.assets.open("metrics.json").bufferedReader().use { it.readText() })
    }.getOrNull()

    // ------------------------------------------------------------------- data
    suspend fun pairs(): List<PairInfo> {
        pairsCache?.let { return it }
        val p = gate.pairs()
        pairsCache = p
        return p
    }

    /** Last ~1000 closed 1h candles, gaps filled (same preparation as training). */
    suspend fun hourly(base: String): List<Candle> {
        val raw = gate.candles(base, "1h", 1000).filter { it.closed }.map { it.c }
        return Features.fillGaps(raw.sortedBy { it.t })
    }

    suspend fun btcMap(): Map<Long, Double> {
        val now = System.currentTimeMillis()
        btcCache?.let { if (now - it.first < 5 * 60_000) return it.second }
        val m = hourly("BTC").associate { it.t to it.c }
        btcCache = now to m
        return m
    }

    /** Runs the model on real Gate.io candles and logs every horizon for later scoring. */
    suspend fun forecast(base: String, log: Boolean = true): ForecastResult {
        val candles = hourly(base)
        val btc = if (base == "BTC") candles.associate { it.t to it.c } else btcMap()
        val fund = gate.funding(base)
        val signals = withContext(Dispatchers.Default) { Analysis.signals(candles, btc) }
        val lastT = candles.lastOrNull()?.t ?: 0L
        val m = model()
        if (m == null) return ForecastResult(null, modelProblem, lastT, candles.size, signals, candles)
        if (candles.size < Features.MIN_CANDLES) {
            return ForecastResult(null, "تاريخ العملة قصير (${candles.size} ساعة). يلزم ${Features.MIN_CANDLES} ساعة على الأقل.",
                lastT, candles.size, signals, candles)
        }
        val fc = withContext(Dispatchers.Default) { Predictor.predict(m, candles, btc, fund) }
            ?: return ForecastResult(null, "بيانات ناقصة لحساب المؤشرات (مثلاً غياب بيانات BTC لنفس الساعات).",
                lastT, candles.size, signals, candles)
        if (log) withContext(Dispatchers.IO) {
            val now = System.currentTimeMillis()
            for (f in fc) {
                db.insertPrediction(
                    PredictionRecord(0, base, f.hours, lastT, f.priceNow, f.pDown, f.pSide, f.pUp,
                        f.predictedClass, f.expectedPrice, f.thresholdLog, now, false, null, null)
                )
            }
        }
        return ForecastResult(fc, null, lastT, candles.size, signals, candles)
    }

    /** Compares every due forecast with the real Gate.io close. Returns how many were scored. */
    suspend fun resolvePending(): Int = withContext(Dispatchers.IO) {
        val nowSec = System.currentTimeMillis() / 1000
        val due = db.pending(nowSec)
        var done = 0
        for ((coin, recs) in due.groupBy { it.coin }) {
            val recent = runCatching { hourly(coin).associate { it.t to it.c } }.getOrNull() ?: continue
            for (r in recs) {
                val target = r.candleT + r.hours * 3600L
                var close = recent[target]
                if (close == null && recent.isNotEmpty() && target < recent.keys.min()) {
                    close = runCatching {
                        gate.candlesRange(coin, "1h", target, target + 3600).firstOrNull { it.c.t == target && it.closed }?.c?.c
                    }.getOrNull()
                }
                if (close == null && recent.isNotEmpty() && target <= recent.keys.max()) {
                    // no trade in that hour: the price did not change since the previous candle
                    close = recent.filterKeys { it <= target }.maxByOrNull { it.key }?.value
                }
                if (close != null) {
                    db.resolve(r.id, close, Features.label(r.price, close, r.thresholdLog))
                    done++
                }
            }
        }
        done
    }
}
