package be.laadprijs

import android.Manifest
import android.app.*
import android.content.Context
import android.content.Intent
import android.graphics.*
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.util.TypedValue
import android.view.*
import android.widget.*
import androidx.work.ExistingWorkPolicy
import java.time.*
import java.time.format.DateTimeFormatter

val ZONE: ZoneId = ZoneId.of("Europe/Brussels")
val REGIONS = arrayOf("Vlaanderen", "Brussel", "Wallonië")

class Point(val time: ZonedDateTime, val epex: Double, val price: Double)

class MainActivity : Activity() {
    private val prefs by lazy { instellingen(this) }
    private lateinit var info: TextView
    private lateinit var chart: Chart
    private lateinit var source: TextView
    private var hint: TextView? = null
    private var offset = 0L

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        info = TextView(this).apply { textSize = 16f; minLines = 5 }
        chart = Chart(this) { info.text = it }
        source = TextView(this).apply {
            setTextSize(TypedValue.COMPLEX_UNIT_PX, resources.getDimension(R.dimen.tekst_label))
        }
        val bar = LinearLayout(this)
        fun button(t: String, action: () -> Unit) = bar.addView(
            Button(this).apply { text = t; setOnClickListener { action() } },
            LinearLayout.LayoutParams(0, -2, 1f))
        button("Vandaag") { offset = 0; load() }
        button("Morgen") { offset = 1; load() }
        button("Instellingen") { settings() }
        setContentView(LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(24, 24, 24, 24)
            addView(bar); addView(info)
            addView(chart, LinearLayout.LayoutParams(-1, 0, 1f))
            addView(source)
        })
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
        chart.show(emptyList(), 0.0)
        info.text = "Laden…"
        source.text = getString(R.string.bron)
        Thread {
            try {
                val prijzen = Dagprijzen.haal(applicationContext, day)
                runOnUiThread {
                    if (wanted != offset) return@runOnUiThread
                    chart.show(prijzen.punten, prijzen.creg)
                    if (!prijzen.volledig)
                        source.text = getString(R.string.bron_onvolledig, prijzen.punten.size, prijzen.verwacht)
                }
            } catch (f: PrijsFout) {
                runOnUiThread { if (wanted == offset) info.text = f.melding(this) }
            }
        }.start()
    }

    private fun settings() {
        val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(48, 16, 48, 16) }
        val fields = listOf(
            "a" to "A: factor (standaard 1)", "b" to "B: vaste variabele toeslag (€/kWh)",
            "c" to "C: overige kosten met BTW (€/kWh)", "d" to "D: BTW-vermenigvuldiger (1,06 = 6%)",
            "e" to "E: kosten zonder BTW (€/kWh)", "creg" to "CREG €/kWh (leeg = automatisch)"
        ).map { (key, label) ->
            box.addView(TextView(this).apply { text = label })
            key to EditText(this).apply { setText(prefs.getString(key, "")); box.addView(this) }
        }
        val region = Spinner(this).apply {
            adapter = ArrayAdapter(context, android.R.layout.simple_spinner_dropdown_item, REGIONS)
            setSelection(prefs.getInt("region", 0))
        }
        box.addView(region)
        val melding = Switch(this).apply {
            text = getString(R.string.melding_schakelaar)
            isChecked = Melding.isAan(context)
            setOnCheckedChangeListener { _, aan -> if (aan) vraagToestemming() }
        }
        box.addView(melding)
        hint = TextView(this).apply {
            text = getString(R.string.melding_hint)
            setOnClickListener {
                startActivity(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                    .putExtra(Settings.EXTRA_APP_PACKAGE, packageName))
            }
        }
        box.addView(hint)
        toonHint()
        box.addView(Button(this).apply {
            text = getString(R.string.melding_test)
            setOnClickListener { if (Melding.isToegestaan(context)) Melding.test(context) else vraagToestemming() }
        })
        AlertDialog.Builder(this).setTitle("Instellingen")
            .setView(ScrollView(this).apply { addView(box) })
            .setPositiveButton("Bewaar") { _, _ ->
                prefs.edit().apply {
                    fields.forEach { putString(it.first, it.second.text.toString().trim()) }
                    putInt("region", region.selectedItemPosition)
                }.apply()
                Melding.zet(this, melding.isChecked)
                load()
            }.setNegativeButton("Annuleer", null)
            .setOnDismissListener { hint = null }.show()
    }
}

class Chart(context: Context, val onSelect: (String) -> Unit) : View(context) {
    private var points = emptyList<Point>()
    private var creg = 0.0
    private var selected = 0
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val hm = DateTimeFormatter.ofPattern("HH:mm")
    private val left = 110f
    private val textColor = TextView(context).currentTextColor

    fun show(p: List<Point>, c: Double) {
        points = p; creg = c
        val now = ZonedDateTime.now(ZONE)
        selected = p.indexOfLast { !it.time.isAfter(now) }.coerceAtLeast(0)
        if (p.isNotEmpty()) report()
        invalidate()
    }

    private fun report() {
        val p = points[selected]
        onSelect("%s  %s–%s\nJouw prijs: %.4f €/kWh\nCREG: %.4f €/kWh\nEPEX: %.2f €/MWh\nVerschil (CREG − prijs): %+.4f".format(
            p.time.toLocalDate(), p.time.format(hm), p.time.plusMinutes(15).format(hm),
            p.price, creg, p.epex * 1000, creg - p.price))
    }

    override fun onDraw(canvas: Canvas) {
        if (points.isEmpty()) return
        val min = minOf(0.0, points.minOf { it.price })
        val max = maxOf(creg, points.maxOf { it.price }) * 1.1
        val h = height - 50f
        val step = (width - left) / points.size
        fun y(v: Double) = (h - (v - min) / (max - min) * h).toFloat()
        fun line(x1: Float, y1: Float, x2: Float, y2: Float, color: Int, w: Float) {
            paint.color = color; paint.strokeWidth = w; canvas.drawLine(x1, y1, x2, y2, paint)
        }
        paint.textSize = 28f
        points.forEachIndexed { i, p ->
            val x = left + i * step
            paint.color = if (creg > p.price) 0x5532B44A else 0x55E53935
            canvas.drawRect(x, 0f, x + step, h, paint)
            line(x, y(p.price), x + step, y(p.price), textColor, 5f)
            if (i > 0) line(x, y(points[i - 1].price), x, y(p.price), textColor, 5f)
            if (p.time.minute == 0 && p.time.hour % 4 == 0) {
                paint.color = textColor; canvas.drawText("${p.time.hour}u", x, height - 10f, paint)
            }
        }
        for (k in 0..4) {
            val v = min + (max - min) * k / 4
            paint.color = textColor
            canvas.drawText("%.2f".format(v), 0f, y(v).coerceAtLeast(28f), paint)
        }
        line(left, y(creg), width.toFloat(), y(creg), 0xFF1E88E5.toInt(), 6f)
        val sx = left + (selected + 0.5f) * step
        line(sx, 0f, sx, h, textColor, 2f)
        canvas.drawCircle(sx, y(points[selected].price), 10f, paint.apply { color = textColor })
        canvas.drawCircle(sx, y(creg), 10f, paint.apply { color = 0xFF1E88E5.toInt() })
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        if (points.isEmpty()) return false
        parent.requestDisallowInterceptTouchEvent(true)
        selected = ((e.x - left) / (width - left) * points.size).toInt().coerceIn(0, points.size - 1)
        report(); invalidate()
        return true
    }
}
