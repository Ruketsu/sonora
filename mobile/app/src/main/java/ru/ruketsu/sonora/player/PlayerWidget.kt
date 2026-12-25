package ru.ruketsu.sonora.player

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.widget.RemoteViews
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import coil3.SingletonImageLoader
import coil3.request.ImageRequest
import coil3.request.SuccessResult
import coil3.request.allowHardware
import coil3.toBitmap
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import ru.ruketsu.sonora.MainActivity
import ru.ruketsu.sonora.R
import ru.ruketsu.sonora.data.Downloads
import ru.ruketsu.sonora.data.Track
import ru.ruketsu.sonora.data.artistNames
import ru.ruketsu.sonora.data.coverUrl
import java.io.File

/**
 * Виджет на рабочий стол: обложка, трек и кнопки. Кнопки идут через MediaController —
 * так Media3 сам поднимает сервис воспроизведения с уведомлением, даже если приложение закрыто.
 */
class PlayerWidget : AppWidgetProvider() {

    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) = render(context)

    override fun onReceive(context: Context, intent: Intent) {
        super.onReceive(context, intent)
        val action = intent.action ?: return
        if (action !in setOf(PREV, PLAY, NEXT)) return
        val pending = goAsync()
        val token = SessionToken(context, ComponentName(context, PlaybackService::class.java))
        val future = MediaController.Builder(context, token).buildAsync()
        future.addListener({
            runCatching {
                val c = future.get()
                when (action) {
                    PREV -> c.seekToPreviousMediaItem()
                    NEXT -> c.seekToNextMediaItem()
                    PLAY -> if (c.isPlaying) c.pause() else {
                        if (c.playbackState == androidx.media3.common.Player.STATE_IDLE) c.prepare()
                        c.play()
                    }
                }
            }
            MediaController.releaseFuture(future)
            pending.finish()
        }, androidx.core.content.ContextCompat.getMainExecutor(context))
    }

    companion object {
        private const val PREV = "ru.ruketsu.sonora.widget.PREV"
        private const val PLAY = "ru.ruketsu.sonora.widget.PLAY"
        private const val NEXT = "ru.ruketsu.sonora.widget.NEXT"
        private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        private var cover: Pair<String, Bitmap?>? = null

        /** Следит за плеером и обновляет виджеты при смене трека и паузе. */
        fun start(context: Context) {
            val app = context.applicationContext
            scope.launch {
                combine(PlayerHub.current, PlayerHub.playing) { t, p -> t to p }
                    .distinctUntilChanged()
                    .collect { render(app) }
            }
        }

        private fun broadcast(ctx: Context, action: String, code: Int) = PendingIntent.getBroadcast(
            ctx, code, Intent(ctx, PlayerWidget::class.java).setAction(action),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )

        fun render(context: Context) {
            val ctx = context.applicationContext
            val manager = AppWidgetManager.getInstance(ctx)
            val ids = manager.getAppWidgetIds(ComponentName(ctx, PlayerWidget::class.java))
            if (ids.isEmpty()) return
            val t = PlayerHub.current.value
            val playing = PlayerHub.playing.value
            scope.launch {
                val bmp = t?.let { coverBitmap(ctx, it) }
                val v = RemoteViews(ctx.packageName, R.layout.widget_player)
                v.setTextViewText(R.id.widget_title, t?.title ?: "Sonora")
                v.setTextViewText(R.id.widget_artist, t?.artistNames?.takeIf { it.isNotBlank() } ?: if (t == null) "Ничего не играет" else "")
                if (bmp != null) v.setImageViewBitmap(R.id.widget_cover, bmp) else v.setImageViewResource(R.id.widget_cover, R.drawable.widget_note)
                v.setImageViewResource(R.id.widget_play, if (playing) R.drawable.widget_pause else R.drawable.widget_play)
                v.setOnClickPendingIntent(R.id.widget_prev, broadcast(ctx, PREV, 1))
                v.setOnClickPendingIntent(R.id.widget_play, broadcast(ctx, PLAY, 2))
                v.setOnClickPendingIntent(R.id.widget_next, broadcast(ctx, NEXT, 3))
                val open = PendingIntent.getActivity(
                    ctx, 4, Intent(ctx, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
                    PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
                )
                v.setOnClickPendingIntent(R.id.widget_cover, open)
                v.setOnClickPendingIntent(R.id.widget_text, open)
                manager.updateAppWidget(ids, v)
            }
        }

        /** Обложка 256 px: своя/скачанная с диска или по ссылке; запоминаем последнюю. */
        private suspend fun coverBitmap(ctx: Context, t: Track): Bitmap? {
            val local = t.localCover ?: Downloads.get(t.id)?.cover
            val src = local ?: t.coverUrl(400) ?: return null
            cover?.let { (k, b) -> if (k == src) return b }
            val data: Any = if (local != null) File(local) else src
            val req = ImageRequest.Builder(ctx).data(data).size(256).allowHardware(false).build()
            val b = (SingletonImageLoader.get(ctx).execute(req) as? SuccessResult)?.image?.toBitmap()
            cover = src to b
            return b
        }
    }
}
