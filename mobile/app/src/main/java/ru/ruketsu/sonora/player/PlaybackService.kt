package ru.ruketsu.sonora.player

import android.app.PendingIntent
import android.content.Intent
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import ru.ruketsu.sonora.MainActivity

/**
 * Сервис фонового воспроизведения. Публикует общий плеер из [PlayerHub] через MediaSession:
 * Media3 сам показывает уведомление с кнопками, держит foreground и обрабатывает
 * экран блокировки, гарнитуру, Bluetooth и Android Auto.
 */
class PlaybackService : MediaSessionService() {
    private var session: MediaSession? = null

    override fun onCreate() {
        super.onCreate()
        val open = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        session = MediaSession.Builder(this, PlayerHub.player).setSessionActivity(open).build()
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? = session

    /** Смахнули приложение из списка задач: если ничего не играет — останавливаемся. */
    override fun onTaskRemoved(rootIntent: Intent?) {
        val p = PlayerHub.player
        if (!p.playWhenReady || p.mediaItemCount == 0) stopSelf()
    }

    override fun onDestroy() {
        // Сам плеер общий (живёт в PlayerHub), освобождаем только сессию.
        session?.release()
        session = null
        super.onDestroy()
    }
}
