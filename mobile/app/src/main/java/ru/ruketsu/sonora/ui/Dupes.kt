package ru.ruketsu.sonora.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import ru.ruketsu.sonora.data.Downloads
import ru.ruketsu.sonora.data.Track
import ru.ruketsu.sonora.data.Ym
import ru.ruketsu.sonora.data.artistNames
import ru.ruketsu.sonora.data.playable
import ru.ruketsu.sonora.data.src

@Serializable
private data class DupItem(val key: String, val src: String, val artist: String, val title: String, val durationMs: Long)

private class Groups(val of: List<Track>, val list: List<List<Int>>)

/** Номера одинаковых треков (сравнивает ядро: sonora-core/src/dupes.rs). Пока ответа нет — null. */
@Composable
fun rememberGroups(tracks: List<Track>): List<List<Int>>? {
    val res by produceState<Groups?>(null, tracks) {
        value = withContext(Dispatchers.Default) {
            runCatching {
                val items = tracks.map { t -> DupItem(t.id, t.src.name, t.artistNames, t.title + (t.version?.takeIf { it.isNotBlank() }?.let { " ($it)" } ?: ""), t.durationMs ?: 0) }
                Groups(tracks, Ym.json.decodeFromString<List<List<Int>>>(uniffi.ym_ffi.dupeGroups(Ym.json.encodeToString(items))))
            }.getOrNull()
        }
    }
    return res?.takeIf { it.of === tracks }?.list
}

/** Из копий выбирает ту, что лучше играть: скачанную, затем целую и доступную. Остальные — в `also`. */
fun glue(tracks: List<Track>, group: List<Int>, done: Set<String>): Track {
    val list = group.map { tracks[it] }.distinctBy { it.id }
    if (list.size < 2) return list[0]
    val best = list.minBy { if (it.id in done) 0 else if (!it.playable) 3 else if (it.preview) 2 else 1 }
    return best.copy(also = list.filter { it.id != best.id })
}

/** Список, где один трек из разных сервисов и файлов — одна строка. */
@Composable
fun rememberMerged(tracks: List<Track>): List<Track> {
    val groups = rememberGroups(tracks)
    val done by Downloads.done.collectAsState()
    return remember(groups, tracks, done) { groups?.map { glue(tracks, it, done.keys) } ?: tracks }
}
