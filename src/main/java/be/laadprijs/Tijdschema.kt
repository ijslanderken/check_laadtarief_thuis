package be.laadprijs

import java.time.LocalTime
import java.time.ZonedDateTime

/** Bepaalt wanneer de app kijkt of de prijzen van morgen er zijn (tijden in Europe/Brussels). */
object Tijdschema {
    val START: LocalTime = LocalTime.of(12, 45)
    private val EINDE = LocalTime.of(18, 0)
    private const val OPNIEUW_MINUTEN = 15L

    /**
     * @param klaar er is vandaag niets meer te doen
     * @param opnieuw er is net een poging mislukt
     */
    fun volgende(nu: ZonedDateTime, klaar: Boolean, opnieuw: Boolean): ZonedDateTime {
        val vandaag = nu.toLocalDate()
        val start = vandaag.atTime(START).atZone(nu.zone)
        if (nu < start) return start
        val poging = if (opnieuw) nu.plusMinutes(OPNIEUW_MINUTEN) else nu
        if (!klaar && poging <= vandaag.atTime(EINDE).atZone(nu.zone)) return poging
        return vandaag.plusDays(1).atTime(START).atZone(nu.zone)
    }
}
