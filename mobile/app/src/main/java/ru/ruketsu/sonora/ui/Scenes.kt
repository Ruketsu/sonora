package ru.ruketsu.sonora.ui

import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.RadialGradient
import android.graphics.Shader
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.unit.Constraints
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Сцены тем — те же, что на ПК (desktop/src/scenes.ts), меняем вместе.
 * Размеры в dp; t — время, a — 0…1: насколько «играет» музыка; c — краски из shared/themes.json.
 */
abstract class Scene {
    abstract fun draw(g: Canvas, w: Float, h: Float, t: Float, a: Float, c: IntArray)
    /** Где стоит питомец: середина по x и уровень ног. */
    abstract fun pet(w: Float, h: Float, t: Float, a: Float): Pair<Float, Float>

    protected val p = Paint(Paint.ANTI_ALIAS_FLAG)
    protected val path = Path()

    protected fun fill(g: Canvas, c: Int, x: Float, y: Float, w: Float, h: Float) {
        p.style = Paint.Style.FILL; p.color = c
        g.drawRect(x, y, x + w, y + h, p)
    }
    protected fun disc(g: Canvas, c: Int, x: Float, y: Float, r: Float) {
        p.style = Paint.Style.FILL; p.color = c
        g.drawCircle(x, y, max(0f, r), p)
    }
    protected fun stroke(c: Int, width: Float) { p.style = Paint.Style.STROKE; p.color = c; p.strokeWidth = width }
    /** Солнце или луна: на высокой сцене — в углу, чтобы не заходить на текст. */
    protected fun sun(g: Canvas, c: Int, w: Float, h: Float) =
        if (w < h * 1.9f) disc(g, c, w * 0.88f, h * 0.25f, min(w * 0.085f, h * 0.07f)) else disc(g, c, w * 0.88f, h * 0.29f, h * 0.11f)
    protected inline fun hill(g: Canvas, w: Float, h: Float, c: Int, f: (Float) -> Float) {
        path.rewind(); path.moveTo(0f, h)
        var x = 0f
        while (x <= w + 5) { path.lineTo(x, f(x)); x += 5f }
        path.lineTo(w, h); path.close()
        p.style = Paint.Style.FILL; p.color = c
        g.drawPath(path, p)
    }
}

private fun rnd(n: Float): Float { val x = sin(n * 127.1 + 3.7) * 43758.5453; return (x - floor(x)).toFloat() }
private fun rnd(n: Int) = rnd(n.toFloat())
private fun alpha(c: Int, a: Int) = (c and 0xFFFFFF) or (a shl 24)
private const val WHITE = -1
/** Звёзды не попадают за название и кнопку посередине. */
private fun clear(x: Float, y: Float) = abs(x - 0.5f) > 0.34f || y > 0.5f

private object NoScene : Scene() {
    override fun draw(g: Canvas, w: Float, h: Float, t: Float, a: Float, c: IntArray) {}
    override fun pet(w: Float, h: Float, t: Float, a: Float) = w * 0.8f to h * 0.92f
}

/** Волны «Простой» для превью: на самой главной их рисует Horizon. */
private object WavesScene : Scene() {
    override fun draw(g: Canvas, w: Float, h: Float, t: Float, a: Float, c: IntArray) {
        intArrayOf(115, 166, 230).forEachIndexed { i, o ->
            hill(g, w, h, alpha(c[0], o)) { x -> h * (0.62f + i * 0.12f) + sin(x / w * (5 + i) + t * 0.7f + i * 2) * h * 0.05f * (0.7f + 0.3f * a) }
        }
    }
    override fun pet(w: Float, h: Float, t: Float, a: Float) = w * 0.8f to h * 0.7f
}

private object Ukiyo : Scene() {
    private fun r(w: Float, h: Float) = max(20f, min(w / 11, h / 11))
    private fun y(h: Float, R: Float, r: Int, i: Int, t: Float, a: Float) = h * 0.7f + r * R * 0.62f + sin(i * 0.55f + t * 1.3f + r * 0.8f) * R * 0.42f * a
    private val rings = arrayOf(1 to 1.02f, 2 to 0.86f, 3 to 0.8f, 2 to 0.5f, 4 to 0.44f)
    override fun draw(g: Canvas, w: Float, h: Float, t: Float, a: Float, c: IntArray) {
        sun(g, c[0], w, h)
        val R = r(w, h)
        var r = 0
        while (h * 0.7f + r * R * 0.62f - R < h) {
            var i = -1
            while (i < w / R / 2 + 2) {
                val x = i * R * 2 + if (r % 2 == 1) R else 0f
                val yy = y(h, R, r, i, t, a) + R * 0.5f
                for ((k, z) in rings) disc(g, c[k], x, yy, R * z)
                i++
            }
            r++
        }
    }
    override fun pet(w: Float, h: Float, t: Float, a: Float): Pair<Float, Float> {
        val R = r(w, h)
        val i = (w * 0.8f / (2 * R)).roundToInt()
        return i * 2 * R to y(h, R, 0, i, t, a) - R * 0.48f
    }
}

