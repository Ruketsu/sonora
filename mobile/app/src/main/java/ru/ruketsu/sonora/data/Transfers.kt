package ru.ruketsu.sonora.data

import android.content.Context
import android.widget.Toast
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * Переносы плейлистов между сервисами. Идут в своей области, а не в окне:
 * окно можно закрыть — перенос продолжится, а по завершении появится сообщение.
 * Повторный запуск того же переноса, пока он идёт, не начинает второй.
 */
object Transfers {
    data class State(
        val title: String,
        val target: String,
        val done: Int = 0,
        val total: Int = 0,
        val found: Int = 0,
        val result: TransferResult? = null,
        val error: String? = null,
    ) {
        val busy get() = result == null && error == null
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val _jobs = MutableStateFlow<Map<String, State>>(emptyMap())
    val jobs = _jobs.asStateFlow()
    private val watched = mutableSetOf<String>()

    fun start(ctx: Context, title: String, target: String, run: suspend ((Int, Int, Int) -> Unit) -> TransferResult): String {
        val key = "$target:$title"
        if (_jobs.value[key]?.busy == true) return key
        val app = ctx.applicationContext
        set(key) { State(title, target) }
        scope.launch {
            try {
                val r = run { d, t, f -> set(key) { it?.copy(done = d, total = t, found = f) } }
                set(key) { it?.copy(result = r) }
                if (key !in watched) {
                    toast(app, if (r.added > 0) "«$title» перенесён в $target: ${r.added} из ${r.total}" else "«$title»: ни одного трека не нашлось в $target")
                    clear(key)
                }
            } catch (e: Exception) {
                val msg = e.message ?: "Ошибка переноса"
                set(key) { it?.copy(error = msg) }
                if (key !in watched) {
                    toast(app, "Перенос «$title» не удался: $msg")
                    clear(key)
                }
            }
        }
        return key
    }

    fun watch(key: String, on: Boolean) {
        if (on) watched += key else watched -= key
    }

    fun clear(key: String) = _jobs.update { it - key }

    private fun set(key: String, f: (State?) -> State?) = _jobs.update { m ->
        val v = f(m[key])
        if (v == null) m - key else m + (key to v)
    }

    private fun toast(ctx: Context, text: String) = Toast.makeText(ctx, text, Toast.LENGTH_LONG).show()
}
