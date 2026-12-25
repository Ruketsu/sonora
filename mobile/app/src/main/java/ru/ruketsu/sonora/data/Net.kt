package ru.ruketsu.sonora.data

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch

/** Есть ли сеть. Короткие перескоки Wi‑Fi ↔ мобильная сеть за пропажу не считаем. */
object Net {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val _online = MutableStateFlow(true)
    val online: StateFlow<Boolean> = _online
    private var losing: Job? = null

    fun init(context: Context) {
        val cm = context.getSystemService(ConnectivityManager::class.java) ?: return
        _online.value = cm.activeNetwork != null
        runCatching {
            cm.registerDefaultNetworkCallback(object : ConnectivityManager.NetworkCallback() {
                override fun onAvailable(network: Network) {
                    scope.launch {
                        losing?.cancel()
                        _online.value = true
                    }
                }

                override fun onLost(network: Network) {
                    scope.launch {
                        losing?.cancel()
                        losing = scope.launch {
                            delay(6000)
                            if (cm.activeNetwork == null) _online.value = false
                        }
                    }
                }
            })
        }
    }
}