private object Paper : Scene() {
    private fun y(i: Int, x: Float, w: Float, h: Float, t: Float, a: Float) =
        h * (0.6f + i * 0.082f) + sin(x / w * (5 + i * 1.7f) + i * 2 + t * 0.35f * (if (i % 2 == 1) 1 else -1)) * h * 0.045f + sin(x / w * 13 + i) * h * 0.012f + sin(t * 2.4f + i * 0.9f) * h * 0.012f * a
    override fun draw(g: Canvas, w: Float, h: Float, t: Float, a: Float, c: IntArray) {
        sun(g, c[0], w, h)
        for (i in 0 until 5) {
            // Мягкая тень слоя: несколько прозрачных копий чуть выше края.
            for (j in 5 downTo 1) hill(g, w, h, alpha(c[1], 16)) { x -> y(i, x, w, h, t, a) - j * 2.4f }
            hill(g, w, h, c[2 + i]) { x -> y(i, x, w, h, t, a) }
        }
    }
    override fun pet(w: Float, h: Float, t: Float, a: Float) = w * 0.8f to y(2, w * 0.8f, w, h, t, a) + 2
}

private object Cassette : Scene() {
    private class B(val x: Float, val y: Float, val w: Float, val h: Float)
    private fun box(w: Float, h: Float): B { val W = min(w * 0.84f, h * 0.76f); val H = W * 0.56f; return B(w / 2 - W / 2, h - H - h * 0.05f, W, H) }
    private fun rr(g: Canvas, c: Int, x: Float, y: Float, w: Float, h: Float, r: Float) { p.style = Paint.Style.FILL; p.color = c; g.drawRoundRect(x, y, x + w, y + h, r, r, p) }
    override fun draw(g: Canvas, w: Float, h: Float, t: Float, a: Float, c: IntArray) {
        val b = box(w, h); val W = b.w; val H = b.h; val x = b.x; val y = b.y
        for (i in 0 until 3) fill(g, c[i], 0f, y + H * (0.36f + i * 0.13f), w, H * 0.13f + 0.5f)
        rr(g, c[3], x, y, W, H, W * 0.035f)
        rr(g, c[4], x + W * 0.06f, y + H * 0.1f, W * 0.88f, H * 0.66f, W * 0.02f)
        fill(g, c[0], x + W * 0.06f, y + H * 0.22f, W * 0.88f, H * 0.09f)
        rr(g, c[3], x + W * 0.2f, y + H * 0.38f, W * 0.6f, H * 0.28f, H * 0.14f)
        rr(g, c[5], x + W * 0.24f, y + H * 0.86f, W * 0.52f, H * 0.14f, 3f)
        for (n in 0..1) {
            val X = x + W * (if (n == 0) 0.31f else 0.69f); val Y = y + H * 0.52f; val r = H * 0.12f
            disc(g, c[5], X, Y, r * (1.05f * (if (n == 0) 1f else 0.7f) + 0.12f))
            disc(g, c[4], X, Y, r * 0.72f)
            stroke(c[3], max(1.5f, r * 0.16f))
            for (k in 0 until 6) {
                val q = k * PI.toFloat() / 3 + t * 1.8f
                g.drawLine(X + cos(q) * r * 0.36f, Y + sin(q) * r * 0.36f, X + cos(q) * r * 0.7f, Y + sin(q) * r * 0.7f, p)
            }
        }
    }
    override fun pet(w: Float, h: Float, t: Float, a: Float): Pair<Float, Float> {
        val b = box(w, h)
        return if (b.x > 100) b.x + b.w + min(90f, b.x * 0.5f) to b.y + b.h else b.x + b.w * 0.84f to b.y + 1
    }
}

