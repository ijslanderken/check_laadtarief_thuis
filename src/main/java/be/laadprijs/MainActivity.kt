package be.laadprijs

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.content.res.ColorStateList
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.view.View
import android.view.ViewGroup
import android.widget.ArrayAdapter
import android.widget.EditText
import android.widget.RadioGroup
import android.widget.Spinner
import android.widget.Switch
import android.widget.TextView
import androidx.work.ExistingWorkPolicy
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZonedDateTime

val ZONE: ZoneId = ZoneId.of("Europe/Brussels")

class Point(val time: ZonedDateTime, val epex: Double, val price: Double)

class MainActivity : Activity() {
    private val prefs by lazy { instellingen(this) }
    private val chart by lazy { findViewById<Chart>(R.id.grafiek) }
    private val source by lazy { findViewById<TextView>(R.id.bron) }
    private var hint: TextView? = null
    private var offset = 0L

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        setContentView(R.layout.scherm)
        // Een tik op de al gekozen dag haalt de prijzen opnieuw op.
        findViewById<View>(R.id.vandaag).setOnClickListener { offset = 0; load() }
        findViewById<View>(R.id.morgen).setOnClickListener { offset = 1; load() }
        findViewById<View>(R.id.instellingen).setOnClickListener { settings() }
        if (b == null) openDag(intent)
        Melding.plan(this, ExistingWorkPolicy.KEEP)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        openDag(intent)
    }

    override fun onResume() { super.onResume(); toonHint(); load() }

    override fun onRequestPermissionsResult(code: Int, permissions: Array<out String>, results: IntArray) {
        super.onRequestPermissionsResult(code, permissions, results)
        toonHint()
    }

    /** Een tik op de melding opent de dag waarover ze gaat: morgen, of na middernacht vandaag. */
    private fun openDag(intent: Intent) {
        val dag = intent.getStringExtra(Melding.EXTRA_DAG) ?: return
        offset = if (LocalDate.parse(dag) > LocalDate.now(ZONE)) 1 else 0
    }

    private fun vraagToestemming() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && !Melding.isToegestaan(this))
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 0)
    }

    private fun toonHint() {
        hint?.visibility = if (Melding.isToegestaan(this)) View.GONE else View.VISIBLE
    }

    private fun load() {
        val day = LocalDate.now(ZONE).plusDays(offset)
        val wanted = offset
        findViewById<RadioGroup>(R.id.dagkeuze).check(if (offset == 0L) R.id.vandaag else R.id.morgen)
        chart.onSelect = {}
        chart.show(emptyList(), 0.0)
        toonBericht(getString(R.string.laden))
        source.text = getString(R.string.bron)
        Thread {
            try {
                val prijzen = Dagprijzen.haal(applicationContext, day)
                runOnUiThread {
                    if (wanted != offset) return@runOnUiThread
                    chart.onSelect = { toonWaarden(it, prijzen.creg) }
                    chart.show(prijzen.punten, prijzen.creg)
                    val bron = getString(prijzen.bron)
                    source.text = if (prijzen.volledig) bron else
                        getString(R.string.bron_onvolledig, bron, prijzen.punten.size, prijzen.verwacht)
                }
            } catch (f: PrijsFout) {
                runOnUiThread { if (wanted == offset) toonBericht(f.melding(this)) }
            }
        }.start()
    }

    private fun toonBericht(tekst: String) {
        findViewById<View>(R.id.waarden).visibility = View.INVISIBLE
        findViewById<TextView>(R.id.bericht).text = tekst
    }

    private fun toonWaarden(p: Point, creg: Double) {
        fun zet(id: Int, tekst: String) { findViewById<TextView>(id).text = tekst }
        zet(R.id.bericht, "")
        zet(R.id.datum, Opmaak.datum(p.time.toLocalDate()))
        zet(R.id.tijdvak, getString(R.string.tijdvak, Opmaak.tijd(p.time), Opmaak.tijd(p.time.plusMinutes(15))))
        zet(R.id.prijs, getString(R.string.per_kwh, Opmaak.getal(p.price, 4)))
        zet(R.id.creg, getString(R.string.per_kwh, Opmaak.getal(creg, 4)))
        zet(R.id.verschil, getString(R.string.per_kwh, Opmaak.getal(creg - p.price, 4, metTeken = true)))
        zet(R.id.epex, getString(R.string.per_mwh, Opmaak.getal(p.epex * 1000, 2)))
        val lager = creg > p.price
        findViewById<TextView>(R.id.oordeel).apply {
            text = getString(if (lager) R.string.lager_dan_creg else R.string.hoger_dan_creg)
            compoundDrawableTintList = ColorStateList.valueOf(getColor(if (lager) R.color.lager else R.color.hoger))
        }
        findViewById<View>(R.id.waarden).visibility = View.VISIBLE
    }

    private fun settings() {
        val scherm = layoutInflater.inflate(R.layout.instellingen, null)
        fun veld(houder: Int, sleutel: String, naam: Int, hulp: Int): Pair<String, EditText> {
            val lijst = scherm.findViewById<ViewGroup>(houder)
            val rij = layoutInflater.inflate(R.layout.veld, lijst, false)
            rij.findViewById<TextView>(R.id.naam).text = getString(naam)
            rij.findViewById<TextView>(R.id.hulp).text = getString(hulp)
            val invoer = rij.findViewById<EditText>(R.id.invoer)
            invoer.contentDescription = getString(naam)
            invoer.setText(prefs.getString(sleutel, ""))
            lijst.addView(rij)
            return sleutel to invoer
        }
        val fields = listOf(
            veld(R.id.formule, "a", R.string.veld_a, R.string.hulp_a),
            veld(R.id.formule, "b", R.string.veld_b, R.string.hulp_b),
            veld(R.id.formule, "c", R.string.veld_c, R.string.hulp_c),
            veld(R.id.formule, "d", R.string.veld_d, R.string.hulp_d),
            veld(R.id.formule, "e", R.string.veld_e, R.string.hulp_e),
            veld(R.id.creg_veld, "creg", R.string.veld_creg, R.string.hulp_creg))
        val region = scherm.findViewById<Spinner>(R.id.gewest).apply {
            adapter = ArrayAdapter(context, android.R.layout.simple_spinner_dropdown_item,
                resources.getStringArray(R.array.gewesten))
            setSelection(prefs.getInt("region", 0))
        }
        val melding = scherm.findViewById<Switch>(R.id.melding).apply {
            isChecked = Melding.isAan(context)
            setOnCheckedChangeListener { _, aan -> if (aan) vraagToestemming() }
        }
        hint = scherm.findViewById<TextView>(R.id.hint).apply {
            setOnClickListener {
                startActivity(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                    .putExtra(Settings.EXTRA_APP_PACKAGE, packageName))
            }
        }
        toonHint()
        scherm.findViewById<View>(R.id.test).setOnClickListener {
            if (Melding.isToegestaan(this)) Melding.test(this) else vraagToestemming()
        }
        AlertDialog.Builder(this).setTitle(R.string.instellingen)
            .setView(scherm)
            .setPositiveButton(R.string.bewaar) { _, _ ->
                prefs.edit().apply {
                    fields.forEach { putString(it.first, it.second.text.toString().trim()) }
                    putInt("region", region.selectedItemPosition)
                }.apply()
                Melding.zet(this, melding.isChecked)
                load()
            }.setNegativeButton(R.string.annuleer, null)
            .setOnDismissListener { hint = null }.show()
    }
}