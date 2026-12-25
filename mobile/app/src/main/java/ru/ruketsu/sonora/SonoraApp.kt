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
        Ym.init(this)
        ru.ruketsu.sonora.data.Vk.init(this)
        ru.ruketsu.sonora.data.Sc.init(this)
        Local.init(this)
        ru.ruketsu.sonora.player.AudioFx.init()
        AutoDownload.init(this)
        ru.ruketsu.sonora.ui.Prefs.init(this)
        Downloads.init(this)
        PlayerHub.init(this)
        ru.ruketsu.sonora.player.PlayerWidget.start(this)
    }
}
