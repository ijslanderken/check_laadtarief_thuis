package be.laadprijs

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Handler
import android.os.Looper
import android.widget.Toast
import androidx.work.Constraints
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.Worker
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import java.time.Duration
import java.time.LocalDate
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale

/** Melding wanneer de prijzen van morgen beschikbaar zijn. */
object Melding {
    const val EXTRA_DAG = "dag"
    const val TEST = "test"
    private const val KANAAL = "prijzen_morgen"
    private const val TAAK = "prijzen_morgen"
    private const val TAAK_TEST = "prijzen_test"
    private const val AAN = "melding"
    private const val GEMELD = "gemeld_voor"
    private const val ID = 1
    private const val ID_TEST = 2
    private val BELGIE = Locale.forLanguageTag("nl-BE")

    fun isAan(context: Context) = instellingen(context).getBoolean(AAN, true)

    fun isToegestaan(context: Context) = beheer(context).areNotificationsEnabled()

    fun zet(context: Context, aan: Boolean) {
        instellingen(context).edit().putBoolean(AAN, aan).apply()
        if (aan) plan(context, ExistingWorkPolicy.REPLACE)
        else WorkManager.getInstance(context).cancelUniqueWork(TAAK)
    }

    /** Plant de volgende controle. WorkManager bewaart de taak, ook na een herstart van de telefoon. */
    fun plan(context: Context, beleid: ExistingWorkPolicy, opnieuw: Boolean = false) {
        if (!isAan(context)) return
        val nu = ZonedDateTime.now(ZONE)
        val klaar = !isToegestaan(context) || isGemeld(context, nu.toLocalDate().plusDays(1))
        val taak = OneTimeWorkRequestBuilder<PrijzenWorker>()
            .setInitialDelay(Duration.between(nu, Tijdschema.volgende(nu, klaar, opnieuw)))
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
            .build()
        WorkManager.getInstance(context).enqueueUniqueWork(TAAK, beleid, taak)
    }

    fun test(context: Context) {
        val taak = OneTimeWorkRequestBuilder<PrijzenWorker>().setInputData(workDataOf(TEST to true)).build()
        WorkManager.getInstance(context).enqueueUniqueWork(TAAK_TEST, ExistingWorkPolicy.REPLACE, taak)
    }

    /** Meldt de prijzen van morgen, hoogstens één keer per dag. Gooit een PrijsFout als ze er nog niet zijn. */
    fun controleer(context: Context) {
        val nu = ZonedDateTime.now(ZONE)
        val morgen = nu.toLocalDate().plusDays(1)
        if (nu.toLocalTime() < Tijdschema.START || !isAan(context) || !isToegestaan(context) || isGemeld(context, morgen)) return
        toon(context, morgen, ID, R.string.melding_titel)
        instellingen(context).edit().putString(GEMELD, morgen.toString()).commit()
    }

    /** Toont een testmelding voor morgen, of voor vandaag zolang de prijzen van morgen er niet zijn. */
    fun controleerTest(context: Context) {
        val vandaag = LocalDate.now(ZONE)
        try {
            toon(context, vandaag.plusDays(1), ID_TEST, R.string.melding_titel_test_morgen)
        } catch (f: PrijsFout) {
            toon(context, vandaag, ID_TEST, R.string.melding_titel_test_vandaag)
        }
    }

    private fun toon(context: Context, dag: LocalDate, id: Int, titel: Int) {
        val prijzen = Dagprijzen.haal(context, dag)
        if (!prijzen.volledig) throw PrijsFout(R.string.epex_onvolledig, dag)
        val goedkoopst = prijzen.punten.minBy { it.price }
        val uren = prijzen.punten.count { prijzen.creg > it.price } / 4.0
        val uur = DateTimeFormatter.ofPattern("HH:mm")
        val tekst = context.getString(
            R.string.melding_tekst,
            goedkoopst.time.format(uur), goedkoopst.time.plusMinutes(15).format(uur),
            "%.4f".format(BELGIE, goedkoopst.price),
            "%.2f".format(BELGIE, uren).trimEnd('0').trimEnd(','))

        val open = Intent(context, MainActivity::class.java).putExtra(EXTRA_DAG, dag.toString())
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        // IMPORTANCE_LOW: wel zichtbaar, maar zonder geluid of trillen.
        beheer(context).createNotificationChannel(
            NotificationChannel(KANAAL, context.getString(R.string.melding_kanaal), NotificationManager.IMPORTANCE_LOW))
        beheer(context).notify(id, Notification.Builder(context, KANAAL)
            .setSmallIcon(R.drawable.ic_melding)
            .setContentTitle(context.getString(titel))
            .setContentText(tekst)
            .setStyle(Notification.BigTextStyle().bigText(tekst))
            .setContentIntent(PendingIntent.getActivity(
                context, id, open, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE))
            .setAutoCancel(true)
            .build())
    }

    private fun isGemeld(context: Context, dag: LocalDate) =
        instellingen(context).getString(GEMELD, "") == dag.toString()

    private fun beheer(context: Context) = context.getSystemService(NotificationManager::class.java)
}

class PrijzenWorker(context: Context, parameters: WorkerParameters) : Worker(context, parameters) {
    override fun doWork(): Result {
        if (inputData.getBoolean(Melding.TEST, false)) {
            try {
                Melding.controleerTest(applicationContext)
            } catch (f: PrijsFout) {
                val tekst = f.melding(applicationContext)
                Handler(Looper.getMainLooper()).post {
                    Toast.makeText(applicationContext, tekst, Toast.LENGTH_LONG).show()
                }
            }
        } else {
            // Ook bij een onverwachte fout moet de volgende controle gepland worden.
            val gelukt = runCatching { Melding.controleer(applicationContext) }.isSuccess
            Melding.plan(applicationContext, ExistingWorkPolicy.APPEND_OR_REPLACE, opnieuw = !gelukt)
        }
        return Result.success()
    }
}