private object Manga : Scene() {
    private fun y(i: Int, x: Float, w: Float, h: Float, t: Float, a: Float) =
        h * (0.7f + i * 0.12f) - abs(sin(x / w * (7 + i * 2) + t * 0.5f + i)) * h * 0.09f * (1 + 0.55f * a * sin(t * 4 + i))
    private var dots = FloatArray(0)
    override fun draw(g: Canvas, w: Float, h: Float, t: Float, a: Float, c: IntArray) {
        val X = w / 2; val Y = h * 0.3f; val r = max(w * 0.46f, h * 0.4f); val L = max(w, h) * 1.2f
        path.rewind()
        for (i in 0 until 64) {
            val q = i / 64f * PI.toFloat() * 2 + rnd(i) * 0.06f
            val d = 0.004f + rnd(i + 5) * 0.011f
            val z = r * (0.84f + rnd(i + if (a > 0.1f) floor(t * 5).toInt() * 3 else 0) * 0.2f)
            path.moveTo(X + cos(q) * z, Y + sin(q) * z)
            path.lineTo(X + cos(q - d) * L, Y + sin(q - d) * L)
            path.lineTo(X + cos(q + d) * L, Y + sin(q + d) * L)
            path.close()
        }
        p.style = Paint.Style.FILL; p.color = c[0]
        g.drawPath(path, p)
        fun layer(i: Int, k: Int) {
            hill(g, w, h, k) { x -> y(i, x, w, h, t, a) }
            path.rewind()
            var x = 0f
            while (x <= w + 5) { val yy = y(i, x, w, h, t, a); if (x == 0f) path.moveTo(x, yy) else path.lineTo(x, yy); x += 5f }
            stroke(c[0], 2.5f)
            g.drawPath(path, p)
        }
        layer(0, c[1])
        // Растр: точки крупнее к низу, рисуются целым рядом.
        var n = 0
        var yy = h * 0.6f
        val need = (w / 8 + 2).toInt() * 2
        if (dots.size < need) dots = FloatArray(need)
        while (yy < h * 0.86f) {
            var k = 0
            var x = (n % 2) * 4f
            while (x < w) { if (yy > y(0, x, w, h, t, a) + 6) { dots[k++] = x; dots[k++] = yy }; x += 8f }
            p.color = c[0]; p.strokeWidth = 2 * min(3f, (yy - h * 0.57f) / h * 10); p.strokeCap = Paint.Cap.ROUND
            g.drawPoints(dots, 0, k, p)
            p.strokeCap = Paint.Cap.BUTT
            yy += 8f; n++
        }
        layer(1, c[2])
        layer(2, c[3])
    }
    override fun pet(w: Float, h: Float, t: Float, a: Float) = w * 0.8f to y(1, w * 0.8f, w, h, t, a) + 1
}

private object Water : Scene() {
    private val L = arrayOf(floatArrayOf(0.62f, 0.1f, 6f), floatArrayOf(0.71f, 0.085f, 8f), floatArrayOf(0.8f, 0.05f, 5f), floatArrayOf(0.89f, 0.03f, 9f))
    private fun y(i: Int, j: Int, x: Float, w: Float, h: Float, t: Float, a: Float): Float {
        val (yy, m, k) = L[i]
        return h * yy + j * h * 0.007f * sin(x / w * 30 + j * 2 + i) - abs(sin(x / w * k * 0.6f + i * 1.7f)) * h * m + sin(x / w * k * 2.3f + j) * h * 0.012f + sin(t * 1.4f + x / w * 4 + i) * h * 0.013f * a
    }
    override fun draw(g: Canvas, w: Float, h: Float, t: Float, a: Float, c: IntArray) {
        fun blot(k: Int, x: Float, y: Float, r: Float) {
            p.style = Paint.Style.FILL; p.color = WHITE
            p.shader = RadialGradient(x, y, r, intArrayOf(alpha(k, 0x66), alpha(k, 0x44), alpha(k, 0)), floatArrayOf(0f, 0.75f, 1f), Shader.TileMode.CLAMP)
            g.drawCircle(x, y, r, p)
            p.shader = null
        }
        val m = min(h, w * 1.1f)
        blot(c[0], w * 0.84f, h * 0.45f, m * 0.24f)
        blot(c[1], w * 0.72f, h * 0.52f, m * 0.2f)
        blot(c[2], w * 0.12f, h * 0.3f, m * 0.3f)
        for (i in 0 until 4) for (j in 0 until 4) hill(g, w, h, alpha(c[3 + i], 0x48)) { x -> y(i, j, x, w, h, t, a) }
        stroke(c[7], 1.4f)
        val tall = w < h * 1.9f
        for (i in 0 until 5) {
            val x = (w * (0.05f + i * 0.05f) + t * 7) % w
            val yy = h * ((if (tall) 0.565f else 0.5f) - rnd(i) * (if (tall) 0.03f else 0.09f))
            val f = 3 + sin(t * 6 + i) * 2 * a
            path.rewind(); path.moveTo(x - 7, yy - f); path.quadTo(x - 3, yy - f, x, yy); path.quadTo(x + 3, yy - f, x + 7, yy - f)
            g.drawPath(path, p)
        }
    }
    override fun pet(w: Float, h: Float, t: Float, a: Float) = w * 0.8f to y(3, 0, w * 0.8f, w, h, t, a) + 3
}

