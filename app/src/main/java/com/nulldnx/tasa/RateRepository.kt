package com.nulldnx.tasa

import android.content.Context
import android.content.SharedPreferences
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.net.HttpURLConnection
import java.net.URL
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class ExchangeRates(
    val bcvUsd: Double,
    val paraleloUsd: Double,
    val bcvEur: Double,
    val paraleloEur: Double,
    val binanceUsdt: Double,
    val lastUpdated: String,
    val isFromCache: Boolean = false
)

class RateRepository(context: Context) {

    private val prefs: SharedPreferences =
        context.getSharedPreferences("tasa_cache", Context.MODE_PRIVATE)

    companion object {
        private const val KEY_BCV_USD = "key_bcv_usd"
        private const val KEY_PARALELO_USD = "key_paralelo_usd"
        private const val KEY_BCV_EUR = "key_bcv_eur"
        private const val KEY_PARALELO_EUR = "key_paralelo_eur"
        private const val KEY_BINANCE_USDT = "key_binance_usdt"
        private const val KEY_TIMESTAMP = "key_timestamp"

        private const val URL_DOLARES = "https://ve.dolarapi.com/v1/dolares"
        private const val URL_EUROS = "https://ve.dolarapi.com/v1/euros"
        private const val URL_BINANCE_P2P = "https://p2p.binance.com/bapi/c2c/v2/friendly/c2c/adv/search"

        private const val TIMEOUT_MS = 6000
    }

    fun getCachedRates(): ExchangeRates? {
        val bcvUsd = prefs.getFloat(KEY_BCV_USD, 0f).toDouble()
        val paraleloUsd = prefs.getFloat(KEY_PARALELO_USD, 0f).toDouble()
        val bcvEur = prefs.getFloat(KEY_BCV_EUR, 0f).toDouble()
        val paraleloEur = prefs.getFloat(KEY_PARALELO_EUR, 0f).toDouble()
        val binanceUsdt = prefs.getFloat(KEY_BINANCE_USDT, 0f).toDouble()
        val timestamp = prefs.getString(KEY_TIMESTAMP, null)

        return if (bcvUsd > 0.0 && timestamp != null) {
            ExchangeRates(
                bcvUsd = bcvUsd,
                paraleloUsd = if (paraleloUsd > 0.0) paraleloUsd else bcvUsd,
                bcvEur = if (bcvEur > 0.0) bcvEur else bcvUsd * 1.08,
                paraleloEur = if (paraleloEur > 0.0) paraleloEur else paraleloUsd * 1.08,
                binanceUsdt = if (binanceUsdt > 0.0) binanceUsdt else paraleloUsd,
                lastUpdated = timestamp,
                isFromCache = true
            )
        } else {
            null
        }
    }

    private fun fetchDolarApi(endpointUrl: String): Pair<Double, Double> {
        var connection: HttpURLConnection? = null
        return try {
            val url = URL(endpointUrl)
            connection = (url.openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = TIMEOUT_MS
                readTimeout = TIMEOUT_MS
                setRequestProperty("Accept", "application/json")
                setRequestProperty("User-Agent", "Mozilla/5.0 (Android; Mobile)")
            }

            if (connection.responseCode != HttpURLConnection.HTTP_OK) {
                return Pair(0.0, 0.0)
            }

            val response = BufferedReader(InputStreamReader(connection.inputStream)).use { it.readText() }
            val jsonArray = JSONArray(response)
            var oficial = 0.0
            var paralelo = 0.0

            for (i in 0 until jsonArray.length()) {
                val item = jsonArray.getJSONObject(i)
                val fuente = item.optString("fuente").lowercase(Locale.ROOT)
                val promedio = item.optDouble("promedio", 0.0)

                when (fuente) {
                    "oficial" -> oficial = promedio
                    "paralelo" -> paralelo = promedio
                }
            }
            Pair(oficial, paralelo)
        } catch (_: Exception) {
            Pair(0.0, 0.0)
        } finally {
            connection?.disconnect()
        }
    }

