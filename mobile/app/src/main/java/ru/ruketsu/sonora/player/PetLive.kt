package ru.ruketsu.sonora.player

import android.content.Context
import android.os.PowerManager
import android.os.SystemClock
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import java.nio.ByteBuffer
import kotlin.math.sqrt

/**
 * Настроение питомца под музыку. Бас слышит прямо из звука плеера ([Loudness]),
 * поэтому работает с любым сервисом и файлами. В экономии заряда питомец не двигается.
 */
object PetLive {
    /** IDLE — как выбрал хозяин, CALM — качается, DANCE — прыгает, SLEEP — дремлет, JOY — радуется лайку. */
    enum class Mood { IDLE, CALM, DANCE, SLEEP, JOY }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var power: PowerManager? = null
    private val _mood = MutableStateFlow(Mood.IDLE)
    val mood: StateFlow<Mood> = _mood
    /** Удар баса. */
    val beat = MutableSharedFlow<Unit>(extraBufferCapacity = 4)

    /** Есть ли на экране живой питомец — иначе звук не слушаем. */
    @Volatile var listening = false
        private set
    private var users = 0
    private var job: Job? = null
    @Volatile private var joyUntil = 0L
    private var pausedAt = 0L

    fun init(context: Context) {
        power = context.getSystemService(PowerManager::class.java)
    }

    fun joy() {
        joyUntil = SystemClock.elapsedRealtime() + 2600
        update()
    }

    fun attach() {
        users++
        listening = true
        if (job == null) job = scope.launch {
            while (true) {
                update()
                delay(300)
            }
        }
    }

    fun detach() {
        if (--users > 0) return
        listening = false
        job?.cancel()
        job = null
    }

    private fun update() {
        val now = SystemClock.elapsedRealtime()
        val playing = PlayerHub.playing.value
        if (playing) pausedAt = 0 else if (pausedAt == 0L) pausedAt = now
        val lively = synchronized(hits) {
            hits.removeAll { now - it > 6000 }
            // Порог с запасом в обе стороны, чтобы питомец не дёргался между танцем и покачиванием.
            hits.size >= if (_mood.value == Mood.DANCE) 5 else 8
        }
        _mood.value = when {
            power?.isPowerSaveMode == true -> Mood.IDLE
            now < joyUntil -> Mood.JOY
            PlayerHub.current.value == null -> Mood.IDLE
            playing -> if (lively) Mood.DANCE else Mood.CALM
            now - pausedAt > 5000 -> Mood.SLEEP
            else -> Mood.IDLE
        }
    }

    // ---------- удары ----------

    private val hits = ArrayList<Long>()
    private var lp = 0.0
    private var sum = 0.0
    private var n = 0
    private var avg = 0.0
    private var since = 0L

    /** Вызывается из потока звука; буфер не сдвигает. */
    fun hear(buf: ByteBuffer, rate: Int, ch: Int) {
        val a = 1.0 / (1.0 + rate / (2 * Math.PI * 140))
        val block = rate / 22 // ~45 мс
        var i = buf.position()
        val end = buf.limit() - ch * 2
        while (i <= end) {
            lp += a * (buf.getShort(i) / 32768.0 - lp)
            sum += lp * lp
            i += ch * 2
            if (++n < block) continue
            val e = sqrt(sum / n)
            sum = 0.0
            n = 0
            since += 45
            if (e > 0.02 && e > avg * 1.3 && since > 260) {
                since = 0
                synchronized(hits) { hits += SystemClock.elapsedRealtime() }
                if (_mood.value == Mood.DANCE) beat.tryEmit(Unit)
            }
            avg += (e - avg) * 0.08
        }
    }
}
