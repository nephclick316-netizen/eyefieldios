package com.nephclick.eyefield.utils

import kotlin.math.abs
import kotlin.math.roundToLong

object CurrencyConverter {
    val supportedCurrencies = listOf(
        // Africa
        "BIF", "XOF", "XAF", "ZAR", "UGX", "KES", "TZS", "RWF", "CDF",
        "NGN", "GHS", "EGP", "MAD", "ETB", "ZMW", "BWP", "MZN", "TND", "DZD",
        // Europe
        "EUR", "GBP", "SEK", "NOK", "DKK", "CHF", "PLN", "CZK", "HUF", "RON", "TRY",
        // Global
        "USD", "CAD", "AUD", "JPY", "CNY", "INR", "AED"
    )

    val currencyFlags = mapOf(
        "BIF" to "🇧🇮", "XOF" to "🇸🇳", "XAF" to "🇨🇲", "ZAR" to "🇿🇦",
        "UGX" to "🇺🇬", "KES" to "🇰🇪", "TZS" to "🇹🇿", "RWF" to "🇷🇼",
        "CDF" to "🇨🇩", "NGN" to "🇳🇬", "GHS" to "🇬🇭", "EGP" to "🇪🇬",
        "MAD" to "🇲🇦", "ETB" to "🇪🇹", "ZMW" to "🇿🇲", "BWP" to "🇧🇼",
        "MZN" to "🇲🇿", "TND" to "🇹🇳", "DZD" to "🇩🇿",
        "EUR" to "🇪🇺", "GBP" to "🇬🇧", "SEK" to "🇸🇪", "NOK" to "🇳🇴",
        "DKK" to "🇩🇰", "CHF" to "🇨🇭", "PLN" to "🇵🇱", "CZK" to "🇨🇿",
        "HUF" to "🇭🇺", "RON" to "🇷🇴", "TRY" to "🇹🇷",
        "USD" to "🇺🇸", "CAD" to "🇨🇦", "AUD" to "🇦🇺", "JPY" to "🇯🇵",
        "CNY" to "🇨🇳", "INR" to "🇮🇳", "AED" to "🇦🇪"
    )

    val currencyNames = mapOf(
        "BIF" to "🇧🇮 Burundi (BIF)", "XOF" to "🇸🇳 CFA West (XOF)", "XAF" to "🇨🇲 CFA Central (XAF)",
        "ZAR" to "🇿🇦 South Africa (ZAR)", "UGX" to "🇺🇬 Uganda (UGX)", "KES" to "🇰🇪 Kenya (KES)",
        "TZS" to "🇹🇿 Tanzania (TZS)", "RWF" to "🇷🇼 Rwanda (RWF)", "CDF" to "🇨🇩 DR Congo (CDF)",
        "NGN" to "🇳🇬 Nigeria (NGN)", "GHS" to "🇬🇭 Ghana (GHS)", "EGP" to "🇪🇬 Egypt (EGP)",
        "MAD" to "🇲🇦 Morocco (MAD)", "ETB" to "🇪🇹 Ethiopia (ETB)", "ZMW" to "🇿🇲 Zambia (ZMW)",
        "BWP" to "🇧🇼 Botswana (BWP)", "MZN" to "🇲🇿 Mozambique (MZN)", "TND" to "🇹🇳 Tunisia (TND)",
        "DZD" to "🇩🇿 Algeria (DZD)",
        "EUR" to "🇪🇺 Euro (EUR)", "GBP" to "🇬🇧 UK Pound (GBP)", "SEK" to "🇸🇪 Sweden (SEK)",
        "NOK" to "🇳🇴 Norway (NOK)", "DKK" to "🇩🇰 Denmark (DKK)", "CHF" to "🇨🇭 Switzerland (CHF)",
        "PLN" to "🇵🇱 Poland (PLN)", "CZK" to "🇨🇿 Czechia (CZK)", "HUF" to "🇭🇺 Hungary (HUF)",
        "RON" to "🇷🇴 Romania (RON)", "TRY" to "🇹🇷 Turkey (TRY)",
        "USD" to "🇺🇸 US Dollar (USD)", "CAD" to "🇨🇦 Canada (CAD)", "AUD" to "🇦🇺 Australia (AUD)",
        "JPY" to "🇯🇵 Japan (JPY)", "CNY" to "🇨🇳 China (CNY)", "INR" to "🇮🇳 India (INR)", "AED" to "🇦🇪 UAE (AED)"
    )

