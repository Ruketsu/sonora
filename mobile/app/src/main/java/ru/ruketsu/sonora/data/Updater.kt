package ru.ruketsu.sonora.data

import android.content.Context
import android.content.Intent
import androidx.core.content.FileProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

/**
 * Обновления через релизы Ruketsu/sonora:
 * смотрим последний релиз, скачиваем APK и открываем системный установщик.
 */
object Updater {
    private const val LATEST = "https://api.github.com/repos/Ruketsu/sonora/releases/latest"

    @Serializable
    data class Asset(val name: String, val browser_download_url: String, val size: Long = 0)

    @Serializable
    data class Release(val tag_name: String, val name: String? = null, val body: String? = null, val assets: List<Asset> = emptyList())

    data class Update(val version: String, val notes: String, val apkUrl: String, val size: Long)

    /** null — обновлений нет. */
    suspend fun check(current: String): Update? = withContext(Dispatchers.IO) {
        val c = URL(LATEST).openConnection() as HttpURLConnection
        c.setRequestProperty("Accept", "application/vnd.github+json")
        c.setRequestProperty("User-Agent", "Sonora")
        c.connectTimeout = 15000
        c.readTimeout = 15000
        if (c.responseCode == 404) return@withContext null
        if (c.responseCode !in 200..299) error("GitHub ответил ${c.responseCode}")
        val r = Ym.json.decodeFromString<Release>(c.inputStream.bufferedReader().use { it.readText() })
        val apk = r.assets.firstOrNull { it.name.endsWith(".apk") } ?: return@withContext null
        if (!isNewer(r.tag_name, current)) return@withContext null
        Update(r.tag_name.removePrefix("v"), r.body.orEmpty(), apk.browser_download_url, apk.size)
    }

    suspend fun download(ctx: Context, u: Update, progress: (Float) -> Unit): File = withContext(Dispatchers.IO) {
        val dir = File(ctx.cacheDir, "updates").apply { deleteRecursively(); mkdirs() }
        val out = File(dir, "sonora-${u.version}.apk")
        val c = URL(u.apkUrl).openConnection() as HttpURLConnection
        c.setRequestProperty("User-Agent", "Sonora")
        val total = c.contentLengthLong.takeIf { it > 0 } ?: u.size
        c.inputStream.use { input ->
            out.outputStream().use { o ->
                val buf = ByteArray(64 * 1024)
                var done = 0L
                while (true) {
                    val n = input.read(buf)
                    if (n < 0) break
                    o.write(buf, 0, n)
                    done += n
                    if (total > 0) progress(done.toFloat() / total)
                }
            }
        }
        out
    }

    fun install(ctx: Context, apk: File) {
        val uri = FileProvider.getUriForFile(ctx, ctx.packageName + ".files", apk)
        ctx.startActivity(
            Intent(Intent.ACTION_VIEW)
                .setDataAndType(uri, "application/vnd.android.package-archive")
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK),
        )
    }

    /** Сравнение «0.2.0-alpha» и «0.1.0-alpha» по числам. */
    fun isNewer(tag: String, current: String): Boolean {
        fun nums(v: String) = v.removePrefix("v").substringBefore('-').split('.').map { it.toIntOrNull() ?: 0 }
        val a = nums(tag)
        val b = nums(current)
        for (i in 0 until maxOf(a.size, b.size)) {
            val x = a.getOrElse(i) { 0 }
            val y = b.getOrElse(i) { 0 }
            if (x != y) return x > y
        }
        // Те же числа: готовая версия («1.0.0») новее своей беты («1.0.0-beta»).
        return '-' in current && '-' !in tag
    }
}