private object Aurora : Scene() {
    private class Band(val c: Int, val f: Float, val y0: Float) {
        // Один градиент на ленту, под каждый столбик он растягивается матрицей — не создаём сотни за кадр.
        val sh = LinearGradient(0f, 0f, 0f, 1f, intArrayOf(alpha(c, 0), alpha(c, 77), alpha(c, 0)), floatArrayOf(0f, 0.8f, 1f), Shader.TileMode.CLAMP)
    }
    private val bands = arrayOf(Band(0x5FF0B0, 0f, 0.6f), Band(0x46BEE6, 2.1f, 0.54f), Band(0x9664F0, 4.2f, 0.5f))
    private val add = PorterDuffXfermode(PorterDuff.Mode.ADD)
    private val mx = Matrix()
    override fun draw(g: Canvas, w: Float, h: Float, t: Float, a: Float, c: IntArray) {
        for (i in 0 until 60) { val y = rnd(i + 70) * 0.7f; if (clear(rnd(i), y)) fill(g, if (rnd(i + 3) > 0.5f) 0x99FFFFFF.toInt() else 0x44FFFFFF, rnd(i) * w, y * h, 1.3f, 1.3f) }
        val s = max(4f, w / 110)
        for (b in bands) {
            var x = 0f
            while (x < w) {
                // На высоком экране сияние ниже: над ним название и кнопка.
                val y = h * (b.y0 + if (h > w) 0.1f else 0f) + sin(x / w * 5 + b.f + t * 0.5f) * h * 0.07f + sin(x / w * 11 + t * 0.3f + b.f) * h * 0.03f
                val H = h * (0.2f + 0.09f * sin(x / w * 9 + b.f * 2 + t * 0.8f)) * (0.75f + 0.5f * a * abs(sin(t * 1.8f + x / w * 7)))
                mx.setScale(1f, H + h * 0.05f); mx.postTranslate(0f, y - H)
                b.sh.setLocalMatrix(mx)
                p.style = Paint.Style.FILL; p.color = WHITE; p.shader = b.sh; p.xfermode = add
                g.drawRect(x, y - H, x + s, y + h * 0.05f, p)
                x += s
            }
        }
        p.shader = null; p.xfermode = null
        hill(g, w, h, c[0]) { x -> h * 0.83f + sin(x / w * 6) * h * 0.03f }
        val d = max(9f, h / 48)
        val z = d / 11
        path.rewind()
        var i = 0
        while (i < w / d) {
            val x = i * d + rnd(i) * 8
            val H = h * (0.06f + rnd(i + 20) * 0.1f)
            val y = h * 0.96f
            for (k in 0 until 3) {
                path.moveTo(x, y - H + k * H * 0.22f)
                path.lineTo(x - (5 + k * 2.6f) * z, y - H * 0.5f + k * H * 0.25f)
                path.lineTo(x + (5 + k * 2.6f) * z, y - H * 0.5f + k * H * 0.25f)
                path.close()
            }
            i++
        }
        p.color = c[1]
        g.drawPath(path, p)
        fill(g, c[1], 0f, h * 0.95f, w, h)
    }
    override fun pet(w: Float, h: Float, t: Float, a: Float) = w * 0.8f to h * 0.98f
}

