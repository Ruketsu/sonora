package ru.ruketsu.sonora.ui

import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Environment
import android.provider.DocumentsContract
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.FileProvider
import kotlinx.coroutines.delay
import ru.ruketsu.sonora.data.Downloads
import java.io.File

/** Плашка «Сохранено на телефон»: куда лёг файл и кнопка, чтобы его открыть. */
@Composable
fun SaveToast(onSettings: () -> Unit) {
    val ctx = LocalContext.current
    val notice by Downloads.notice.collectAsState()
    LaunchedEffect(notice) {
        val n = notice ?: return@LaunchedEffect
        delay(if (n.fix) 15_000 else 8_000)
        Downloads.clearNotice()
    }
    val n = notice ?: return
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp).clip(rounded(14.dp)).background(Bg3).padding(start = 14.dp, top = 6.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(n.title, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
            Text(n.text, color = Muted, fontSize = 12.sp, lineHeight = 15.sp, maxLines = 3, overflow = TextOverflow.Ellipsis)
        }
        n.show?.let { f -> TextButton(onClick = { showFile(ctx, f); Downloads.clearNotice() }) { Text("Показать") } }
        if (n.fix) TextButton(onClick = { Downloads.clearNotice(); onSettings() }) { Text("Настройки") }
        IconButton(onClick = { Downloads.clearNotice() }) { Icon(Icons.Default.Close, "Закрыть", tint = Muted) }
    }
}

private fun toast(ctx: Context, t: String) = Toast.makeText(ctx, t, Toast.LENGTH_LONG).show()

/** Открывает папку с файлом в системном приложении «Файлы»; если оно не умеет — показывает путь. */
fun showFile(ctx: Context, f: File) {
    if (!f.exists()) return toast(ctx, "Файл не найден: его удалили или перенесли")
    val dir = f.parentFile ?: return
    val main = Environment.getExternalStorageDirectory().path
    val id = when {
        dir.path == main -> "primary:"
        dir.path.startsWith("$main/") -> "primary:" + dir.path.removePrefix("$main/")
        dir.path.startsWith("/storage/") -> dir.path.removePrefix("/storage/").let { it.substringBefore('/') + ":" + it.substringAfter('/', "") }
        else -> null
    }
    val opened = id != null && runCatching {
        val uri = DocumentsContract.buildDocumentUri("com.android.externalstorage.documents", id)
        ctx.startActivity(Intent(Intent.ACTION_VIEW).setDataAndType(uri, DocumentsContract.Document.MIME_TYPE_DIR).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }.isSuccess
    if (!opened) toast(ctx, Downloads.pretty(f))
}

/** Системное окно «Поделиться» с самим файлом. */
fun shareFile(ctx: Context, f: File) {
    if (!f.exists()) return toast(ctx, "Файл не найден: его удалили или перенесли")
    fun send(uri: Uri) {
        val i = Intent(Intent.ACTION_SEND).setType(if (f.extension == "aac") "audio/aac" else "audio/mpeg")
            .putExtra(Intent.EXTRA_STREAM, uri).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        i.clipData = ClipData.newRawUri(f.name, uri) // без этого право на чтение не доходит до выбранного приложения
        runCatching { ctx.startActivity(Intent.createChooser(i, null).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
            .onFailure { toast(ctx, "Не удалось открыть окно «Поделиться»") }
    }
    val uri = runCatching { FileProvider.getUriForFile(ctx, "${ctx.packageName}.files", f) }.getOrNull()
    if (uri != null) return send(uri)
    // Карта памяти: адрес файла даёт система.
    MediaScannerConnection.scanFile(ctx.applicationContext, arrayOf(f.absolutePath), null) { _, u ->
        android.os.Handler(android.os.Looper.getMainLooper()).post { if (u != null) send(u) else toast(ctx, "Не удалось поделиться файлом") }
    }
}
