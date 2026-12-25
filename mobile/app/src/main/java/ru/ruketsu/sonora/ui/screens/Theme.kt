package ru.ruketsu.sonora.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import ru.ruketsu.sonora.player.PlayerHub
import ru.ruketsu.sonora.ui.Accent
import ru.ruketsu.sonora.ui.Bg2
import ru.ruketsu.sonora.ui.Heading
import ru.ruketsu.sonora.ui.LocalPalette
import ru.ruketsu.sonora.ui.Muted
import ru.ruketsu.sonora.ui.OnAccent
import ru.ruketsu.sonora.ui.PixelCat
import ru.ruketsu.sonora.ui.PlayButton
import ru.ruketsu.sonora.ui.Prefs
import ru.ruketsu.sonora.ui.SceneThumb
import ru.ruketsu.sonora.ui.rounded
import ru.ruketsu.sonora.ui.themeLine

private fun color(s: String) = Color(android.graphics.Color.parseColor(s))

/** Выбор темы: тема открыта во весь экран, снизу лента остальных. */
@Composable
fun ThemeScreen() {
    val ui by Prefs.ui.collectAsState()
    val cat by Prefs.cat.collectAsState()
    val playing by PlayerHub.playing.collectAsState()
    val p = LocalPalette.current
    val t = p.def
    val dark = isSystemInDarkTheme()
    val list = rememberLazyListState(Prefs.themes.indexOf(t).coerceAtLeast(1) - 1)
    LaunchedEffect(t.id) { list.animateScrollToItem((Prefs.themes.indexOf(t) - 1).coerceAtLeast(0)) }

    Column(Modifier.fillMaxSize()) {
        Box(Modifier.weight(1f).fillMaxWidth(), Alignment.TopCenter) {
            ThemeBack(listOf(Accent), playing) { if (cat.wave) PixelCat(63.dp, live = true) }
            Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                PageBar("Оформление")
                Box(Modifier.height(44.dp), Alignment.Center) {
                    if (t.day != null && t.night != null) Row(Modifier.clip(rounded(14.dp)).background(Bg2).themeLine(rounded(14.dp)).padding(4.dp)) {
                        Prefs.MODES.forEach { (id, name) ->
                            Box(
                                Modifier.clip(rounded(10.dp)).background(if (ui.mode == id) Accent else Color.Transparent).clickable { Prefs.setUi(ui.copy(mode = id)) }.padding(horizontal = 14.dp, vertical = 8.dp),
                            ) { Text(name, color = if (ui.mode == id) OnAccent else Muted, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 1) }
                        }
                    } else Text("Эта тема всегда ${if (p.light) "светлая" else "тёмная"}", color = Muted, fontSize = 13.sp)
                }
                Column(Modifier.padding(top = 18.dp, start = 32.dp, end = 32.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    PlayButton(64.dp, true, { if (PlayerHub.current.value != null) PlayerHub.toggle() }) { ink ->
                        Icon(if (playing) Icons.Default.Pause else Icons.Default.PlayArrow, if (playing) "Пауза" else "Слушать", tint = ink, modifier = Modifier.size(34.dp))
                    }
                    Heading(t.name, 25.sp, Modifier.padding(top = 12.dp))
                    Text(t.desc, color = Muted, fontSize = 13.sp, lineHeight = 17.sp, textAlign = TextAlign.Center)
                    if (p.look.accent == null) Row(Modifier.padding(top = 10.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Prefs.ACCENTS.forEach { a ->
                            val on = ui.accent == a.id
                            Box(
                                Modifier.size(32.dp).clip(CircleShape).background(Color(a.color)).border(if (on) 3.dp else 0.dp, if (on) p.text else Color.Transparent, CircleShape)
                                    .clickable(onClickLabel = a.name) { Prefs.setUi(ui.copy(accent = a.id)) },
                                Alignment.Center,
                            ) { if (on) Icon(Icons.Default.Check, a.name, tint = Color.White, modifier = Modifier.size(16.dp)) }
                        }
                    }
                }
            }
        }
        Box(Modifier.fillMaxWidth().height(t.bw.dp).background(p.line))
        LazyRow(Modifier.fillMaxWidth().background(Bg2), list, PaddingValues(16.dp, 12.dp, 16.dp, 10.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            itemsIndexed(Prefs.themes) { _, x ->
                val look = x.look(x.light(ui.mode, dark))
                val on = x.id == t.id
                val shape = RoundedCornerShape(14.dp * x.r)
                Column(Modifier.width(104.dp).clickable { Prefs.setUi(ui.copy(theme = x.id)) }, horizontalAlignment = Alignment.CenterHorizontally) {
                    Box(
                        Modifier.fillMaxWidth().height(124.dp).border(if (on) 3.dp else 1.dp, if (on) Accent else p.line, shape).padding(if (on) 5.dp else 1.dp).clip(shape).background(color(look.bg)),
                        Alignment.TopCenter,
                    ) {
                        SceneThumb(x, look, Modifier.matchParentSize())
                        Box(
                            Modifier.padding(top = 18.dp).size(24.dp).clip(RoundedCornerShape(x.playR)).background(color(look.play ?: if (look === x.day) "#121018" else "#ffffff")),
                            Alignment.Center,
                        ) { Icon(Icons.Default.PlayArrow, null, tint = color(look.playInk ?: if (look === x.day) "#ffffff" else "#121018"), modifier = Modifier.size(15.dp)) }
                    }
                    Text(x.name, fontSize = 11.5.sp, letterSpacing = 0.sp, lineHeight = 14.sp, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis, fontWeight = if (on) FontWeight.Bold else FontWeight.Normal, modifier = Modifier.padding(top = 6.dp))
                }
            }
        }
    }
}
