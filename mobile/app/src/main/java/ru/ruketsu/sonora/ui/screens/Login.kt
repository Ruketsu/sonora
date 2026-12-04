package ru.ruketsu.sonora.ui.screens

import android.annotation.SuppressLint
import android.graphics.Bitmap
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import kotlinx.coroutines.launch
import androidx.compose.runtime.collectAsState
import ru.ruketsu.sonora.data.Ym
import ru.ruketsu.sonora.data.YandexSession
import ru.ruketsu.sonora.data.text
import ru.ruketsu.sonora.ui.Accent
import ru.ruketsu.sonora.ui.Danger
import ru.ruketsu.sonora.ui.Muted

/** Вход в Яндекс Музыку — показывается внутри раздела Яндекса, пока вход не выполнен. */
@Composable
fun YandexLoginPanel() {
    val sessionError by YandexSession.error.collectAsState()
    var web by remember { mutableStateOf(false) }
    var manual by remember { mutableStateOf(false) }
    var token by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()

    fun submit(t: String) {
        if (busy) return
        busy = true
        error = null
        scope.launch {
            try {
                YandexSession.login(t)
            } catch (e: Exception) {
                error = e.text()
                web = false
            }
            busy = false
        }
    }

    if (web) {
        Column(Modifier.fillMaxSize().statusBarsPadding()) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = { web = false }) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Назад") }
                Text("Вход в аккаунт Яндекса", fontWeight = FontWeight.SemiBold)
            }
            if (busy) {
                CircularProgressIndicator(Modifier.padding(32.dp).align(Alignment.CenterHorizontally), color = Accent)
            } else {
                YandexAuthWebView { submit(it) }
            }
        }
        return
    }

    Column(
        Modifier.fillMaxSize().padding(24.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Icon(Icons.Default.GraphicEq, null, tint = Accent, modifier = Modifier.size(64.dp))
        Text("Яндекс Музыка", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
        Text(
            "Войдите, чтобы слушать Мою волну, коллекцию, плейлисты и поиск. Для полных треков нужна подписка Плюс.",
            color = Muted,
            textAlign = TextAlign.Center,
            modifier = Modifier.padding(vertical = 12.dp),
        )
        Button(onClick = { web = true }, enabled = !busy, modifier = Modifier.fillMaxWidth()) { Text("Войти через Яндекс") }
        TextButton(onClick = { manual = !manual }) { Text("У меня есть токен") }
        if (manual) {
            OutlinedTextField(
                value = token,
                onValueChange = { token = it },
                label = { Text("Токен или ссылка с #access_token=") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            Button(onClick = { submit(token) }, enabled = token.isNotBlank() && !busy, modifier = Modifier.padding(top = 8.dp)) {
                Text("Войти")
            }
        }
        (error ?: sessionError)?.let { msg ->
            Text(msg, color = Danger, modifier = Modifier.padding(top = 12.dp))
            TextButton(onClick = { YandexSession.check() }) { Text("Повторить") }
        }
        Text(
            "Пароль вводится только на странице Яндекса. Приложение хранит лишь токен доступа на этом устройстве.",
            color = Muted,
            fontSize = 12.sp,
            textAlign = TextAlign.Center,
            modifier = Modifier.padding(top = 24.dp),
        )
    }
}

/** Официальная страница oauth.yandex.ru; перехватываем только редирект с `#access_token`. */
@SuppressLint("SetJavaScriptEnabled")
@Composable
private fun YandexAuthWebView(onToken: (String) -> Unit) {
    var delivered by remember { mutableStateOf(false) }
    fun check(url: String?): Boolean {
        val token = url?.let { Ym.tokenFromUrl(it) } ?: return false
        if (!delivered) {
            delivered = true
            onToken(token)
        }
        return true
    }
    AndroidView(
        modifier = Modifier.fillMaxSize(),
        factory = { ctx ->
            WebView(ctx).apply {
                settings.javaScriptEnabled = true
                settings.domStorageEnabled = true
                webViewClient = object : WebViewClient() {
                    override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean =
                        check(request.url.toString())

                    override fun onPageStarted(view: WebView, url: String?, favicon: Bitmap?) {
                        if (check(url)) view.stopLoading()
                    }
                }
                loadUrl(Ym.authUrl())
            }
        },
    )
}
