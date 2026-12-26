package be.laadprijs

import java.time.LocalDate
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale

/** Nederlands-Belgische notatie van getallen, datums en tijden. */
object Opmaak {
    private val BELGIE = Locale.forLanguageTag("nl-BE")
    private val DATUM = DateTimeFormatter.ofPattern("EEE d MMM yyyy", BELGIE)
    private val TIJD = DateTimeFormatter.ofPattern("HH:mm", BELGIE)

    /** Bijvoorbeeld "za 26 dec 2026"; sommige Android-versies zetten een punt na de afkorting. */
    fun datum(dag: LocalDate) = dag.format(DATUM).replace(".", "")

    fun tijd(tijd: ZonedDateTime): String = tijd.format(TIJD)

    fun getal(waarde: Double, decimalen: Int, metTeken: Boolean = false) =
        "%${if (metTeken) "+" else ""}.${decimalen}f".format(BELGIE, waarde)
}
