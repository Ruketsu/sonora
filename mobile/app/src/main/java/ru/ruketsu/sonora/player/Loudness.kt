package ru.ruketsu.sonora.player

import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.BaseAudioProcessor
import androidx.media3.common.util.UnstableApi
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import ru.ruketsu.sonora.data.Local
import ru.ruketsu.sonora.data.Ym
import java.nio.ByteBuffer
import kotlin.math.abs
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt

/**
 * Одинаковая громкость: меряет трек по ходу и плавно подстраивает усиление; измеренное помнит.
 * Правила и числа те же, что на ПК (audioFx.ts). Выключено — звук проходит как есть.
 */
@OptIn(UnstableApi::class)
object Loudness : BaseAudioProcessor() {
    /** Средняя мощность, сколько замеров по четверть секунды, пик. */
    @Serializable
    private data class Loud(val p: Double = 0.0, val n: Int = 0, val peak: Double = 0.0)

    private const val KEY = "loudness"
    private const val TARGET = -16.0
    private const val MAX = 3000
    private val lock = Any()
    private var known = LinkedHashMap<String, Loud>()
    private var key: String? = null
    private var cur = Loud()
    private var gain = 1f

    // Текущий замер.
    private var sum = 0.0
    private var count = 0
    private var peak = 0.0
    private var lp = 0.0

    private val on get() = AudioFx.prefs.value.norm

    fun load() {
        Local.setting(KEY)?.let { s -> runCatching { known = LinkedHashMap(Ym.json.decodeFromString<Map<String, Loud>>(s)) } }
    }

    private fun db(p: Double) = 10 * log10(max(p, 1e-10))

    private fun want(l: Loud): Float {
        if (l.n < 6) return 10.0.pow(-5 / 20.0).toFloat() // ещё не измерен — осторожно тише
        val d = (TARGET - db(l.p)).coerceIn(-14.0, 6.0)
        val g = 10.0.pow(d / 20)
        // Усиливать можно только до пика записи, иначе будет хрип.
        return (if (d > 0) min(g, max(1.0, 0.98 / max(l.peak, 0.01))) else g).toFloat()
    }

    /** Начался другой трек. */
    fun start(id: String?) {
        val save = synchronized(lock) {
            val k = key
            val done = k != null && cur.n >= 60
            if (done) {
                known.remove(k)
                known[k!!] = cur.copy(n = min(cur.n, 400))
                while (known.size > MAX) known.remove(known.keys.first())
            }
            key = id
            cur = id?.let { known[it] } ?: Loud()
            sum = 0.0; count = 0; peak = 0.0
            gain = want(cur)
            if (done) Ym.json.encodeToString<Map<String, Loud>>(known) else null
        }
        save?.let { Local.setSetting(KEY, it) }
    }

    override fun onConfigure(f: AudioProcessor.AudioFormat): AudioProcessor.AudioFormat =
        if (f.encoding == C.ENCODING_PCM_16BIT) f else AudioProcessor.AudioFormat.NOT_SET

    override fun queueInput(input: ByteBuffer) {
        val size = input.remaining()
        if (size == 0) return
        val out = replaceOutputBuffer(size)
        if (PetLive.listening) PetLive.hear(input, inputAudioFormat.sampleRate, inputAudioFormat.channelCount)
        if (!on) {
            out.put(input).flip()
            return
        }
        synchronized(lock) {
            val ch = inputAudioFormat.channelCount
            val rate = inputAudioFormat.sampleRate
            val a = 1.0 / (1.0 + rate / (2 * Math.PI * 120)) // срез баса ниже 120 Гц — только для измерения
            val step = (1.0 / (rate * (if (cur.n < 40) 0.8 else 3.0))).toFloat()
            var goal = want(cur)
            while (input.remaining() >= ch * 2) {
                gain += (goal - gain) * step
                var mono = 0.0
                repeat(ch) {
                    val s = input.short
                    mono += s / 32768.0
                    out.putShort((s * gain).roundToInt().coerceIn(-32768, 32767).toShort())
                    peak = max(peak, abs(s / 32768.0))
                }
                mono /= ch
                lp += a * (mono - lp)
                val x = mono - lp
                sum += x * x
                if (++count >= rate / 4) {
                    val p = sum / count
                    // Тишина в начале и паузы не считаются.
                    if (db(p) > -45) cur = Loud((cur.p * cur.n + p) / (cur.n + 1), cur.n + 1, max(cur.peak, peak))
                    sum = 0.0; count = 0; peak = 0.0
                    goal = want(cur)
                }
            }
            input.position(input.limit())
            out.flip()
        }
    }
}
