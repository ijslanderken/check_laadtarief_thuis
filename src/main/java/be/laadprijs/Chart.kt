package be.laadprijs

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Typeface
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.View
import java.time.ZonedDateTime
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.log10
import kotlin.math.pow

/** Prijslijn en CREG-lijn over een dag, met een selecteerbaar kwartier. */
class Chart(context: Context, attrs: AttributeSet) : View(context, attrs) {
    var onSelect: (Point) -> Unit = {}

    private var points = emptyList<Point>()
    private var creg = 0.0
    private var selected = 0

    private fun kleur(id: Int) = context.getColor(id)
    private fun maat(id: Int) = resources.getDimension(id)

    private val ruimte = maat(R.dimen.ruimte)
    private val markering = maat(R.dimen.grafiek_markering)
    private val eenheid = context.getString(R.string.eenheid_as)
    private val vlak = Paint() // zonder anti-aliasing, anders zijn er naden tussen de kwartieren zichtbaar
    private val stip = Paint(Paint.ANTI_ALIAS_FLAG)
    private val raster = Paint().apply {
        color = kleur(R.color.raster); strokeWidth = maat(R.dimen.grafiek_raster)
    }
    private val prijslijn = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = kleur(R.color.prijslijn); strokeWidth = maat(R.dimen.grafiek_prijslijn)
        style = Paint.Style.STROKE; strokeJoin = Paint.Join.ROUND
    }
    private val creglijn = Paint().apply {
        color = kleur(R.color.accent); strokeWidth = maat(R.dimen.grafiek_creglijn)
    }
    private val selectielijn = Paint().apply {
        color = kleur(R.color.tekst); strokeWidth = maat(R.dimen.grafiek_raster)
    }
    private val tekst = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = kleur(R.color.tekst_gedempt); textSize = maat(R.dimen.tekst_label)
        typeface = Typeface.SANS_SERIF; fontFeatureSettings = "tnum"
    }
    private val left = tekst.measureText("-0,00") + ruimte

    fun show(p: List<Point>, c: Double) {
        points = p; creg = c
        val now = ZonedDateTime.now(ZONE)
        selected = p.indexOfLast { !it.time.isAfter(now) }.coerceAtLeast(0)
        if (p.isNotEmpty()) onSelect(p[selected])
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        if (points.isEmpty()) return
        val min = minOf(0.0, points.minOf { it.price })
        val max = maxOf(creg, points.maxOf { it.price }) * 1.1
        val boven = tekst.textSize + ruimte
        val onder = height - tekst.textSize - ruimte
        val step = (width - left) / points.size
        fun x(i: Int) = left + i * step
        fun y(v: Double) = (onder - (v - min) / (max - min) * (onder - boven)).toFloat()

        points.forEachIndexed { i, p ->
            vlak.color = kleur(if (creg > p.price) R.color.vlak_lager else R.color.vlak_hoger)
            canvas.drawRect(x(i), boven, x(i + 1), onder, vlak)
        }

        tekst.textAlign = Paint.Align.LEFT
        canvas.drawText(eenheid, 0f, tekst.textSize, tekst)
        tekst.textAlign = Paint.Align.RIGHT
        val stap = rasterstap(max - min)
        for (k in ceil(min / stap).toInt()..floor(max / stap).toInt()) {
            val lijn = y(k * stap)
            canvas.drawLine(left, lijn, width.toFloat(), lijn, raster)
            // Laat het getal weg waar het de eenheid bovenaan zou raken.
            if (lijn > boven + tekst.textSize / 2)
                canvas.drawText(Opmaak.getal(k * stap, 2), left - ruimte, lijn + tekst.textSize / 3, tekst)
        }

        tekst.textAlign = Paint.Align.CENTER
        val half = tekst.measureText(Opmaak.tijd(points[0].time)) / 2
        // Elke 4 uur, of elke 6 uur als de tijden elkaar anders zouden raken.
        val uren = if (16 * step > 3 * half + ruimte / 2) 4 else 6
        points.forEachIndexed { i, p ->
            if (p.time.minute == 0 && p.time.hour % uren == 0) {
                canvas.drawText(Opmaak.tijd(p.time), x(i).coerceIn(left + half, width - half), height - tekst.descent(), tekst)
            }
        }

        val pad = Path()
        points.forEachIndexed { i, p ->
            if (i == 0) pad.moveTo(x(0), y(p.price)) else pad.lineTo(x(i), y(p.price))
            pad.lineTo(x(i + 1), y(p.price))
        }
        canvas.drawPath(pad, prijslijn)
        canvas.drawLine(left, y(creg), width.toFloat(), y(creg), creglijn)

        val sx = left + (selected + 0.5f) * step
        canvas.drawLine(sx, boven, sx, onder, selectielijn)
        stip.color = kleur(R.color.prijslijn)
        canvas.drawCircle(sx, y(points[selected].price), markering, stip)
        stip.color = kleur(R.color.accent)
        canvas.drawCircle(sx, y(creg), markering, stip)
    }

    /** Ronde afstand tussen de rasterlijnen (1, 2 of 5 maal een macht van tien), voor 3 tot 7 lijnen. */
    private fun rasterstap(bereik: Double): Double {
        val ruw = bereik / 5
        val macht = 10.0.pow(floor(log10(ruw)))
        return maxOf(0.01, macht * when { ruw / macht < 1.5 -> 1; ruw / macht < 3.5 -> 2; ruw / macht < 7.5 -> 5; else -> 10 })
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        if (points.isEmpty()) return false
        parent.requestDisallowInterceptTouchEvent(true)
        selected = ((e.x - left) / (width - left) * points.size).toInt().coerceIn(0, points.size - 1)
        onSelect(points[selected])
        invalidate()
        return true
    }
}
