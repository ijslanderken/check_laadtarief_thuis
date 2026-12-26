package be.laadprijs

import android.content.Context
import org.json.JSONException
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.ZonedDateTime

/** Eén kwartier met de EPEX-prijs in €/kWh. */
class Kwartier(val tijd: ZonedDateTime, val epex: Double)

/** Fout bij het ophalen van de prijzen, met een tekst voor de gebruiker. */
class EpexFout(private val tekst: Int, private vararg val details: Any) : Exception() {
    fun melding(context: Context) = context.getString(tekst, *details)
}

/** Belgische day-ahead kwartierprijzen van Energy-Charts. */
object Epex {
    private const val TIMEOUT_MS = 15_000
    private const val EENHEID = "EUR / MWh"
    private const val HTTP_TE_VEEL = 429

    // De API laat maar 2 aanvragen per minuut toe. Volledige dagen wijzigen niet meer en worden onthouden.
    private val onthouden = HashMap<LocalDate, List<Kwartier>>()

    /** Kwartieren in een dag: 96, of 92 en 100 bij de overgang naar zomer- en wintertijd. */
    fun aantalKwartieren(dag: LocalDate) =
        (Duration.between(dag.atStartOfDay(ZONE), dag.plusDays(1).atStartOfDay(ZONE)).toMinutes() / 15).toInt()

    /** Haalt de prijzen van een dag op; ontbrekende waarden worden overgeslagen. Niet op de UI-thread aanroepen. */
    @Synchronized
    fun haal(context: Context, dag: LocalDate): List<Kwartier> {
        onthouden[dag]?.let { return it }
        val antwoord = try {
            download(context.getString(R.string.epex_url, dag))
        } catch (e: IOException) {
            throw EpexFout(R.string.epex_geen_verbinding)
        }
        val kwartieren = try {
            lees(JSONObject(antwoord ?: throw EpexFout(R.string.epex_nog_niet, dag)), dag)
        } catch (e: JSONException) {
            throw EpexFout(R.string.epex_onverwacht)
        }
        if (kwartieren.isEmpty()) throw EpexFout(R.string.epex_nog_niet, dag)
        if (kwartieren.size == aantalKwartieren(dag)) onthouden[dag] = kwartieren
        return kwartieren
    }

    /** Geeft null als de server geen gegevens heeft voor de gevraagde dag. */
    private fun download(url: String): String? {
        val verbinding = URL(url).openConnection() as HttpURLConnection
        verbinding.connectTimeout = TIMEOUT_MS
        verbinding.readTimeout = TIMEOUT_MS
        return when (val code = verbinding.responseCode) {
            HttpURLConnection.HTTP_OK -> verbinding.inputStream.bufferedReader().use { it.readText() }
            HttpURLConnection.HTTP_NOT_FOUND -> null
            HTTP_TE_VEEL -> throw EpexFout(R.string.epex_te_veel)
            else -> throw EpexFout(R.string.epex_serverfout, code)
        }
    }

    private fun lees(json: JSONObject, dag: LocalDate): List<Kwartier> {
        val tijden = json.getJSONArray("unix_seconds")
        val prijzen = json.getJSONArray("price")
        if (tijden.length() != prijzen.length() || (tijden.length() > 0 && json.getString("unit") != EENHEID))
            throw EpexFout(R.string.epex_onverwacht)
        return (0 until tijden.length()).filter { !prijzen.isNull(it) }.map {
            Kwartier(Instant.ofEpochSecond(tijden.getLong(it)).atZone(ZONE), prijzen.getDouble(it) / 1000) // €/MWh -> €/kWh
        }.filter { it.tijd.toLocalDate() == dag }
    }
}