private object Pixel : Scene() {
    private fun px(w: Float, h: Float) = max(4, max(w / 150, h / 110).roundToInt()).toFloat()
    private val L = arrayOf(floatArrayOf(0.66f, 9f, 0.1f), floatArrayOf(0.78f, 6f, 0.06f), floatArrayOf(0.89f, 11f, 0.04f))
    private fun y(i: Int, x: Float, w: Float, h: Float, t: Float, a: Float): Float {
        val q = px(w, h)
        val (yy, k, m) = L[i]
        return floor((h * yy + sin(x / w * k + i * 2 + floor(t * 4) * 0.08f * (i + 1)) * h * m) / q) * q
    }
    private val moon = arrayOf(intArrayOf(2, 0, 4, 8), intArrayOf(1, 1, 6, 6), intArrayOf(0, 2, 8, 4))
    override fun draw(g: Canvas, w: Float, h: Float, t: Float, a: Float, c: IntArray) {
        val u = px(w, h)
        fun q(v: Float) = floor(v / u) * u
        p.isAntiAlias = false
        for (i in 0 until 40) { val y = rnd(i + 50) * 0.55f; if (rnd(i + floor(t * 1.5f)) > 0.25f && clear(rnd(i), y)) fill(g, c[1], q(rnd(i) * w), q(y * h), u * 0.6f, u * 0.6f) }
        val tall = w < h * 1.9f
        val mx = q(if (tall) w - u * 11 else w * 0.82f)
        val my = q(h * if (tall) 0.21f else 0.32f)
        for ((x, y, A, B) in moon) fill(g, c[0], mx + x * u, my + y * u, A * u, B * u)
        for (i in 0 until 3) {
            var x = 0f
            while (x < w) {
                val yy = y(i, x, w, h, t, a)
                fill(g, c[2 + i], x, yy, u * 2, h - yy)
                fill(g, c[5 + i], x, yy, u * 2, u)
                x += u * 2
            }
        }
        for (i in 0 until if (tall) 4 else 5) {
            val x = q(w * 0.05f + i * u * 5)
            val y = q(h * (if (tall) 0.585f else 0.6f) - abs(sin(t * 3 + i * 0.7f)) * h * 0.04f * a)
            fill(g, c[8], x, y, u * 2, u * 3)
            fill(g, c[9], x, y, u, u * 2)
        }
        p.isAntiAlias = true
    }
    override fun pet(w: Float, h: Float, t: Float, a: Float): Pair<Float, Float> { val s = px(w, h) * 2; return w * 0.8f to y(1, floor(w * 0.8f / s) * s, w, h, t, a) + 1 }
}

private object Vinyl : Scene() {
    private fun box(w: Float, h: Float) = if (w < h * 1.5f) min(w * 0.6f, h * 0.4f) to h * 0.98f else h * 0.58f to h * 1.1f
    override fun draw(g: Canvas, w: Float, h: Float, t: Float, a: Float, c: IntArray) {
        p.style = Paint.Style.FILL; p.color = WHITE
        p.shader = RadialGradient(w * 0.85f, 0f, h * 1.1f, alpha(c[0], 0x88), alpha(c[0], 0), Shader.TileMode.CLAMP)
        g.drawRect(0f, 0f, w, h, p)
        p.shader = null
        val (R, Y) = box(w, h)
        val X = w / 2
        disc(g, 0x88000000.toInt(), X + 5, Y + 3, R * 1.03f)
        disc(g, c[1], X, Y, R)
        for (i in 0 until 22) { stroke(if (i % 5 != 0) c[2] else c[3], 1f); g.drawCircle(X, Y, R * (0.38f + i * 0.027f), p) }
        p.style = Paint.Style.FILL; p.color = alpha(c[5], 0x12)
        for (k in 0 until 4) {
            val q = Math.toDegrees(k * PI / 2 + 0.5 + sin(t * 0.6f) * 0.05 - 0.16).toFloat()
            g.drawArc(X - R * 0.98f, Y - R * 0.98f, X + R * 0.98f, Y + R * 0.98f, q, 18.3f, true, p)
        }
        disc(g, c[4], X, Y, R * 0.34f)
        stroke(c[5], max(1.5f, R * 0.012f))
        val s = R * 0.26f
        for (k in 0 until 5) g.drawArc(X - s, Y - s, X + s, Y + s, Math.toDegrees((k * 1.257 + t * 1.7) % (2 * PI)).toFloat(), 40f, false, p)
        val hx = min(w - 22, X + R * 0.98f); val hy = Y - R * 0.98f
        val ex = X + cos(-0.95f) * R * 0.72f; val ey = Y + sin(-0.95f) * R * 0.72f
        stroke(c[6], max(2f, R * 0.013f))
        path.rewind(); path.moveTo(hx, hy); path.lineTo(ex + R * 0.05f, ey - R * 0.04f); path.lineTo(ex, ey + sin(t * 8) * 0.8f * a)
        g.drawPath(path, p)
        disc(g, c[7], hx, hy, R * 0.045f)
        disc(g, c[6], hx, hy, R * 0.02f)
    }
    override fun pet(w: Float, h: Float, t: Float, a: Float): Pair<Float, Float> {
        val (R, Y) = box(w, h)
        if (w / 2 - R > 100) return w / 2 + R + min(90f, (w / 2 - R) * 0.5f) to h - 6
        val d = R * 0.4f
        return w / 2 - d to Y - sqrt(R * R - d * d) + 3
    }
}

