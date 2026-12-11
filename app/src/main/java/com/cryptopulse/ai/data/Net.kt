package com.cryptopulse.ai.data

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

/** No internet, timeout, DNS failure… */
class OfflineException(msg: String) : IOException(msg)

/** The server answered with an error (e.g. pair delisted). */
class ApiException(val code: Int, msg: String) : IOException(msg)

/** Text plus whether it came from the offline cache. */
data class Fetched(val text: String, val fromCache: Boolean, val savedAt: Long)

/** Small HTTP client with an on-disk cache used when the phone is offline. */
class Net(private val context: Context) {

    fun isOnline(): Boolean {
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        val caps = cm.getNetworkCapabilities(cm.activeNetwork) ?: return false
        return caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
    }

    private fun cacheFile(url: String): File {
        val md = MessageDigest.getInstance("SHA-1").digest(url.toByteArray())
        val name = md.joinToString("") { "%02x".format(it) }
        return File(File(context.cacheDir, "http").apply { mkdirs() }, name)
    }

    /**
     * GET [url]. On a network failure, returns the cached copy if [allowCache] and one exists,
     * otherwise throws [OfflineException]. Server errors throw [ApiException].
     */
    suspend fun get(url: String, allowCache: Boolean = true, headers: Map<String, String> = emptyMap()): Fetched = withContext(Dispatchers.IO) {
        val f = cacheFile(url)
        try {
            val conn = (URL(url).openConnection() as HttpURLConnection).apply {
                connectTimeout = 15000
                readTimeout = 20000
                setRequestProperty("Accept", "application/json, application/xml, text/xml, */*")
                setRequestProperty("User-Agent", "Mozilla/5.0 (Linux; Android 11) StockPulseAI/1.0")
                for ((k, v) in headers) setRequestProperty(k, v)
            }
            try {
                val code = conn.responseCode
                if (code !in 200..299) {
                    val err = conn.errorStream?.bufferedReader()?.use { it.readText() }?.take(300) ?: ""
                    throw ApiException(code, "HTTP $code $err")
                }
                val text = conn.inputStream.bufferedReader().use { it.readText() }
                runCatching { f.writeText(text) }
                Fetched(text, false, System.currentTimeMillis())
            } finally {
                conn.disconnect()
            }
        } catch (e: ApiException) {
            throw e
        } catch (e: IOException) {
            if (allowCache && f.exists()) Fetched(f.readText(), true, f.lastModified())
            else throw OfflineException(e.message ?: "offline")
        }
    }
}
