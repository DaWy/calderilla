package app.calderilla.data

import java.math.BigDecimal
import java.text.DecimalFormat
import java.text.DecimalFormatSymbols
import java.text.NumberFormat
import java.util.Currency
import java.util.Locale

/**
 * Los importes se guardan siempre en centésimas, sea cual sea la moneda. Así, cambiar de moneda
 * en Ajustes nunca obliga a recalcular lo ya anotado.
 */
object Money {
    /** Monedas que en la práctica se usan sin decimales aunque la norma ISO diga otra cosa. */
    private val wholeUnitCurrencies = setOf("COP", "CLP", "PYG", "CRC")

    fun usesDecimals(currency: String): Boolean =
        currency !in wholeUnitCurrencies && Currency.getInstance(currency).defaultFractionDigits > 0

    /** Los yuanes se escriben como en China (¥1,234.50), aunque el móvil esté en español. */
    private fun conventions(currency: String, device: Locale): Locale = if (currency == "CNY") Locale.CHINA else device

    private fun symbol(currency: String, locale: Locale): String =
        if (currency == "CNY") "¥" else Currency.getInstance(currency).getSymbol(locale)

    fun format(amount: Long, currency: String, device: Locale = Locale.getDefault()): String {
        val locale = conventions(currency, device)
        val digits = if (usesDecimals(currency)) 2 else 0
        return NumberFormat.getCurrencyInstance(locale).apply {
            this.currency = Currency.getInstance(currency)
            if (this is DecimalFormat) {
                decimalFormatSymbols = decimalFormatSymbols.apply { currencySymbol = symbol(currency, locale) }
            }
            minimumFractionDigits = digits
            maximumFractionDigits = digits
        }.format(BigDecimal.valueOf(amount, 2))
    }

    /** Coma en España, punto en China o México: lo usan el teclado, los campos y el CSV. */
    fun decimalSeparator(currency: String, device: Locale = Locale.getDefault()): Char =
        DecimalFormatSymbols.getInstance(conventions(currency, device)).decimalSeparator

    /** El importe a medio teclear, con el símbolo donde corresponde. */
    fun formatTyped(entry: AmountEntry, currency: String, device: Locale = Locale.getDefault()): String {
        val locale = conventions(currency, device)
        val whole = NumberFormat.getIntegerInstance(locale).format(entry.text.substringBefore(',').ifEmpty { "0" }.toLong())
        val decimals = if (',' in entry.text) decimalSeparator(currency, device) + entry.text.substringAfter(',') else ""
        val symbol = symbol(currency, locale)
        val symbolFirst = (NumberFormat.getCurrencyInstance(locale) as? DecimalFormat)?.toPattern()?.startsWith("¤") == true
        return if (symbolFirst) "$symbol$whole$decimals" else "$whole$decimals\u00A0$symbol"
    }

    const val DEFAULT_CURRENCY = "CNY"
}

/** Lo que se va tecleando: solo dígitos y, como mucho, una coma decimal. */
@JvmInline
value class AmountEntry(val text: String = "") {
    fun digit(digit: Char): AmountEntry {
        val decimals = text.substringAfter(',', missingDelimiterValue = "")
        return when {
            ',' in text && decimals.length >= 2 -> this
            ',' !in text && text.length >= MAX_WHOLE_DIGITS -> this
            text == "0" -> AmountEntry(digit.toString())
            else -> AmountEntry(text + digit)
        }
    }

    fun comma(): AmountEntry = when {
        ',' in text -> this
        text.isEmpty() -> AmountEntry("0,")
        else -> AmountEntry("$text,")
    }

    fun thousand(): AmountEntry =
        if (text.isEmpty() || text == "0") this else digit('0').digit('0').digit('0')

    fun backspace(): AmountEntry = AmountEntry(text.dropLast(1))

    /** Texto para un campo editable, con el separador de la moneda. */
    fun localized(currency: String): String = text.replace(',', Money.decimalSeparator(currency))

    val hundredths: Long
        get() {
            val whole = text.substringBefore(',').ifEmpty { "0" }.toLong()
            val decimals = text.substringAfter(',', "").padEnd(2, '0').toLong()
            return whole * 100 + decimals
        }

    companion object {
        private const val MAX_WHOLE_DIGITS = 9

        /** Interpreta texto libre (campo de edición). Acepta coma o punto como separador decimal. */
        fun parse(raw: String): AmountEntry? {
            val clean = raw.trim().replace('.', ',')
            return if (Regex("""\d{1,$MAX_WHOLE_DIGITS}(,\d{0,2})?""").matches(clean)) AmountEntry(clean) else null
        }

        fun of(hundredths: Long): AmountEntry {
            val decimals = hundredths % 100
            val whole = (hundredths / 100).toString()
            return AmountEntry(if (decimals == 0L) whole else "$whole,${decimals.toString().padStart(2, '0')}")
        }
    }
}
