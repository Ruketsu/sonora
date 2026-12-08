package ru.ruketsu.sonora.ui

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import ru.ruketsu.sonora.data.Local
import ru.ruketsu.sonora.data.Ym

/** Оформление: тема (dark|light|oled|system), акцент, масштаб. Те же ключи, что на ПК. */
@Serializable
data class UiPrefs(val theme: String = "dark", val accent: String = "violet", val scale: Float = 1f, val snow: Boolean = true)

@Serializable
data class CatPrefs(val style: String = "sit", val color: String = "violet", val emotion: String = "normal", val hat: String = "none")

// ---------- карты котиков из shared/cats.json ----------

@Serializable
data class CatPalette(val id: String, val name: String, val P: String, val L: String, val D: String, val O: String)

@Serializable
data class CatStyle(
    val id: String,
    val name: String,
    val map: List<String>,
    val eyes: List<List<kotlinx.serialization.json.JsonPrimitive>> = emptyList(),
    val blink: List<List<Int>> = emptyList(),
    /** Макушка: центр по x и верхняя строка головы — туда садится шапка. */
    val head: List<Int> = emptyList(),
    /** Пиксели эмоций поверх глаз: id эмоции → [[x, y, "цвет"]]. */
    val faces: Map<String, List<List<kotlinx.serialization.json.JsonPrimitive>>> = emptyMap(),
)

@Serializable
data class CatOption(val id: String, val name: String, val map: List<String> = emptyList())

@Serializable
data class CatsData(
    val fixed: Map<String, String>,
    val palettes: List<CatPalette>,
    val styles: List<CatStyle>,
    val emotions: List<CatOption> = emptyList(),
    val hats: List<CatOption> = emptyList(),
)

data class AccentOption(val id: String, val name: String, val color: Long)

/** Палитра темы — общая с ПК (shared/themes.json). */
@Serializable
data class ThemeDef(
    val id: String,
    val name: String,
    val light: Boolean = false,
    val bg: String,
    val bg2: String,
    val bg3: String,
    val line: String,
    val text: String,
    val muted: String,
    val accent2: String,
    val accent: String? = null,
    val snow: Boolean = false,
)

object Prefs {
    lateinit var themes: List<ThemeDef>
        private set
    val THEMES get() = themes.map { it.id to it.name } + ("system" to "Как в системе")
    fun theme(id: String) = themes.firstOrNull { it.id == id } ?: themes.first()
    val ACCENTS = listOf(
        AccentOption("violet", "Фиолетовый", 0xFF8B6CFF),
        AccentOption("blue", "Синий", 0xFF4F8CFF),
        AccentOption("teal", "Бирюзовый", 0xFF22B8B0),
        AccentOption("pink", "Розовый", 0xFFFF5FA2),
        AccentOption("orange", "Оранжевый", 0xFFFF8A3D),
        AccentOption("green", "Зелёный", 0xFF36C26B),
        AccentOption("red", "Красный", 0xFFFF4F6A),
    )
    val SCALES = listOf(0.9f, 1f, 1.1f, 1.25f)

    lateinit var cats: CatsData
        private set

    private val _ui = MutableStateFlow(UiPrefs())
    val ui: StateFlow<UiPrefs> = _ui
    private val _cat = MutableStateFlow(CatPrefs())
    val cat: StateFlow<CatPrefs> = _cat

    fun init(context: Context) {
        cats = Ym.json.decodeFromString(context.assets.open("cats.json").bufferedReader().use { it.readText() })
        themes = Ym.json.decodeFromString(context.assets.open("themes.json").bufferedReader().use { it.readText() })
        Local.setting("ui_prefs")?.let { s -> runCatching { _ui.value = Ym.json.decodeFromString(s) } }
        Local.setting("cat_prefs")?.let { s -> runCatching { _cat.value = Ym.json.decodeFromString(s) } }
    }

    fun setUi(p: UiPrefs) {
        _ui.value = p
        Local.setSetting("ui_prefs", Ym.json.encodeToString(p))
    }

    fun setCat(p: CatPrefs) {
        _cat.value = p
        Local.setSetting("cat_prefs", Ym.json.encodeToString(p))
    }
}
