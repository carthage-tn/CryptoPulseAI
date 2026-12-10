package com.cryptopulse.ai.data

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper

/** One logged forecast. candleT = open time of the last closed 1h candle the model used. */
data class PredictionRecord(
    val id: Long,
    val coin: String,
    val hours: Int,
    val candleT: Long,
    val price: Double,
    val pDown: Double,
    val pSide: Double,
    val pUp: Double,
    val predictedClass: Int,
    val expectedPrice: Double,
    val thresholdLog: Double,
    val createdAt: Long,
    val resolved: Boolean,
    val actualPrice: Double?,
    val actualClass: Int?,
) {
    /** Unix seconds when the outcome is known (close of the target candle). */
    val dueAt: Long get() = candleT + (hours + 1) * 3600L
    val success: Boolean? get() = if (resolved) actualClass == predictedClass else null
}

data class AlertLog(val time: Long, val coin: String, val type: String, val text: String)

/** Local SQLite database: every forecast and its real outcome, plus the alert history. */
class Db(context: Context) : SQLiteOpenHelper(context, "cryptopulse.db", null, 1) {

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(
            """CREATE TABLE predictions(
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                coin TEXT NOT NULL, hours INTEGER NOT NULL, candle_t INTEGER NOT NULL,
                price REAL NOT NULL, p_down REAL NOT NULL, p_side REAL NOT NULL, p_up REAL NOT NULL,
                cls INTEGER NOT NULL, expected REAL NOT NULL, thr REAL NOT NULL,
                created_at INTEGER NOT NULL, resolved INTEGER NOT NULL DEFAULT 0,
                actual_price REAL, actual_cls INTEGER,
                UNIQUE(coin, hours, candle_t))"""
        )
        db.execSQL("CREATE INDEX idx_pred_open ON predictions(resolved, candle_t)")
        db.execSQL("CREATE TABLE alerts(id INTEGER PRIMARY KEY AUTOINCREMENT, time INTEGER, coin TEXT, type TEXT, text TEXT)")
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {}

    /** Inserts once per coin/horizon/candle; repeated calls in the same hour are ignored. */
    fun insertPrediction(r: PredictionRecord) {
        val v = ContentValues().apply {
            put("coin", r.coin); put("hours", r.hours); put("candle_t", r.candleT)
            put("price", r.price); put("p_down", r.pDown); put("p_side", r.pSide); put("p_up", r.pUp)
            put("cls", r.predictedClass); put("expected", r.expectedPrice); put("thr", r.thresholdLog)
            put("created_at", r.createdAt)
        }
        writableDatabase.insertWithOnConflict("predictions", null, v, SQLiteDatabase.CONFLICT_IGNORE)
    }

    fun resolve(id: Long, actualPrice: Double, actualClass: Int) {
        val v = ContentValues().apply { put("resolved", 1); put("actual_price", actualPrice); put("actual_cls", actualClass) }
        writableDatabase.update("predictions", v, "id=?", arrayOf(id.toString()))
    }

    fun pending(nowSec: Long): List<PredictionRecord> =
        query("resolved=0 AND candle_t + (hours + 1) * 3600 <= CAST(? AS INTEGER)", arrayOf(nowSec.toString()), "candle_t ASC", 2000)

    fun forCoin(coin: String, limit: Int = 200): List<PredictionRecord> =
        query("coin=?", arrayOf(coin), "candle_t DESC, hours ASC", limit)

    fun resolvedAll(): List<PredictionRecord> = query("resolved=1", null, "candle_t DESC", 100000)

    private fun query(where: String, args: Array<String>?, order: String, limit: Int): List<PredictionRecord> {
        val out = ArrayList<PredictionRecord>()
        readableDatabase.query("predictions", null, where, args, null, null, order, limit.toString()).use { c ->
            while (c.moveToNext()) {
                val ap = c.getColumnIndexOrThrow("actual_price")
                val ac = c.getColumnIndexOrThrow("actual_cls")
                out += PredictionRecord(
                    id = c.getLong(c.getColumnIndexOrThrow("id")),
                    coin = c.getString(c.getColumnIndexOrThrow("coin")),
                    hours = c.getInt(c.getColumnIndexOrThrow("hours")),
                    candleT = c.getLong(c.getColumnIndexOrThrow("candle_t")),
                    price = c.getDouble(c.getColumnIndexOrThrow("price")),
                    pDown = c.getDouble(c.getColumnIndexOrThrow("p_down")),
                    pSide = c.getDouble(c.getColumnIndexOrThrow("p_side")),
                    pUp = c.getDouble(c.getColumnIndexOrThrow("p_up")),
                    predictedClass = c.getInt(c.getColumnIndexOrThrow("cls")),
                    expectedPrice = c.getDouble(c.getColumnIndexOrThrow("expected")),
                    thresholdLog = c.getDouble(c.getColumnIndexOrThrow("thr")),
                    createdAt = c.getLong(c.getColumnIndexOrThrow("created_at")),
                    resolved = c.getInt(c.getColumnIndexOrThrow("resolved")) == 1,
                    actualPrice = if (c.isNull(ap)) null else c.getDouble(ap),
                    actualClass = if (c.isNull(ac)) null else c.getInt(ac),
                )
            }
        }
        return out
    }

    fun logAlert(a: AlertLog) {
        val v = ContentValues().apply { put("time", a.time); put("coin", a.coin); put("type", a.type); put("text", a.text) }
        writableDatabase.insert("alerts", null, v)
    }

    fun alerts(limit: Int = 50): List<AlertLog> {
        val out = ArrayList<AlertLog>()
        readableDatabase.query("alerts", null, null, null, null, null, "time DESC", limit.toString()).use { c ->
            while (c.moveToNext()) out += AlertLog(c.getLong(1), c.getString(2), c.getString(3), c.getString(4))
        }
        return out
    }
}
