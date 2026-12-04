package ru.ruketsu.sonora.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay

// Тот же пиксельный котик, что на ПК (desktop/src/Cat.tsx): карта 20×18.
private val MAP = listOf(
    "..OO.......OO.......",
    ".OKPO.....OPKO......",
    ".OKKPOOOOOPKKO......",
    "OPPPPPPPPPPPPPO.....",
    "OPLLPPPPPPPLLPO.....",
    "OPPPPPPPPPPPPPO.....",
    "OPPPPPPPPPPPPPO.....",
    "OPPPPPPPPPPPPPO.....",
    "OKKPPPPNPPPPKKO.....",
    "OPPPPPOPOPPPPPO.....",
    ".OPPPPPOPPPPPO......",
    "..OOPPPPPPPOO.......",
    ".OPPWWWWWWWPPO....OO",
    ".OPPWWWWWWWPPO...OPO",
    ".OPPPWWWWWPPPO..OPO.",
    ".OPPPPPPPPPPPOOOPO..",
    ".OPDDPPPPPDDPPPPO...",
    "..OOOOOOOOOOOOOO....",
)

private val COLORS = mapOf(
    'O' to Color(0xFF4A3A8F),
    'P' to Color(0xFF8B6CFF),
    'L' to Color(0xFFB3A0FF),
    'D' to Color(0xFF6C4FE6),
    'K' to Color(0xFFF6A5C0),
    'N' to Color(0xFFFF7AA2),
    'W' to Color(0xFFEFE9FF),
)

private val EYE = Color(0xFF1A1430)

/** Пиксельный фиолетовый котик; моргает раз в несколько секунд. */
@Composable
fun PixelCat(size: Dp = 96.dp, modifier: Modifier = Modifier) {
    var blink by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        while (true) {
            delay(3800)
            blink = true
            delay(160)
            blink = false
        }
    }
    Canvas(modifier.size(size, size * 18f / 20f)) {
        val px = this.size.width / 20f
        val cell = Size(px + 0.5f, px + 0.5f) // +0.5 — без щелей между пикселями
        MAP.forEachIndexed { y, row ->
            row.forEachIndexed { x, c ->
                COLORS[c]?.let { drawRect(it, Offset(x * px, y * px), cell) }
            }
        }
        fun dot(x: Int, y: Int, color: Color) = drawRect(color, Offset(x * px, y * px), cell)
        if (blink) {
            listOf(3, 4, 10, 11).forEach { dot(it, 7, EYE) }
        } else {
            dot(3, 6, Color.White); dot(4, 6, EYE); dot(3, 7, EYE); dot(4, 7, EYE)
            dot(10, 6, Color.White); dot(11, 6, EYE); dot(10, 7, EYE); dot(11, 7, EYE)
        }
    }
}
