package com.nulldnx.tasa

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.SharedPreferences
import android.content.res.Configuration
import android.os.Bundle
import android.text.Editable
import android.text.TextWatcher
import android.view.HapticFeedbackConstants
import android.view.View
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.app.AppCompatDelegate
import androidx.core.content.ContextCompat
import androidx.lifecycle.lifecycleScope
import com.nulldnx.tasa.databinding.ActivityMainBinding
import com.nulldnx.tasa.databinding.DialogCustomRateBinding
import kotlinx.coroutines.launch
import java.text.DecimalFormat
import java.text.DecimalFormatSymbols
import java.util.Locale

enum class RateType(
    val title: String,
    val currencyLabel: String,
    val symbol: String
) {
    BCV_USD("BCV Dollar", "USD ($)", "$"),
    PARALELO_USD("Parallel Dollar", "USD ($)", "$"),
    BCV_EUR("BCV Euro", "EUR (€)", "€"),
    BINANCE_USDT("Binance USDT", "USDT (₮)", "₮"),
    CUSTOM("Custom Rate", "USD ($)", "$")
}

class MainActivity : AppCompatActivity() {

    private lateinit var binding: ActivityMainBinding
    private lateinit var repository: RateRepository
    private lateinit var prefs: SharedPreferences

    private var currentRates: ExchangeRates? = null
    private var selectedRateType: RateType = RateType.BCV_USD
    private var customRate: Double = 0.0

    private var isUpdatingText: Boolean = false

    private val df = DecimalFormat("#,##0.00", DecimalFormatSymbols(Locale.US)).apply {
        isGroupingUsed = true
    }

    companion object {
        private const val PREFS_NAME = "tasa_prefs"
        private const val KEY_THEME = "pref_theme"
        private const val KEY_SELECTED_RATE = "pref_selected_rate"
        private const val KEY_CUSTOM_RATE = "pref_custom_rate"
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        prefs = getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

        // Apply saved theme before view inflation if set
        applySavedTheme()

        super.onCreate(savedInstanceState)
        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)

        repository = RateRepository(this)

        // Restore custom rate
        val savedCustomRateStr = prefs.getString(KEY_CUSTOM_RATE, "0.0")
        customRate = savedCustomRateStr?.toDoubleOrNull() ?: 0.0

        // Restore selected rate
        val savedRateName = prefs.getString(KEY_SELECTED_RATE, RateType.BCV_USD.name)
        selectedRateType = try {
            RateType.valueOf(savedRateName ?: RateType.BCV_USD.name)
        } catch (_: Exception) {
            RateType.BCV_USD
        }

        updateThemeToggleButton()
        setupListeners()
        updateCurrencyLabels()
        updateCustomRateDisplay()
        updateCardVisuals()

