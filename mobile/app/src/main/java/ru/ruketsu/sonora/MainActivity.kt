package ru.ruketsu.sonora

import android.Manifest
import android.content.ComponentName
import android.os.Build
import android.os.Bundle
import android.graphics.Color
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import com.google.common.util.concurrent.ListenableFuture
import ru.ruketsu.sonora.player.PlaybackService
import ru.ruketsu.sonora.ui.SonoraRoot
import ru.ruketsu.sonora.ui.SonoraTheme

class MainActivity : ComponentActivity() {
    private var controller: ListenableFuture<MediaController>? = null

    private val permissions = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        // Разрешили запись — выносим в «Музыку» то, что застряло внутри приложения.
        ru.ruketsu.sonora.data.Downloads.unstick()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Тёмное оформление всегда: светлые значки статус-бара и навигации.
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
        )
        // Уведомление плеера (Android 13+); на Android ≤ 10 — запись загрузок в Music/Sonora.
        val ask = buildList {
            if (Build.VERSION.SDK_INT >= 33) add(Manifest.permission.POST_NOTIFICATIONS)
            if (Build.VERSION.SDK_INT <= 29) add(Manifest.permission.WRITE_EXTERNAL_STORAGE)
        }
        if (ask.isNotEmpty()) permissions.launch(ask.toTypedArray())
        setContent { SonoraTheme { SonoraRoot() } }
    }

    override fun onStart() {
        super.onStart()
        // Подключение контроллера поднимает PlaybackService: он держит воспроизведение
        // в фоне и показывает уведомление, когда приложение свёрнуто.
        controller = MediaController.Builder(this, SessionToken(this, ComponentName(this, PlaybackService::class.java)))
            .buildAsync()
    }

    override fun onStop() {
        controller?.let { MediaController.releaseFuture(it) }
        controller = null
        super.onStop()
    }
}
