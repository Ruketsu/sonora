package ru.ruketsu.sonora.player

import android.media.audiofx.Equalizer
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import ru.ruketsu.sonora.data.Local
import ru.ruketsu.sonora.data.Ym
import kotlin.math.abs
import kotlin.math.ln

/** Настройки звука — те же поля и ключ, что на ПК («audio_prefs»). */
@Serializable
data class AudioPrefs(
    /** Секунды затухания в конце трека и нарастания в начале; 0 — выключено. */
    val crossfade: Int = 0,
    val eqOn: Boolean = false,
    val preset: String = "Обычный",
    /** Усиление по 10 полосам (32 Гц … 16 кГц), дБ. */
    val gains: List<Int> = List(10) { 0 },
    /** Битрейт потока Яндекса по Wi‑Fi, кбит/с: 0 — лучший, 192 — обычный, 128 — экономия. */
    val quality: Int = 0,
    /** То же для мобильной сети. */
    val qualityMobile: Int = 0,
    /** Когда очередь закончилась — включать волну по последнему треку (как в Яндексе). */
    val autoWave: Boolean = true,
    /** Выравнивать громкость треков. */
    val norm: Boolean = false,
)

/** Эквалайзер (системный, на звуковой сессии ExoPlayer) и плавные переходы. */
object AudioFx {
    val BANDS = listOf(32, 64, 125, 250, 500, 1000, 2000, 4000, 8000, 16000)
    val PRESETS: Map<String, List<Int>> = linkedMapOf(
        "Обычный" to listOf(0, 0, 0, 0, 0, 0, 0, 0, 0, 0),
        "Больше баса" to listOf(6, 5, 4, 2, 0, 0, 0, 0, 0, 0),
        "Больше высоких" to listOf(0, 0, 0, 0, 0, 1, 2, 4, 5, 6),
        "Вокал" to listOf(-2, -2, -1, 1, 3, 4, 3, 1, 0, -1),
        "Рок" to listOf(4, 3, 2, 0, -1, -1, 1, 3, 4, 4),
        "Электроника" to listOf(5, 4, 1, 0, -2, 1, 0, 2, 4, 5),
        "Классика" to listOf(0, 0, 0, 0, 0, 0, -2, -2, -2, -4),
        "Тихо ночью" to listOf(-3, -2, -1, 0, 1, 1, 0, -1, -2, -3),
    )
    private const val KEY = "audio_prefs"
    val QUALITIES = listOf(0 to "Высокое", 192 to "Обычное", 128 to "Экономия")

    private val _prefs = MutableStateFlow(AudioPrefs())
    val prefs: StateFlow<AudioPrefs> = _prefs
    private var eq: Equalizer? = null
    private var session = 0

    fun init() {
        Local.setting(KEY)?.let { s -> runCatching { Ym.json.decodeFromString<AudioPrefs>(s) }.getOrNull()?.let { _prefs.value = it } }
        Loudness.load()
    }

    fun set(p: AudioPrefs) {
        _prefs.value = p
        Local.setSetting(KEY, Ym.json.encodeToString(p))
        apply()
    }

    /** Новая звуковая сессия плеера — пересоздаём эквалайзер на ней. */
    fun attach(audioSession: Int) {
        if (audioSession == session && eq != null) return
        runCatching { eq?.release() }
        eq = null
        session = audioSession
        if (audioSession == 0) return
        eq = runCatching { Equalizer(0, audioSession) }.getOrNull()
        apply()
    }

    /** Наши 10 полос → полосы системного эквалайзера (обычно 5): ближайшая по частоте в логарифме. */
    private fun apply() {
        val e = eq ?: return
        val p = _prefs.value
        runCatching {
            e.enabled = p.eqOn
            if (!p.eqOn) return
            val (lo, hi) = e.bandLevelRange.let { it[0] to it[1] } // миллибелы
            for (b in 0 until e.numberOfBands.toInt()) {
                val hz = e.getCenterFreq(b.toShort()) / 1000.0
                val i = BANDS.indices.minBy { abs(ln(BANDS[it].toDouble()) - ln(hz.coerceAtLeast(1.0))) }
                val mb = (p.gains.getOrElse(i) { 0 } * 100).coerceIn(lo.toInt(), hi.toInt())
                e.setBandLevel(b.toShort(), mb.toShort())
            }
        }
    }

    /** Множитель громкости для плавного перехода в момент `posMs` трека длиной `durMs`. */
    fun crossfadeVolume(posMs: Long, durMs: Long): Float {
        val s = _prefs.value.crossfade
        if (s <= 0 || durMs < s * 3000L) return 1f
        val fadeIn = minOf(s, 6) * 1000L
        val left = durMs - posMs
        return when {
            left in 0 until s * 1000L -> (left.toFloat() / (s * 1000L)).coerceIn(0f, 1f)
            posMs < fadeIn -> (posMs.toFloat() / fadeIn).coerceIn(0f, 1f)
            else -> 1f
        }
    }
}
