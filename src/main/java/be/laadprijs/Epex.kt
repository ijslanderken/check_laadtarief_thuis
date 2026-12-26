package be.laadprijs

import android.content.Context
import org.json.JSONException
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.time.DayOfWeek
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.ZonedDateTime
import java.time.temporal.TemporalAdjusters

/** Eén kwartier met de EPEX-prijs in €/kWh. */
class Kwartier(val tijd: ZonedDateTime, val epex: Double)

/** De kwartieren van een dag, met de tekst (string-resource) die de gebruikte bron vermeldt. */
class Kwartieren(val lijst: List<Kwartier>, val bron: Int)

/** Belgische day-ahead kwartierprijzen van Energy-Charts, of van SMARD.de als Energy-Charts niet werkt. */
object Epex {
    private const val TIMEOUT_MS = 15_000
    private const val EENHEID = "EUR / MWh"

    /** De bron is onbereikbaar of geeft een onbruikbaar antwoord. */
    private class BronFout(val geenVerbinding: Boolean = false) : Exception()

    // Energy-Charts laat maar 2 aanvragen per minuut toe. Volledige dagen wijzigen niet meer en worden onthouden.
    private val onthouden = HashMap<LocalDate, Kwartieren>()

    /** Kwartieren in een dag: 96, of 92 en 100 bij de overgang naar zomer- en wintertijd. */
    fun aantalKwartieren(dag: LocalDate) =
        (Duration.between(dag.atStartOfDay(ZONE), dag.plusDays(1).atStartOfDay(ZONE)).toMinutes() / 15).toInt()

    /** Haalt de prijzen van een dag op; ontbrekende waarden worden overgeslagen. Niet op de UI-thread aanroepen. */
    @Synchronized
    fun haal(context: Context, dag: LocalDate): Kwartieren {
        onthouden[dag]?.let { return it }
        val kwartieren = try {
            Kwartieren(energyCharts(context, dag), R.string.bron)
        } catch (eerste: BronFout) {
            try {
                Kwartieren(smard(context, dag), R.string.bron_smard)
            } catch (tweede: BronFout) {
                throw PrijsFout(
                    if (eerste.geenVerbinding && tweede.geenVerbinding) R.string.epex_geen_verbinding
                    else R.string.epex_niet_beschikbaar)
            }
        }
        if (kwartieren.lijst.isEmpty()) throw PrijsFout(R.string.epex_nog_niet, dag)
        if (kwartieren.lijst.size == aantalKwartieren(dag)) onthouden[dag] = kwartieren
        return kwartieren
    }

    private fun energyCharts(context: Context, dag: LocalDate) =
        lees(context.getString(R.string.epex_url, dag), dag) { json ->
            val tijden = json.getJSONArray("unix_seconds")
            val prijzen = json.getJSONArray("price")
            if (tijden.length() != prijzen.length() || (tijden.length() > 0 && json.getString("unit") != EENHEID))
                throw BronFout()
            (0 until tijden.length()).filter { !prijzen.isNull(it) }
                .map { Instant.ofEpochSecond(tijden.getLong(it)) to prijzen.getDouble(it) }
        }

    /** SMARD heeft één bestand per week, genoemd naar maandag 00:00 in milliseconden. */
    private fun smard(context: Context, dag: LocalDate): List<Kwartier> {
        val maandag = dag.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY)).atStartOfDay(ZONE)
        // Als tekst, zodat getString er geen scheidingstekens in zet.
        val week = maandag.toInstant().toEpochMilli().toString()
        return lees(context.getString(R.string.smard_url, week), dag) { json ->
            val reeks = json.getJSONArray("series")
            (0 until reeks.length()).map { reeks.getJSONArray(it) }.filter { !it.isNull(1) }
                .map { Instant.ofEpochMilli(it.getLong(0)) to it.getDouble(1) }
        }
    }

    /** Leest de prijzen in €/MWh van een adres; een lege lijst betekent dat er nog geen prijzen zijn. */
    private fun lees(url: String, dag: LocalDate, ontleed: (JSONObject) -> List<Pair<Instant, Double>>): List<Kwartier> {
        val antwoord = try {
            download(url)
        } catch (e: IOException) {
            throw BronFout(geenVerbinding = true)
        } ?: return emptyList()
        return try {
            ontleed(JSONObject(antwoord))
        } catch (e: JSONException) {
            throw BronFout()
        }.map { (tijd, prijs) -> Kwartier(tijd.atZone(ZONE), prijs / 1000) } // €/MWh -> €/kWh
            .filter { it.tijd.toLocalDate() == dag }
    }

    /** Geeft null als de server geen gegevens heeft voor de gevraagde dag. */
    private fun download(url: String): String? {
        val verbinding = URL(url).openConnection() as HttpURLConnection
        verbinding.connectTimeout = TIMEOUT_MS
        verbinding.readTimeout = TIMEOUT_MS
        return when (verbinding.responseCode) {
            HttpURLConnection.HTTP_OK -> verbinding.inputStream.bufferedReader().use { it.readText() }
            HttpURLConnection.HTTP_NOT_FOUND -> null
            else -> throw BronFout()
        }
    }
}