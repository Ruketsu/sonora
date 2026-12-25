package ru.ruketsu.sonora.ui

import android.content.Context
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import ru.ruketsu.sonora.BuildConfig
import ru.ruketsu.sonora.data.Updater

private const val EVERY_MS = 24 * 60 * 60 * 1000L

/** Проверяли ли уже после этого запуска (поворот экрана запуском не считается). */
private var checkedThisRun = false

/**
 * Проверка обновлений при каждом запуске (если приложение не закрывают — ещё раз в сутки) и ненавязчивое уведомление:
 * закрывается крестиком, само исчезает через 15 секунд, ставит только по «Обновить».
 */
@Composable
fun UpdateToast(modifier: Modifier = Modifier) {
    val ctx = LocalContext.current
    val prefs = remember { ctx.getSharedPreferences("sonora", Context.MODE_PRIVATE) }
    val scope = rememberCoroutineScope()
    var update by remember { mutableStateOf<Updater.Update?>(null) }
    var visible by remember { mutableStateOf(false) }
    var progress by remember { mutableStateOf<Float?>(null) }

    LaunchedEffect(Unit) {
        delay(5_000) // не мешаем запуску
        while (true) {
            val last = prefs.getLong("update_checked_at", 0)
            if (prefs.getBoolean("update_auto", true) && (!checkedThisRun || System.currentTimeMillis() - last >= EVERY_MS)) {
                val r = runCatching { Updater.check(BuildConfig.VERSION_NAME) }
                // Без сети не отмечаем: попробуем ещё раз позже.
                if (r.isSuccess) {
                    checkedThisRun = true
                    prefs.edit().putLong("update_checked_at", System.currentTimeMillis()).apply()
                }
                val u = r.getOrNull()
                if (u != null && prefs.getString("update_dismissed", null) != u.version) {
                    update = u
                    visible = true
                }
            }
            delay(30 * 60 * 1000L)
        }
    }
    LaunchedEffect(visible, progress) {
        if (visible && progress == null) {
            delay(15_000)
            visible = false
        }
    }

    AnimatedVisibility(visible, modifier, enter = slideInVertically { it }, exit = slideOutVertically { it } + fadeOut()) {
        val u = update ?: return@AnimatedVisibility
        Column(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp).clip(RoundedCornerShape(14.dp)).background(Bg3)) {
            Row(Modifier.padding(start = 14.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("Доступна Sonora ${u.version}", fontWeight = FontWeight.SemiBold, fontSize = 14.sp, modifier = Modifier.weight(1f))
                if (progress == null) {
                    TextButton(onClick = {
                        progress = 0f
                        scope.launch {
                            runCatching { Updater.download(ctx, u) { p -> progress = p } }
                                .onSuccess { Updater.install(ctx, it) }
                            progress = null
                            visible = false
                        }
                    }) { Text("Обновить") }
                    IconButton(onClick = {
                        prefs.edit().putString("update_dismissed", u.version).apply()
                        visible = false
                    }) { Icon(Icons.Default.Close, "Закрыть", tint = Muted) }
                }
            }
            progress?.let { LinearProgressIndicator(progress = { it }, modifier = Modifier.fillMaxWidth(), color = Accent) }
        }
    }
}
