package com.webneneh.app

import android.annotation.SuppressLint
import android.content.Context
import android.content.res.Configuration
import android.graphics.Canvas
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PointF
import android.graphics.RectF
import android.graphics.Typeface
import android.util.AttributeSet
import android.view.GestureDetector
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import android.view.View
import java.text.NumberFormat
import kotlin.math.cos
import kotlin.math.hypot

/** A map of Lebanon drawn by the app itself, so it works offline. Pins that would overlap are shown as one. */
class PinMap(c: Context, a: AttributeSet?) : View(c, a) {
    private class Pin(val x: Float, val y: Float, val stories: LinkedHashSet<Story>)

    var onPin: (List<Story>) -> Unit = {}
    private var stories: List<Story> = emptyList()
    private var near: Near? = null
    private var pins: List<Pin> = emptyList()

    private val dp = resources.displayMetrics.density
    private val sp = resources.displayMetrics.scaledDensity
    private val dark = resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES

    // What is in the middle of the view, and pixels per degree of latitude.
    private var midLat = MID_LAT
    private var midLon = MID_LON
    private var scale = 0f
    private var fitted = 0f
    private val squeeze = cos(Math.toRadians(MID_LAT)).toFloat()

    private val land = Path()
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeJoin = Paint.Join.ROUND }
    private val town = Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize = 12.5f * sp; color = c.getColor(R.color.ink_soft); textAlign = Paint.Align.CENTER }
    private val count = Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize = 12f * sp; typeface = Typeface.create("sans-serif-medium", Typeface.BOLD); textAlign = Paint.Align.CENTER }

    fun show(list: List<Story>, near: Near?) {
        stories = list
        this.near = near
        contentDescription = resources.getQuantityString(R.plurals.map_stories, list.size, list.size)
        arrange()
        invalidate()
    }

    fun lookAt(lat: Double, lon: Double, zoom: Float) {
        midLat = lat; midLon = lon
        scale = fitted * zoom
        moved()
    }

    fun whole() = lookAt(MID_LAT, MID_LON, 1f)

    fun zoomBy(f: Float) { scale = (scale * f).coerceIn(fitted, fitted * MAX_ZOOM); moved() }

    private fun x(lon: Double) = width / 2f + ((lon - midLon) * squeeze * scale).toFloat()
    private fun y(lat: Double) = height / 2f - ((lat - midLat) * scale).toFloat()

    override fun onSizeChanged(w: Int, h: Int, oldW: Int, oldH: Int) {
        val zoom = if (fitted > 0) scale / fitted else 1f
        fitted = minOf(h * 0.92f / HEIGHT, w * 0.92f / (WIDTH * squeeze))
        scale = fitted * zoom
        moved()
    }

    private fun moved() {
        // Never lose the country off the edge.
        midLat = midLat.coerceIn(33.05, 34.70)
        midLon = midLon.coerceIn(35.10, 36.62)
        land.reset()
        Outline.POINTS.forEachIndexed { i, (lon, lat) -> if (i == 0) land.moveTo(x(lon), y(lat)) else land.lineTo(x(lon), y(lat)) }
        land.close()
        arrange()
        invalidate()
    }

    private fun arrange() {
        if (scale == 0f) return
        val out = ArrayList<Pin>()
        for (s in stories) for (spot in s.spots) {
            val px = x(spot.lon)
            val py = y(spot.lat)
            val home = out.firstOrNull { hypot(it.x - px, it.y - py) < 34 * dp }
            if (home != null) home.stories += s else out += Pin(px, py, linkedSetOf(s))
        }
        pins = out
    }

    override fun onDraw(c: Canvas) {
        if (!dark) { fill.color = context.getColor(R.color.card); c.drawPath(land, fill) }
        line.color = context.getColor(R.color.accent)
        line.strokeWidth = 1.6f * dp
        c.drawPath(land, line)

        near?.let { n ->
            val px = x(n.lon)
            val py = y(n.lat)
            line.color = context.getColor(R.color.ink_soft)
            line.strokeWidth = 1.2f * dp
            line.pathEffect = DashPathEffect(floatArrayOf(6 * dp, 5 * dp), 0f)
            c.drawCircle(px, py, n.km / 111.2f * scale, line)
            line.pathEffect = null
            fill.color = context.getColor(R.color.ink)
            c.drawCircle(px, py, 5 * dp, fill)
        }

        val taken = ArrayList<RectF>()
        for (city in City.entries) {
            val px = x(city.lon)
            val py = y(city.lat)
            val name = resources.getString(city.label)
            if (pins.none { hypot(it.x - px, it.y - py) < 26 * dp }) { fill.color = town.color; c.drawCircle(px, py, 2.5f * dp, fill) }
            val w = town.measureText(name) / 2 + 3 * dp
            // Below, above, right or left of the town: whichever is clear of pins and other names.
            val spots = listOf(18f, -10f, 32f, -24f).map { px to py + it * dp } +
                listOf(8f, 24f).flatMap { d -> listOf(px + w + d * dp to py + 4 * dp, px - w - d * dp to py + 4 * dp) }
            val box = spots.map { (x, y) -> RectF(x - w, y - 12 * dp, x + w, y + 4 * dp) }.firstOrNull { b ->
                b.left >= 0 && b.right <= width && taken.none { RectF.intersects(it, b) } && pins.none { hypot(it.x - it.x.coerceIn(b.left, b.right), it.y - it.y.coerceIn(b.top, b.bottom)) < 19 * dp }
            } ?: continue
            taken += box
            c.drawText(name, box.centerX(), box.bottom - 4 * dp, town)
        }

        // Newest last, so that it ends up on top.
        for (p in pins.asReversed()) draw(c, p)
    }

    private fun draw(c: Canvas, p: Pin) {
        val topic = p.stories.first().topics.firstOrNull { it in ON_MAP } ?: return
        val color = context.getColor(topic.color)
        val r = 17 * dp
        fill.color = if (dark) context.getColor(R.color.page) else color
        c.drawCircle(p.x, p.y, r, fill)
        line.color = if (dark) color else context.getColor(R.color.card)
        line.strokeWidth = 2 * dp
        c.drawCircle(p.x, p.y, r, line)
        val half = (10 * dp).toInt()
        context.getDrawable(topic.icon)?.mutate()?.apply {
            setTint(if (dark) color else context.getColor(R.color.on_accent))
            setBounds(p.x.toInt() - half, p.y.toInt() - half, p.x.toInt() + half, p.y.toInt() + half)
            draw(c)
        }
        if (p.stories.size > 1) {
            val bx = p.x + 14 * dp
            val by = p.y - 14 * dp
            fill.color = context.getColor(R.color.ink)
            c.drawCircle(bx, by, 9.5f * dp, fill)
            count.color = context.getColor(R.color.page)
            c.drawText(NumberFormat.getIntegerInstance().format(p.stories.size), bx, by + count.textSize * 0.36f, count)
        }
    }

    private val pinch = ScaleGestureDetector(c, object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
        override fun onScale(d: ScaleGestureDetector): Boolean { zoomBy(d.scaleFactor); return true }
    })
    private val touch = GestureDetector(c, object : GestureDetector.SimpleOnGestureListener() {
        override fun onDown(e: MotionEvent) = true
        override fun onScroll(a: MotionEvent?, b: MotionEvent, dx: Float, dy: Float): Boolean {
            midLon += dx / (squeeze * scale)
            midLat -= dy / scale
            moved()
            return true
        }
        override fun onDoubleTap(e: MotionEvent): Boolean {
            val at = PointF(e.x - width / 2f, e.y - height / 2f)
            midLon += at.x / (squeeze * scale) / 2
            midLat -= at.y / scale / 2
            zoomBy(2f)
            return true
        }
        override fun onSingleTapConfirmed(e: MotionEvent): Boolean {
            val p = pins.minByOrNull { hypot(it.x - e.x, it.y - e.y) } ?: return false
            if (hypot(p.x - e.x, p.y - e.y) > 28 * dp) return false
            onPin(p.stories.toList())
            return true
        }
    })

    @SuppressLint("ClickableViewAccessibility") // Every story on the map is also a card in the Live list.
    override fun onTouchEvent(e: MotionEvent): Boolean {
        pinch.onTouchEvent(e)
        if (!pinch.isInProgress) touch.onTouchEvent(e)
        return true
    }

    companion object {
        /** Things that happen at a place. Politics would only pile up on Beirut. */
        val ON_MAP = setOf(Topic.ACCIDENT, Topic.CLOSURE, Topic.TRAFFIC, Topic.SECURITY, Topic.WEATHER)
        const val MAP_HOURS = 24
        private const val MID_LAT = 33.872
        private const val MID_LON = 35.851
        private const val HEIGHT = 1.632f
        private const val WIDTH = 1.505f
        private const val MAX_ZOOM = 14f
    }
}