    // Approximate rates relative to 1 UGX (overridden dynamically by live daily rates when loaded)
    private val fallbackUgxRates = mapOf(
        "UGX" to 1.0,
        "BIF" to 0.78,
        "XOF" to 0.165,
        "XAF" to 0.165,
        "ZAR" to 0.0049,
        "KES" to 0.035,
        "TZS" to 0.69,
        "RWF" to 0.36,
        "CDF" to 0.76,
        "NGN" to 0.42,
        "GHS" to 0.0041,
        "EGP" to 0.013,
        "MAD" to 0.0027,
        "ETB" to 0.032,
        "ZMW" to 0.0072,
        "BWP" to 0.0036,
        "MZN" to 0.017,
        "TND" to 0.00084,
        "DZD" to 0.036,
        "EUR" to 0.00025,
        "GBP" to 0.00021,
        "SEK" to 0.00285,
        "NOK" to 0.00295,
        "DKK" to 0.00185,
        "CHF" to 0.00024,
        "PLN" to 0.00107,
        "CZK" to 0.0063,
        "HUF" to 0.098,
        "RON" to 0.00123,
        "TRY" to 0.0092,
        "USD" to 0.00027,
        "CAD" to 0.00037,
        "AUD" to 0.00041,
        "JPY" to 0.041,
        "CNY" to 0.00195,
        "INR" to 0.0228,
        "AED" to 0.00099
    )

    private val zeroDecimalCurrencies = setOf("UGX", "BIF", "RWF", "TZS", "CDF", "XOF", "XAF", "JPY", "HUF")

    fun normalize(raw: String?): String {
        val c = raw?.trim()?.uppercase() ?: return "USD"
        return when (c) {
            "$", "US$", "DOLLAR", "DOLLARS" -> "USD"
            "€", "EURO" -> "EUR"
            "£", "POUND" -> "GBP"
            "FCFA", "CFA" -> "XOF"
            "USH", "UGSH" -> "UGX"
            "KSH" -> "KES"
            "TSH" -> "TZS"
            "FBU" -> "BIF"
            "FRW" -> "RWF"
            "FC" -> "CDF"
            else -> c.take(3).ifBlank { "USD" }
        }
    }

    fun convert(amount: Double, fromCurrency: String?, toCurrency: String?, liveRates: Map<String, Double> = GlobalState.liveUgxRates.value): Double {
        val from = normalize(fromCurrency)
        val to = normalize(toCurrency)
        if (from == to) return amount
        val fromRate = liveRates[from] ?: fallbackUgxRates[from] ?: 1.0
        val toRate = liveRates[to] ?: fallbackUgxRates[to] ?: 1.0
        if (fromRate <= 0.0) return amount
        val inUgx = amount / fromRate
        return inUgx * toRate
    }

    fun formatAmount(amount: Double, currencyCode: String?): String {
        val code = normalize(currencyCode)
        val safe = if (amount.isNaN() || amount.isInfinite()) 0.0 else amount
        val isNeg = safe < 0.0
        val absVal = abs(safe)

        return if (code in zeroDecimalCurrencies) {
            val whole = absVal.roundToLong()
            val formatted = addThousandsSeparators(whole.toString())
            if (isNeg) "-$formatted" else formatted
        } else {
            val centsTotal = (absVal * 100.0).roundToLong()
            val whole = centsTotal / 100L
            val cents = (centsTotal % 100L).toString().padStart(2, '0')
            val formatted = "${addThousandsSeparators(whole.toString())}.$cents"
            if (isNeg) "-$formatted" else formatted
        }
    }

    fun formatConverted(amount: Double, fromCurrency: String?, toCurrency: String?, liveRates: Map<String, Double> = GlobalState.liveUgxRates.value): String {
        val target = normalize(toCurrency)
        val converted = convert(amount, fromCurrency, target, liveRates)
        return "$target ${formatAmount(converted, target)}"
    }

    private fun addThousandsSeparators(digits: String): String {
        val sb = StringBuilder()
        var count = 0
        for (i in digits.length - 1 downTo 0) {
            sb.append(digits[i])
            count++
            if (count % 3 == 0 && i != 0) sb.append(',')
        }
        return sb.reverse().toString()
    }
}
