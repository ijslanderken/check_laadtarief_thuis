package be.laadprijs

import android.content.Context
import org.json.JSONObject
import java.net.URL
import java.time.LocalDate

/** CREG-tarieven uit creg.json: de versie op GitHub, met de ingebouwde versie als terugval. */
object Creg {
    private const val TIMEOUT_MS = 5_000
    private const val GELDIG_MS = 6 * 60 * 60 * 1000L
    private val PLAUSIBEL = 0.15..0.80 // €/kWh
    private val GEWESTEN = listOf("vlaanderen", "brussel", "wallonie") // zelfde volgorde als R.array.gewesten

    private class Tarief(val begin: LocalDate, val einde: LocalDate, val perGewest: List<Double>)

    private var online = emptyList<Tarief>()
    private var opgehaald = 0L

    /** Tarief in €/kWh, of null als het onbekend is. Gebruikt het netwerk: niet op de UI-thread aanroepen. */
    @Synchronized
    fun tarief(context: Context, dag: LocalDate, gewest: Int): Double? {
        val nu = System.currentTimeMillis()
        if (nu - opgehaald !in 0..GELDIG_MS) runCatching {
            val verbinding = URL(context.getString(R.string.creg_url)).openConnection()
            verbinding.connectTimeout = TIMEOUT_MS
            verbinding.readTimeout = TIMEOUT_MS
            online = lees(verbinding.getInputStream().bufferedReader().use { it.readText() })
            opgehaald = nu
        }
        return zoek(online, dag, gewest) ?: zoek(ingebouwd(context), dag, gewest)
    }

    private fun ingebouwd(context: Context) =
        lees(context.assets.open("creg.json").bufferedReader().use { it.readText() })

    private fun zoek(tarieven: List<Tarief>, dag: LocalDate, gewest: Int) =
        tarieven.firstOrNull { dag in it.begin..it.einde }?.perGewest?.get(gewest)

    private fun lees(tekst: String): List<Tarief> {
        val rijen = JSONObject(tekst).getJSONArray("tarieven")
        return (0 until rijen.length()).map { i ->
            val rij = rijen.getJSONObject(i)
            Tarief(
                LocalDate.parse(rij.getString("begin")), LocalDate.parse(rij.getString("einde")),
                GEWESTEN.map { naam -> rij.getDouble(naam).also { require(it in PLAUSIBEL) } })
        }
    }
}
