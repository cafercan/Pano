package com.cafercan.pano

import java.util.Locale

/** Central Bank of the Republic of Türkiye: indicative rates, published once a working day around 15:30. */
const val TCMB_URL = "https://www.tcmb.gov.tr/kurlar/today.xml"

data class Rates(
    /** Bulletin date as TCMB writes it, e.g. "16.12.2026". */
    val date: String,
    val usd: Double,
    val eur: Double,
    val at: Long,
) {
    fun text(): String = "USD ${tl(usd)} · EUR ${tl(eur)}"

    private fun tl(v: Double) = String.format(Locale("tr", "TR"), "%.2f", v)
}

/** Reads USD and EUR forex selling rates from today.xml. */
fun parseTcmb(xml: String, at: Long): Rates {
    val date = Regex("""Tarih="([^"]+)"""").find(xml)?.groupValues?.get(1) ?: ""
    fun selling(code: String): Double {
        val block = Regex("""CurrencyCode="$code"[\s\S]*?</Currency>""").find(xml)?.value
            ?: throw IllegalArgumentException("no $code in TCMB reply")
        return Regex("""<ForexSelling>([\d.]+)</ForexSelling>""").find(block)?.groupValues?.get(1)?.toDouble()
            ?: throw IllegalArgumentException("no $code selling rate")
    }
    return Rates(date, selling("USD"), selling("EUR"), at)
}