fun sceneOf(id: String): Scene = when (id) {
    "waves" -> WavesScene
    "ukiyo" -> Ukiyo
    "paper" -> Paper
    "cassette" -> Cassette
    "manga" -> Manga
    "water" -> Water
    "aurora" -> Aurora
    "pixel" -> Pixel
    "vinyl" -> Vinyl
    else -> NoScene
}

private fun ThemeLook.colors(accent: Int): IntArray = sc?.map { android.graphics.Color.parseColor(it) }?.toIntArray() ?: intArrayOf(accent)

/** Живая сцена темы; питомец (`rider`) стоит на её земле. */
@Composable
fun ThemeScene(def: ThemeDef, look: ThemeLook, playing: Boolean, modifier: Modifier, rider: @Composable () -> Unit) {
    val ui by Prefs.ui.collectAsState()
    val live = ui.snow
    val bg = Bg
    val scene = sceneOf(def.scene)
    val accent = Accent.toArgb()
    val colors = remember(look, accent) { look.colors(accent) }
    val amp by animateFloatAsState(if (playing && live) 1f else 0f, tween(900), label = "scene")
    val play by rememberUpdatedState(playing)
    var t by remember { mutableFloatStateOf(2f) }
    LaunchedEffect(live) {
        if (!live) return@LaunchedEffect
        var last = 0L
        while (true) withFrameNanos { n ->
            // 30 кадров при игре; на паузе сцена почти стоит — хватает 15.
            val dt = (n - last) / 1e9f
            if (last == 0L) last = n
            else if (dt > if (play || amp > 0.05f) 0.03f else 0.062f) { t += min(dt, 0.08f) * (0.06f + amp * 0.94f); last = n }
        }
    }
    Box(modifier.clipToBounds()) {
        androidx.compose.foundation.Canvas(Modifier.matchParentSize()) {
            drawIntoCanvas { cv ->
                val g = cv.nativeCanvas
                g.save(); g.scale(density, density)
                scene.draw(g, size.width / density, size.height / density, t, amp, colors)
                g.restore()
            }
            // Верх сцены растворяется в фоне: над ней строка состояния.
            drawRect(androidx.compose.ui.graphics.Brush.verticalGradient(listOf(bg, bg.copy(alpha = 0f)), 0f, 36 * density), size = size.copy(height = 36 * density))
        }
        Layout(rider, Modifier.matchParentSize()) { items, c ->
            val m = items.map { it.measure(Constraints()) }
            layout(c.maxWidth, c.maxHeight) {
                m.forEach {
                    it.placeWithLayer(0, 0) {
                        val (x, y) = scene.pet(c.maxWidth / density, c.maxHeight / density, t, amp)
                        translationX = x * density - it.width / 2
                        translationY = y * density - it.height
                    }
                }
            }
        }
    }
}

/** Неподвижная миниатюра: сцена рисуется крупнее и уменьшается, чтобы детали не слипались. */
@Composable
fun SceneThumb(def: ThemeDef, look: ThemeLook, modifier: Modifier) {
    val accent = Accent.toArgb()
    val colors = remember(look, accent) { look.colors(accent) }
    androidx.compose.foundation.Canvas(modifier) {
        drawIntoCanvas { cv ->
            val g = cv.nativeCanvas
            val z = density / 2.6f
            g.save(); g.scale(z, z)
            sceneOf(def.scene).draw(g, size.width / z, size.height / z, 4f, 0.8f, colors)
            g.restore()
        }
    }
}
