package ru.ruketsu.sonora.data

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import ru.ruketsu.sonora.player.PlayerHub

/**
 * Вход в Яндекс Музыку. Приложение работает и без него («Локально»);
 * разделы Яндекса показывают форму входа, пока [account] пуст.
 */
object YandexSession {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

    private val _checked = MutableStateFlow(false)
    /** Проверка сохранённого токена завершена. */
    val checked: StateFlow<Boolean> = _checked

    private val _account = MutableStateFlow<AccountStatus?>(null)
    val account: StateFlow<AccountStatus?> = _account

    private val _error = MutableStateFlow<String?>(null)
    val error: StateFlow<String?> = _error

    fun check() {
        _checked.value = false
        _error.value = null
        scope.launch {
            try {
                _account.value = Ym.account()
                if (_account.value != null) PlayerHub.loadLikes()
            } catch (e: Exception) {
                _error.value = e.text()
                _account.value = null
            }
            _checked.value = true
        }
    }

    /** Вход по токену или ссылке редиректа; бросает исключение при ошибке. */
    suspend fun login(tokenOrUrl: String) {
        val a = Ym.login(tokenOrUrl)
        _error.value = null
        _account.value = a
        _checked.value = true
        PlayerHub.loadLikes()
    }

    fun logout() {
        PlayerHub.stop()
        Ym.logout()
        _account.value = null
    }
}
