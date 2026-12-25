package ru.ruketsu.sonora

import android.app.Application
import ru.ruketsu.sonora.data.AutoDownload
import ru.ruketsu.sonora.data.Downloads
import ru.ruketsu.sonora.data.Local
import ru.ruketsu.sonora.data.Ym
import ru.ruketsu.sonora.player.PlayerHub

class SonoraApp : Application() {
    override fun onCreate() {
        super.onCreate()
        CrashLog.install(this)
        ru.ruketsu.sonora.data.ScProxy.install()
        // Обложкам SoundCloud через прокси с паролем нужен вход на прокси.
        coil3.SingletonImageLoader.setSafe { ctx ->
            coil3.ImageLoader.Builder(ctx).components {
                add(coil3.network.okhttp.OkHttpNetworkFetcherFactory(callFactory = { ru.ruketsu.sonora.data.ScProxy.http }))
            }.build()
        }
        Ym.init(this)
        ru.ruketsu.sonora.data.Vk.init(this)
        ru.ruketsu.sonora.data.Sc.init(this)
        ru.ruketsu.sonora.data.Sp.init(this)
        Local.init(this)
        ru.ruketsu.sonora.data.Net.init(this)
        ru.ruketsu.sonora.data.Blocked.init()
        ru.ruketsu.sonora.data.MyLists.init()
        ru.ruketsu.sonora.player.PetLive.init(this)
        ru.ruketsu.sonora.player.AudioFx.init()
        AutoDownload.init(this)
        ru.ruketsu.sonora.ui.Prefs.init(this)
        Downloads.init(this)
        PlayerHub.init(this)
        ru.ruketsu.sonora.player.PlayerWidget.start(this)
    }
}
