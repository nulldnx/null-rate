package com.nulldnx.tasa

import android.content.Context
import android.os.Bundle
import android.text.Editable
import android.text.TextWatcher
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.lifecycle.lifecycleScope
import com.nulldnx.tasa.databinding.ActivityMainBinding
import kotlinx.coroutines.launch
import java.text.DecimalFormat
import java.text.DecimalFormatSymbols
import java.util.Locale

class MainActivity : AppCompatActivity() {

    private lateinit var binding: ActivityMainBinding
    private lateinit var repository: RateRepository

    private var bcvRate: Double = 0.0
    private var paraleloRate: Double = 0.0
    private var isUsingBcv: Boolean = true

    private var isUpdatingText: Boolean = false

    private val df = DecimalFormat("0.##", DecimalFormatSymbols(Locale.US)).apply {
        isGroupingUsed = false
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)

        repository = RateRepository(this)

        // Restore selected rate mode from preferences
        val prefs = getSharedPreferences("tasa_cache", Context.MODE_PRIVATE)
        isUsingBcv = prefs.getBoolean("key_is_using_bcv", true)

        setupListeners()
        loadCachedAndFetch()
    }

    private fun setupListeners() {
        binding.cardBcv.setOnClickListener {
            if (!isUsingBcv) {
                isUsingBcv = true
                saveRateMode()
                updateCardVisuals()
                recalculateFromCurrentUsd()
            }
        }

        binding.cardParalelo.setOnClickListener {
            if (isUsingBcv) {
                isUsingBcv = false
                saveRateMode()
                updateCardVisuals()
                recalculateFromCurrentUsd()
            }
        }

        binding.btnRefresh.setOnClickListener {
            fetchRatesFromNetwork()
        }

        // Bidirectional Calculator Listeners
        binding.etUsd.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
            override fun afterTextChanged(s: Editable?) {
                if (isUpdatingText) return
                val input = s?.toString()?.trim() ?: ""
                val rate = getActiveRate()

                if (input.isEmpty() || rate <= 0.0) {
                    isUpdatingText = true
                    binding.etVes.setText("")
                    isUpdatingText = false
                    return
                }

                val usdVal = input.toDoubleOrNull()
                if (usdVal != null) {
                    val vesVal = usdVal * rate
                    isUpdatingText = true
                    binding.etVes.setText(df.format(vesVal))
                    isUpdatingText = false
                }
            }
        })

        binding.etVes.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
            override fun afterTextChanged(s: Editable?) {
                if (isUpdatingText) return
                val input = s?.toString()?.trim() ?: ""
                val rate = getActiveRate()

                if (input.isEmpty() || rate <= 0.0) {
                    isUpdatingText = true
                    binding.etUsd.setText("")
                    isUpdatingText = false
                    return
                }

                val vesVal = input.toDoubleOrNull()
                if (vesVal != null) {
                    val usdVal = vesVal / rate
                    isUpdatingText = true
                    binding.etUsd.setText(df.format(usdVal))
                    isUpdatingText = false
                }
            }
        })

        // Quick Preset Chips
        binding.btnQuick1.setOnClickListener { setUsdAmount(1.0) }
        binding.btnQuick5.setOnClickListener { setUsdAmount(5.0) }
        binding.btnQuick10.setOnClickListener { setUsdAmount(10.0) }
        binding.btnQuick20.setOnClickListener { setUsdAmount(20.0) }
        binding.btnQuick50.setOnClickListener { setUsdAmount(50.0) }
        binding.btnQuick100.setOnClickListener { setUsdAmount(100.0) }

        binding.btnClear.setOnClickListener {
            isUpdatingText = true
            binding.etUsd.setText("")
            binding.etVes.setText("")
            isUpdatingText = false
        }
    }

    private fun setUsdAmount(amount: Double) {
        val formatted = df.format(amount)
        binding.etUsd.setText(formatted)
        binding.etUsd.setSelection(formatted.length)
    }

    private fun recalculateFromCurrentUsd() {
        val currentUsd = binding.etUsd.text.toString().toDoubleOrNull()
        val rate = getActiveRate()
        if (currentUsd != null && rate > 0.0) {
            isUpdatingText = true
            binding.etVes.setText(df.format(currentUsd * rate))
            isUpdatingText = false
        }
    }

    private fun getActiveRate(): Double {
        return if (isUsingBcv) bcvRate else paraleloRate
    }

    private fun saveRateMode() {
        getSharedPreferences("tasa_cache", Context.MODE_PRIVATE)
            .edit()
            .putBoolean("key_is_using_bcv", isUsingBcv)
            .apply()
    }

    private fun updateCardVisuals() {
        if (isUsingBcv) {
            binding.cardBcv.background =
                ContextCompat.getDrawable(this, R.drawable.bg_card_selected)
            binding.badgeBcv.text = "• Activa"
            binding.badgeBcv.setTextColor(getColorFromAttr(R.attr.appTextPrimaryColor))

            binding.cardParalelo.background =
                ContextCompat.getDrawable(this, R.drawable.bg_card_unselected)
            binding.badgeParalelo.text = "Toca para usar"
            binding.badgeParalelo.setTextColor(getColorFromAttr(R.attr.appTextSecondaryColor))
        } else {
            binding.cardBcv.background =
                ContextCompat.getDrawable(this, R.drawable.bg_card_unselected)
            binding.badgeBcv.text = "Toca para usar"
            binding.badgeBcv.setTextColor(getColorFromAttr(R.attr.appTextSecondaryColor))

            binding.cardParalelo.background =
                ContextCompat.getDrawable(this, R.drawable.bg_card_selected)
            binding.badgeParalelo.text = "• Activa"
            binding.badgeParalelo.setTextColor(getColorFromAttr(R.attr.appTextPrimaryColor))
        }
    }

    private fun getColorFromAttr(attrResId: Int): Int {
        val typedValue = android.util.TypedValue()
        theme.resolveAttribute(attrResId, typedValue, true)
        return typedValue.data
    }

    private fun loadCachedAndFetch() {
        val cached = repository.getCachedRates()
        if (cached != null) {
            applyRates(cached)
        }
        fetchRatesFromNetwork()
    }

    private fun fetchRatesFromNetwork() {
        binding.tvStatus.text = getString(R.string.status_updating)
        lifecycleScope.launch {
            val result = repository.fetchRates()
            result.onSuccess { rates ->
                applyRates(rates)
            }.onFailure { err ->
                if (bcvRate == 0.0 && paraleloRate == 0.0) {
                    binding.tvStatus.text = getString(R.string.error_fetching)
                }
                Toast.makeText(
                    this@MainActivity,
                    "Error de conexión: ${err.localizedMessage}",
                    Toast.LENGTH_SHORT
                ).show()
            }
        }
    }

    private fun applyRates(rates: ExchangeRates) {
        bcvRate = rates.bcv
        paraleloRate = rates.paralelo

        binding.tvBcvRate.text = String.format(Locale.US, "%.2f Bs.", bcvRate)
        binding.tvParaleloRate.text = String.format(Locale.US, "%.2f Bs.", paraleloRate)

        val statusText = if (rates.isFromCache) {
            "${getString(R.string.status_offline)} • ${rates.lastUpdated}"
        } else {
            String.format(getString(R.string.status_updated_at), rates.lastUpdated)
        }
        binding.tvStatus.text = statusText

        updateCardVisuals()
        recalculateFromCurrentUsd()
    }
}