    private fun fetchBinanceUsdt(): Double {
        var connection: HttpURLConnection? = null
        return try {
            val url = URL(URL_BINANCE_P2P)
            connection = (url.openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                doOutput = true
                connectTimeout = TIMEOUT_MS
                readTimeout = TIMEOUT_MS
                setRequestProperty("Content-Type", "application/json")
                setRequestProperty("Accept", "application/json")
                setRequestProperty("User-Agent", "Mozilla/5.0 (Android; Mobile)")
            }

            val body = JSONObject().apply {
                put("asset", "USDT")
                put("fiat", "VES")
                put("merchantCheck", false)
                put("page", 1)
                put("payTypes", JSONArray())
                put("rows", 5)
                put("tradeType", "BUY")
                put("transAmount", "")
            }.toString()

            OutputStreamWriter(connection.outputStream).use { it.write(body) }

            if (connection.responseCode != HttpURLConnection.HTTP_OK) {
                return 0.0
            }

            val response = BufferedReader(InputStreamReader(connection.inputStream)).use { it.readText() }
            val json = JSONObject(response)
            val dataArray = json.optJSONArray("data") ?: return 0.0

            val prices = ArrayList<Double>()
            for (i in 0 until dataArray.length()) {
                val item = dataArray.getJSONObject(i)
                val adv = item.optJSONObject("adv") ?: continue
                val priceStr = adv.optString("price", "")
                val price = priceStr.toDoubleOrNull()
                if (price != null && price > 0.0) {
                    prices.add(price)
                }
            }

            if (prices.isEmpty()) return 0.0
            prices.sort()
            prices[prices.size / 2]
        } catch (_: Exception) {
            0.0
        } finally {
            connection?.disconnect()
        }
    }

    suspend fun fetchRates(): Result<ExchangeRates> = withContext(Dispatchers.IO) {
        val cached = getCachedRates()
        try {
            coroutineScope {
                val dolaresDeferred = async { fetchDolarApi(URL_DOLARES) }
                val eurosDeferred = async { fetchDolarApi(URL_EUROS) }
                val usdtDeferred = async { fetchBinanceUsdt() }

                val (dolarOficial, dolarParalelo) = dolaresDeferred.await()
                val (euroOficial, euroParalelo) = eurosDeferred.await()
                val usdtPrice = usdtDeferred.await()

                val finalBcvUsd = if (dolarOficial > 0.0) dolarOficial else (cached?.bcvUsd ?: 0.0)
                val finalParaleloUsd = if (dolarParalelo > 0.0) dolarParalelo else (cached?.paraleloUsd ?: finalBcvUsd)
                val finalBcvEur = if (euroOficial > 0.0) euroOficial else (cached?.bcvEur ?: (finalBcvUsd * 1.08))
                val finalParaleloEur = if (euroParalelo > 0.0) euroParalelo else (cached?.paraleloEur ?: (finalParaleloUsd * 1.08))
                val finalUsdt = if (usdtPrice > 0.0) usdtPrice else (cached?.binanceUsdt ?: finalParaleloUsd)

                if (finalBcvUsd <= 0.0) {
                    return@coroutineScope if (cached != null) {
                        Result.success(cached)
                    } else {
                        Result.failure(Exception("No se pudieron obtener las tasas"))
                    }
                }

                val now = SimpleDateFormat("dd/MM/yyyy hh:mm a", Locale.getDefault()).format(Date())

                prefs.edit()
                    .putFloat(KEY_BCV_USD, finalBcvUsd.toFloat())
                    .putFloat(KEY_PARALELO_USD, finalParaleloUsd.toFloat())
                    .putFloat(KEY_BCV_EUR, finalBcvEur.toFloat())
                    .putFloat(KEY_PARALELO_EUR, finalParaleloEur.toFloat())
                    .putFloat(KEY_BINANCE_USDT, finalUsdt.toFloat())
                    .putString(KEY_TIMESTAMP, now)
                    .apply()

                val rates = ExchangeRates(
                    bcvUsd = finalBcvUsd,
                    paraleloUsd = finalParaleloUsd,
                    bcvEur = finalBcvEur,
                    paraleloEur = finalParaleloEur,
                    binanceUsdt = finalUsdt,
                    lastUpdated = now,
                    isFromCache = false
                )
                Result.success(rates)
            }
        } catch (e: Exception) {
            if (cached != null) {
                Result.success(cached)
            } else {
                Result.failure(e)
            }
        }
    }
}