        loadCachedAndFetch()
    }

    private fun applySavedTheme() {
        val themePref = prefs.getString(KEY_THEME, "system")
        when (themePref) {
            "dark" -> AppCompatDelegate.setDefaultNightMode(AppCompatDelegate.MODE_NIGHT_YES)
            "light" -> AppCompatDelegate.setDefaultNightMode(AppCompatDelegate.MODE_NIGHT_NO)
            else -> AppCompatDelegate.setDefaultNightMode(AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM)
        }
    }

    private fun isCurrentlyDarkMode(): Boolean {
        val currentNightMode = resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK
        return currentNightMode == Configuration.UI_MODE_NIGHT_YES
    }

    private fun updateThemeToggleButton() {
        val isDark = isCurrentlyDarkMode()
        binding.btnThemeToggle.text = if (isDark) {
            getString(R.string.theme_light_action)
        } else {
            getString(R.string.theme_dark_action)
        }
    }

    private fun toggleTheme() {
        val isDark = isCurrentlyDarkMode()
        val newTheme = if (isDark) "light" else "dark"
        prefs.edit().putString(KEY_THEME, newTheme).apply()

        val mode = if (isDark) {
            AppCompatDelegate.MODE_NIGHT_NO
        } else {
            AppCompatDelegate.MODE_NIGHT_YES
        }
        AppCompatDelegate.setDefaultNightMode(mode)
    }

    private fun copyToClipboard(label: String, textToCopy: String, toastMsg: String, view: View? = null) {
        if (textToCopy.isBlank()) {
            Toast.makeText(this, getString(R.string.toast_nothing_to_copy), Toast.LENGTH_SHORT).show()
            return
        }
        val clipboard = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        val clip = ClipData.newPlainText(label, textToCopy)
        clipboard.setPrimaryClip(clip)

        view?.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
        Toast.makeText(this, toastMsg, Toast.LENGTH_SHORT).show()
    }

    private fun setupListeners() {
        // Theme toggle
        binding.btnThemeToggle.setOnClickListener {
            toggleTheme()
        }

        // Rate Card Selection (Normal click)
        binding.cardBcvUsd.setOnClickListener { selectRate(RateType.BCV_USD) }
        binding.cardParaleloUsd.setOnClickListener { selectRate(RateType.PARALELO_USD) }
        binding.cardBcvEur.setOnClickListener { selectRate(RateType.BCV_EUR) }
        binding.cardUsdt.setOnClickListener { selectRate(RateType.BINANCE_USDT) }
        binding.cardCustomRate.setOnClickListener {
            if (customRate <= 0.0) {
                showCustomRateDialog()
            } else {
                selectRate(RateType.CUSTOM)
            }
        }
        binding.btnEditCustomRate.setOnClickListener {
            showCustomRateDialog()
        }

        // Rate Card Long Click (Copy Rate)
        binding.cardBcvUsd.setOnLongClickListener { view ->
            val rate = currentRates?.bcvUsd ?: 0.0
            if (rate > 0.0) {
                val formatted = df.format(rate)
                copyToClipboard(
                    label = "BCV Rate",
                    textToCopy = formatted,
                    toastMsg = String.format(getString(R.string.toast_copied_rate), "BCV", formatted),
                    view = view
                )
            }
            true
        }

        binding.cardParaleloUsd.setOnLongClickListener { view ->
            val rate = currentRates?.paraleloUsd ?: 0.0
            if (rate > 0.0) {
                val formatted = df.format(rate)
                copyToClipboard(
                    label = "Parallel Rate",
                    textToCopy = formatted,
                    toastMsg = String.format(getString(R.string.toast_copied_rate), "Parallel", formatted),
                    view = view
                )
            }
            true
        }

        binding.cardBcvEur.setOnLongClickListener { view ->
            val rate = currentRates?.bcvEur ?: 0.0
            if (rate > 0.0) {
                val formatted = df.format(rate)
                copyToClipboard(
                    label = "BCV Euro Rate",
                    textToCopy = formatted,
                    toastMsg = String.format(getString(R.string.toast_copied_rate), "Euro", formatted),
                    view = view
                )
            }
            true
        }

        binding.cardUsdt.setOnLongClickListener { view ->
            val rate = currentRates?.binanceUsdt ?: 0.0
            if (rate > 0.0) {
                val formatted = df.format(rate)
                copyToClipboard(
                    label = "USDT Rate",
                    textToCopy = formatted,
                    toastMsg = String.format(getString(R.string.toast_copied_rate), "USDT", formatted),
                    view = view
                )
            }
            true
        }

        binding.cardCustomRate.setOnLongClickListener { view ->
            if (customRate > 0.0) {
                val formatted = df.format(customRate)
                copyToClipboard(
                    label = "Custom Rate",
                    textToCopy = formatted,
                    toastMsg = String.format(getString(R.string.toast_copied_rate), "Custom", formatted),
                    view = view
                )
            } else {
                showCustomRateDialog()
            }
            true
        }

        // Calculator Fields Long Click (Copy Amount)
        binding.etVes.setOnLongClickListener { view ->
            val text = binding.etVes.text.toString().trim()
            if (text.isNotEmpty()) {
                copyToClipboard(
                    label = "VES Amount",
                    textToCopy = text,
                    toastMsg = String.format(getString(R.string.toast_copied_amount), "$text Bs."),
                    view = view
                )
            } else {
                Toast.makeText(this, getString(R.string.toast_nothing_to_copy), Toast.LENGTH_SHORT).show()
            }
            true
        }

        binding.etForeign.setOnLongClickListener { view ->
            val text = binding.etForeign.text.toString().trim()
            if (text.isNotEmpty()) {
                copyToClipboard(
                    label = "Foreign Amount",
                    textToCopy = text,
                    toastMsg = String.format(getString(R.string.toast_copied_amount), "$text ${selectedRateType.symbol}"),
                    view = view
                )
            } else {
                Toast.makeText(this, getString(R.string.toast_nothing_to_copy), Toast.LENGTH_SHORT).show()
            }
            true
        }

        // Quick Copy Button for VES
        binding.btnCopyVes.setOnClickListener { view ->
            val text = binding.etVes.text.toString().trim()
            if (text.isNotEmpty()) {
                copyToClipboard(
                    label = "VES Amount",
                    textToCopy = text,
                    toastMsg = String.format(getString(R.string.toast_copied_amount), "$text Bs."),
                    view = view
                )
            } else {
                Toast.makeText(this, getString(R.string.toast_nothing_to_copy), Toast.LENGTH_SHORT).show()
            }
        }

        // Refresh
        binding.btnRefresh.setOnClickListener {
            fetchRatesFromNetwork()
        }

        // Bidirectional Calculator Listeners
        binding.etForeign.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
            override fun afterTextChanged(s: Editable?) {
                if (isUpdatingText) return
                val input = s?.toString()?.trim() ?: ""
                val rate = getActiveRateValue()

                if (input.isEmpty() || rate <= 0.0) {
                    isUpdatingText = true
                    binding.etVes.setText("")
                    isUpdatingText = false
                    return
                }

                val foreignVal = input.replace(",", "").toDoubleOrNull()
                if (foreignVal != null) {
                    val vesVal = foreignVal * rate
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
                val rate = getActiveRateValue()

                if (input.isEmpty() || rate <= 0.0) {
                    isUpdatingText = true
                    binding.etForeign.setText("")
                    isUpdatingText = false
                    return
                }

                val vesVal = input.replace(",", "").toDoubleOrNull()
                if (vesVal != null) {
                    val foreignVal = vesVal / rate
                    isUpdatingText = true
                    binding.etForeign.setText(df.format(foreignVal))
                    isUpdatingText = false
                }
            }
        })

        // Quick Presets
        binding.btnQuick1.setOnClickListener { setForeignAmount(1.0) }
        binding.btnQuick5.setOnClickListener { setForeignAmount(5.0) }
        binding.btnQuick10.setOnClickListener { setForeignAmount(10.0) }
        binding.btnQuick20.setOnClickListener { setForeignAmount(20.0) }
        binding.btnQuick50.setOnClickListener { setForeignAmount(50.0) }
        binding.btnQuick100.setOnClickListener { setForeignAmount(100.0) }

        binding.btnClear.setOnClickListener {
            isUpdatingText = true
            binding.etForeign.setText("")
            binding.etVes.setText("")
            isUpdatingText = false
        }
    }

    private fun showCustomRateDialog() {
        val dialogBinding = DialogCustomRateBinding.inflate(layoutInflater)
        val dialog = AlertDialog.Builder(this)
            .setView(dialogBinding.root)
            .create()

        dialog.window?.setBackgroundDrawableResource(android.R.color.transparent)

        val bcv = currentRates?.bcvUsd ?: 0.0
        val paralelo = currentRates?.paraleloUsd ?: 0.0

        if (bcv > 0.0 || paralelo > 0.0) {
            dialogBinding.tvCustomRateRef.text = buildString {
                append("Enter rate per dollar to calculate:\n")
                if (bcv > 0.0) append("Ref. BCV: ${df.format(bcv)} Bs. ")
                if (paralelo > 0.0) append("• Parallel: ${df.format(paralelo)} Bs.")
            }
        }

        if (customRate > 0.0) {
            val formatted = df.format(customRate)
            dialogBinding.etCustomRateInput.setText(formatted)
            dialogBinding.etCustomRateInput.setSelection(formatted.length)
        }

        dialogBinding.btnQuickCopyBcv.setOnClickListener {
            if (bcv > 0.0) {
                val formatted = df.format(bcv)
                dialogBinding.etCustomRateInput.setText(formatted)
                dialogBinding.etCustomRateInput.setSelection(formatted.length)
            }
        }

        dialogBinding.btnQuickCopyParalelo.setOnClickListener {
            if (paralelo > 0.0) {
                val formatted = df.format(paralelo)
                dialogBinding.etCustomRateInput.setText(formatted)
                dialogBinding.etCustomRateInput.setSelection(formatted.length)
            }
        }

        dialogBinding.btnCancelCustomRate.setOnClickListener {
            dialog.dismiss()
        }

        dialogBinding.btnApplyCustomRate.setOnClickListener {
            val inputStr = dialogBinding.etCustomRateInput.text.toString().trim()
            val parsed = inputStr.replace(",", "").toDoubleOrNull()
            if (parsed == null || parsed <= 0.0) {
                Toast.makeText(this, getString(R.string.toast_invalid_rate), Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }

            customRate = parsed
            prefs.edit().putString(KEY_CUSTOM_RATE, parsed.toString()).apply()
            updateCustomRateDisplay()
            selectRate(RateType.CUSTOM)
            recalculateFromCurrentForeign()
            dialog.dismiss()
        }

        dialog.show()
    }

    private fun selectRate(type: RateType) {
        if (type == RateType.CUSTOM && customRate <= 0.0) {
            showCustomRateDialog()
            return
        }
        selectedRateType = type
        prefs.edit().putString(KEY_SELECTED_RATE, type.name).apply()
        updateCurrencyLabels()
        updateCardVisuals()
        recalculateFromCurrentForeign()
    }

    private fun updateCurrencyLabels() {
        binding.labelForeign.text = selectedRateType.currencyLabel
        val s = selectedRateType.symbol
        binding.btnQuick1.text = "$s 1"
        binding.btnQuick5.text = "$s 5"
        binding.btnQuick10.text = "$s 10"
        binding.btnQuick20.text = "$s 20"
        binding.btnQuick50.text = "$s 50"
        binding.btnQuick100.text = "$s 100"
    }

    private fun updateCustomRateDisplay() {
        binding.tvCustomRate.text = if (customRate > 0.0) {
            String.format(Locale.US, "%,.2f Bs.", customRate)
        } else {
            "Not set"
        }
    }

    private fun setForeignAmount(amount: Double) {
        val formatted = df.format(amount)
        binding.etForeign.setText(formatted)
        binding.etForeign.setSelection(formatted.length)
    }

    private fun recalculateFromCurrentForeign() {
        val current = binding.etForeign.text.toString().replace(",", "").toDoubleOrNull()
        val rate = getActiveRateValue()
        if (current != null && rate > 0.0) {
            isUpdatingText = true
            binding.etVes.setText(df.format(current * rate))
            isUpdatingText = false
        }
    }

    private fun getActiveRateValue(): Double {
        if (selectedRateType == RateType.CUSTOM) {
            return customRate
        }
        val r = currentRates ?: return 0.0
        return when (selectedRateType) {
            RateType.BCV_USD -> r.bcvUsd
            RateType.PARALELO_USD -> r.paraleloUsd
            RateType.BCV_EUR -> r.bcvEur
            RateType.BINANCE_USDT -> r.binanceUsdt
            RateType.CUSTOM -> customRate
        }
    }

    private fun updateCardVisuals() {
        val primaryColor = getColorFromAttr(R.attr.appTextPrimaryColor)
        val secondaryColor = getColorFromAttr(R.attr.appTextSecondaryColor)
        val selectedBg = ContextCompat.getDrawable(this, R.drawable.bg_card_selected)
        val unselectedBg = ContextCompat.getDrawable(this, R.drawable.bg_card_unselected)

        fun updateCard(isSelected: Boolean, card: View, badge: android.widget.TextView) {
            card.background = if (isSelected) selectedBg else unselectedBg
            badge.text = if (isSelected) "• Active" else "Tap to use"
            badge.setTextColor(if (isSelected) primaryColor else secondaryColor)
        }

        updateCard(selectedRateType == RateType.BCV_USD, binding.cardBcvUsd, binding.badgeBcvUsd)
        updateCard(selectedRateType == RateType.PARALELO_USD, binding.cardParaleloUsd, binding.badgeParaleloUsd)
        updateCard(selectedRateType == RateType.BCV_EUR, binding.cardBcvEur, binding.badgeBcvEur)
        updateCard(selectedRateType == RateType.BINANCE_USDT, binding.cardUsdt, binding.badgeUsdt)
        updateCard(selectedRateType == RateType.CUSTOM, binding.cardCustomRate, binding.badgeCustomRate)

        // Comparison badge
        val bcv = currentRates?.bcvUsd ?: 0.0
        if (selectedRateType == RateType.CUSTOM && customRate > 0.0 && bcv > 0.0) {
            val diff = customRate - bcv
            val pct = (diff / bcv) * 100.0
            val sign = if (diff >= 0) "+" else ""
            binding.tvCustomComparison.visibility = View.VISIBLE
            binding.tvCustomComparison.text = String.format(Locale.US, "vs BCV: %s%,.2f Bs. (%s%.1f%%)", sign, diff, sign, pct)
        } else {
            binding.tvCustomComparison.visibility = View.GONE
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
                if (currentRates == null) {
                    binding.tvStatus.text = getString(R.string.error_fetching)
                }
                Toast.makeText(
                    this@MainActivity,
                    "Connection error: ${err.localizedMessage}",
                    Toast.LENGTH_SHORT
                ).show()
            }
        }
    }

    private fun applyRates(rates: ExchangeRates) {
        currentRates = rates

        binding.tvBcvUsdRate.text = String.format(Locale.US, "%,.2f Bs.", rates.bcvUsd)
        binding.tvParaleloUsdRate.text = String.format(Locale.US, "%,.2f Bs.", rates.paraleloUsd)
        binding.tvBcvEurRate.text = String.format(Locale.US, "%,.2f Bs.", rates.bcvEur)
        binding.tvUsdtRate.text = String.format(Locale.US, "%,.2f Bs.", rates.binanceUsdt)
        updateCustomRateDisplay()

        val statusText = if (rates.isFromCache) {
            "${getString(R.string.status_offline)} • ${rates.lastUpdated}"
        } else {
            String.format(getString(R.string.status_updated_at), rates.lastUpdated)
        }
        binding.tvStatus.text = statusText

        updateCardVisuals()
        recalculateFromCurrentForeign()
    }
}
