package com.nulldnx.tasa

import android.content.Context
import android.content.SharedPreferences
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.URL
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class ExchangeRates(
    val bcv: Double,
    val paralelo: Double,
    val lastUpdated: String,
    val isFromCache: Boolean = false
)

class RateRepository(context: Context) {

    private val prefs: SharedPreferences =
        context.getSharedPreferences("tasa_cache", Context.MODE_PRIVATE)

    companion object {
        private const val KEY_BCV = "key_bcv"
        private const val KEY_PARALELO = "key_paralelo"
        private const val KEY_TIMESTAMP = "key_timestamp"
        private const val API_URL = "https://ve.dolarapi.com/v1/dolares"
        private const val TIMEOUT_MS = 5000
    }

    fun getCachedRates(): ExchangeRates? {
        val bcv = prefs.getFloat(KEY_BCV, 0f).toDouble()
        val paralelo = prefs.getFloat(KEY_PARALELO, 0f).toDouble()
        val timestamp = prefs.getString(KEY_TIMESTAMP, null)

        return if (bcv > 0.0 && paralelo > 0.0 && timestamp != null) {
            ExchangeRates(bcv, paralelo, timestamp, isFromCache = true)
        } else {
            null
        }
    }

    suspend fun fetchRates(): Result<ExchangeRates> = withContext(Dispatchers.IO) {
        var connection: HttpURLConnection? = null
        try {
            val url = URL(API_URL)
            connection = (url.openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = TIMEOUT_MS
                readTimeout = TIMEOUT_MS
                setRequestProperty("Accept", "application/json")
                setRequestProperty("User-Agent", "TasaAndroid/1.0")
            }

            if (connection.responseCode != HttpURLConnection.HTTP_OK) {
                return@withContext Result.failure(
                    Exception("HTTP ${connection.responseCode}")
                )
            }

            val reader = BufferedReader(InputStreamReader(connection.inputStream))
            val response = reader.use { it.readText() }

            val jsonArray = JSONArray(response)
            var bcvRate = 0.0
            var paraleloRate = 0.0

            for (i in 0 until jsonArray.length()) {
                val item = jsonArray.getJSONObject(i)
                val fuente = item.optString("fuente").lowercase(Locale.ROOT)
                val promedio = item.optDouble("promedio", 0.0)

                when (fuente) {
                    "oficial" -> bcvRate = promedio
                    "paralelo" -> paraleloRate = promedio
                }
            }

            if (bcvRate <= 0.0 || paraleloRate <= 0.0) {
                return@withContext Result.failure(Exception("Tasas inválidas en la respuesta"))
            }

            val now = SimpleDateFormat("dd/MM/yyyy hh:mm a", Locale.getDefault()).format(Date())

            prefs.edit()
                .putFloat(KEY_BCV, bcvRate.toFloat())
                .putFloat(KEY_PARALELO, paraleloRate.toFloat())
                .putString(KEY_TIMESTAMP, now)
                .apply()

            Result.success(ExchangeRates(bcvRate, paraleloRate, now, isFromCache = false))
        } catch (e: Exception) {
            val cached = getCachedRates()
            if (cached != null) {
                Result.success(cached)
            } else {
                Result.failure(e)
            }
        } finally {
            connection?.disconnect()
        }
    }
}
