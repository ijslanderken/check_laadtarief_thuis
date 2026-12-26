package be.laadprijs

import android.content.Context
import android.content.SharedPreferences
import java.time.LocalDate

/** Fout bij het bepalen van de prijzen, met een tekst voor de gebruiker. */
class PrijsFout(private val tekst: Int, private vararg val details: Any) : Exception() {
    fun melding(context: Context): String = context.getString(
        tekst, *details.map { if (it is LocalDate) Opmaak.datum(it) else it }.toTypedArray())
}

fun instellingen(context: Context): SharedPreferences = context.getSharedPreferences("s", Context.MODE_PRIVATE)

/** De prijzen van één dag volgens de eigen formule, met het CREG-tarief dat die dag geldt. */
class Dagprijzen(val punten: List<Point>, val creg: Double, val verwacht: Int, val bron: Int) {
    val volledig get() = punten.size == verwacht

    companion object {
        /** Gebruikt het netwerk: niet op de UI-thread aanroepen. */
        fun haal(context: Context, dag: LocalDate): Dagprijzen {
            val prefs = instellingen(context)
            fun getal(sleutel: String, standaard: Double) =
                prefs.getString(sleutel, "")!!.replace(',', '.').toDoubleOrNull() ?: standaard

            // De handmatige waarde uit Instellingen heeft altijd voorrang.
            val handmatig = getal("creg", Double.NaN)
            val creg = if (!handmatig.isNaN()) handmatig else
                Creg.tarief(context, dag, prefs.getInt("region", 0)) ?: throw PrijsFout(R.string.creg_onbekend, dag)

            val a = getal("a", 1.0); val b = getal("b", 0.0); val c = getal("c", 0.0)
            val d = getal("d", 1.06); val e = getal("e", 0.0)
            val kwartieren = Epex.haal(context, dag)
            val punten = kwartieren.lijst.map { Point(it.tijd, it.epex, (a * it.epex + b + c) * d + e) }
            return Dagprijzen(punten, creg, Epex.aantalKwartieren(dag), kwartieren.bron)
        }
    }
}
