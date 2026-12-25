package ru.ruketsu.sonora.data

import java.io.IOException
import java.net.Authenticator
import java.net.InetSocketAddress
import java.net.PasswordAuthentication
import java.net.Proxy
import java.net.ProxySelector
import java.net.SocketAddress
import java.net.URI
import java.net.URLDecoder

/**
 * Свой прокси для SoundCloud. Ядро ходит через него само, а звук и обложки качают
 * плеер и загрузчик картинок — им прокси подсказываем здесь, и только для адресов SoundCloud.
 */
object ScProxy {
    private class Target(val proxy: Proxy, val host: String, val port: Int, val user: String?, val pass: String)

    @Volatile private var target: Target? = null
    private val HOSTS = listOf("soundcloud.com", "soundcloud.cloud", "sndcdn.com")

    fun isSc(host: String?) = host != null && HOSTS.any { host == it || host.endsWith(".$it") }

    /** Один раз при запуске, до первых сетевых запросов. */
    fun install() {
        val system = ProxySelector.getDefault()
        ProxySelector.setDefault(object : ProxySelector() {
            override fun select(uri: URI): List<Proxy> {
                val t = target
                return if (t != null && isSc(uri.host)) listOf(t.proxy) else system?.select(uri) ?: listOf(Proxy.NO_PROXY)
            }

            override fun connectFailed(uri: URI, sa: SocketAddress, e: IOException) {
                if (target == null || !isSc(uri.host)) system?.connectFailed(uri, sa, e)
            }
        })
        Authenticator.setDefault(object : Authenticator() {
            // Логин и пароль отдаём только самому прокси.
            override fun getPasswordAuthentication(): PasswordAuthentication? {
                val t = target ?: return null
                val same = requestingPort == t.port && (requestingHost == t.host || requestingSite?.hostAddress == t.host)
                return if (same && t.user != null) PasswordAuthentication(t.user, t.pass.toCharArray()) else null
            }
        })
    }

    /** Для обложек и звука: умеет входить на прокси с паролем. */
    val http: okhttp3.OkHttpClient by lazy { okhttp3.OkHttpClient.Builder().proxyAuthenticator(okHttpAuth).build() }
    val on get() = target != null

    /** Спрашивают его только сами прокси, сайтам логин и пароль не уходят. */
    private val okHttpAuth = okhttp3.Authenticator { route, response ->
        val t = target
        val sent = response.request.header("Proxy-Authorization") != null
        if (t?.user == null || sent || route?.proxy != t.proxy) null
        else response.request.newBuilder().header("Proxy-Authorization", okhttp3.Credentials.basic(t.user, t.pass, Charsets.UTF_8)).build()
    }

    /** `url` — полный адрес от ядра: «http://логин:пароль@адрес:порт» или socks5://. */
    fun set(url: String?) {
        target = url?.let { runCatching { parse(it) }.getOrNull() }
    }

    private fun parse(url: String): Target {
        val (kind, rest) = url.split("://", limit = 2)
        val addr = rest.substringAfterLast('@')
        val auth = rest.substringBeforeLast('@', "").takeIf { it.isNotEmpty() }?.split(":", limit = 2)?.map { URLDecoder.decode(it, "UTF-8") }
        val host = addr.substringBeforeLast(':').trim('[', ']')
        val port = addr.substringAfterLast(':').toInt()
        val type = if (kind == "http") Proxy.Type.HTTP else Proxy.Type.SOCKS
        return Target(Proxy(type, InetSocketAddress.createUnresolved(host, port)), host, port, auth?.get(0), auth?.getOrNull(1).orEmpty())
    }

    /** «HTTP адрес:порт» — для показа, без логина и пароля. */
    fun label(url: String) = (if (url.startsWith("http")) "HTTP " else "SOCKS5 ") + url.substringAfter("://").substringAfterLast('@')
}
