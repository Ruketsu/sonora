package ru.ruketsu.sonora.ui

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import ru.ruketsu.sonora.data.Local
import ru.ruketsu.sonora.data.Ym

/**
 * Оформление: тема, её день или ночь (day|night|system), акцент, масштаб. Те же ключи, что на ПК.
 * `snow` — живая сцена темы (раньше — снег и лепестки, отсюда имя). Пустой `mode` — настройки до 0.9.
 */
@Serializable
data class UiPrefs(val theme: String = "plain", val mode: String = "", val accent: String = "violet", val scale: Float = 0f, val snow: Boolean = true)

@Serializable
data class CatPrefs(
    val style: String = "cat",
    val color: String = "violet",
    val emotion: String = "normal",
    val hat: String = "none",
    /** Открытое кодами и наградами, например "style:furry", "hat:top". */
    val unlocked: List<String> = emptyList(),
    /** Реагирует на музыку. */
    val live: Boolean = true,
    /** Сидит на волне главной. */
    val wave: Boolean = true,
)

// ---------- карты котиков из shared/cats.json ----------

@Serializable
data class CatPalette(val id: String, val name: String, val P: String, val L: String, val D: String, val O: String, val group: String = "")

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
    /** Группа в выборе: только у секретных. */
    val group: String = "",
    /** Открывается секретным кодом. */
    val locked: Boolean = false,
    /** Свои цвета — выбор цвета на него не действует. */
    val fixedColors: Boolean = false,
)

/** Секретный код: хранится только SHA-256, сам код в файле не лежит. */
@Serializable
data class SecretCode(val hash: String, val unlocks: List<String> = emptyList(), val title: String = "")

@Serializable
data class CatOption(
    val id: String,
    val name: String,
    val map: List<String> = emptyList(),
    /** На сколько строк ниже макушки (наушники, шлем). */
    val down: Int = 0,
    /** Награда: сколько часов музыки или ночей подряд нужно. */
    val hours: Int = 0,
    val nights: Int = 0,
    /** Название скрыто, пока не открыта. */
    val secret: Boolean = false,
) {
    val prize get() = hours > 0 || nights > 0
}

/** Во что превращается старый вид котика. */
@Serializable
data class CatMove(val style: String, val emotion: String? = null, val hat: String? = null)

@Serializable
data class CatsData(
    val fixed: Map<String, String>,
    val palettes: List<CatPalette>,
    val styles: List<CatStyle>,
    val emotions: List<CatOption> = emptyList(),
    val hats: List<CatOption> = emptyList(),
    val codes: List<SecretCode> = emptyList(),
    val moved: Map<String, CatMove> = emptyMap(),
    val movedEmotions: Map<String, String> = emptyMap(),
)

data class AccentOption(val id: String, val name: String, val color: Long)

/** Один вид темы, дневной или ночной — общий с ПК (shared/themes.json). */
@Serializable
data class ThemeLook(
    val bg: String,
    val bg2: String,
    val bg3: String,
    val line: String,
    val text: String,
    val muted: String,
    val accent2: String,
    /** Текст поверх акцента. */
    val on: String,
    /** Свой акцент: выбор акцента в такой теме не действует. */
    val accent: String? = null,
    /** Кнопка «Играть»: заливка и значок. Нет — как в «Простой». */
    val play: String? = null,
    val playInk: String? = null,
    val playLine: String? = null,
    /** Жёсткая тень под кнопкой или свечение. */
    val drop: String? = null,
    val glow: String? = null,
    /** Цвет под сценой: продолжает её низ за карточками станций. */
    val ground: String? = null,
    /** Краски сцены. */
    val sc: List<String>? = null,
)

@Serializable
data class ThemeDef(
    val id: String,
    val name: String,
    val desc: String,
    val scene: String,
    val day: ThemeLook? = null,
    val night: ThemeLook? = null,
    val font: String? = null,
    val fontK: Float = 1f,
    /** Множитель скруглений, толщина рамок, скругление кнопки «Играть» в процентах. */
    val r: Float = 1f,
    val bw: Float = 1f,
    val playR: Int = 50,
    val dropX: Int = 0,
) {
    /** День или ночь сейчас. Тема с одним видом всегда показывает его. */
    fun light(mode: String, systemDark: Boolean) = night == null || (day != null && (mode == "day" || (mode == "system" && !systemDark)))
    fun look(light: Boolean) = (if (light) day else night)!!
}

object Prefs {
    lateinit var themes: List<ThemeDef>
        private set
    val MODES = listOf("day" to "Светлая", "night" to "Тёмная", "system" to "Как в системе")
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
    /** 0 — «Авто»: подбирается по ширине экрана. */
    val SCALES = listOf(0f, 0.9f, 1f, 1.1f, 1.25f)

    /** Авто-масштаб: узкий телефон — мельче, планшет — крупнее. */
    fun autoScale(widthDp: Int): Float = (Math.round((widthDp / 411f).coerceIn(0.85f, 1.15f) * 20) / 20f)

    lateinit var cats: CatsData
        private set

    private val _ui = MutableStateFlow(UiPrefs(mode = "night"))
    val ui: StateFlow<UiPrefs> = _ui
    private val _cat = MutableStateFlow(CatPrefs())
    val cat: StateFlow<CatPrefs> = _cat

    fun init(context: Context) {
        cats = Ym.json.decodeFromString(context.assets.open("cats.json").bufferedReader().use { it.readText() })
        themes = Ym.json.decodeFromString(context.assets.open("themes.json").bufferedReader().use { it.readText() })
        Local.setting("ui_prefs")?.let { s -> runCatching { _ui.value = migrate(Ym.json.decodeFromString<UiPrefs>(s)) } }
        Local.setting("cat_prefs")?.let { s -> runCatching { _cat.value = migrate(Ym.json.decodeFromString<CatPrefs>(s)) } }
    }

    /** Старые темы: «Чёрная» осталась, остальные стали «Простой» — светлой или тёмной. */
    private fun migrate(p: UiPrefs): UiPrefs = when {
        p.mode.isNotEmpty() -> p
        p.theme == "oled" -> p.copy(theme = "black", mode = "night")
        p.theme == "system" -> p.copy(theme = "plain", mode = "system")
        else -> p.copy(theme = "plain", mode = if (p.theme in setOf("light", "sand", "lavender", "sakura")) "day" else "night")
    }

    private fun migrate(p: CatPrefs): CatPrefs {
        val emotion = cats.movedEmotions[p.emotion] ?: p.emotion
        val m = cats.moved[p.style] ?: return p.copy(emotion = emotion)
        return p.copy(style = m.style, emotion = if (emotion == "normal") m.emotion ?: emotion else emotion, hat = if (p.hat == "none") m.hat ?: p.hat else p.hat)
    }

    // ---------- шапки за музыку ----------

    private val _listened = MutableStateFlow(0L to 0)
    /** Наслушано: секунд и ночей подряд. */
    val listened: StateFlow<Pair<Long, Int>> = _listened
    private val _freshHats = MutableStateFlow<List<CatOption>>(emptyList())
    /** Только что открытые шапки — для уведомления. */
    val freshHats: StateFlow<List<CatOption>> = _freshHats
    fun hideFreshHats() { _freshHats.value = emptyList() }

    fun hatOpen(h: CatOption, p: CatPrefs = _cat.value) = !h.prize || opened("hat:${h.id}", p)

    /** «all» — код, открывающий сразу всё, в том числе то, что появится позже. */
    private fun opened(key: String, p: CatPrefs) = key in p.unlocked || "all" in p.unlocked

    /** Считает часы и открывает заработанные шапки. Открытое остаётся навсегда. */
    suspend fun checkHats() {
        val l = Local.listened() ?: return
        _listened.value = l
        val won = cats.hats.filter { h -> !hatOpen(h) && ((h.hours > 0 && l.first >= h.hours * 3600L) || (h.nights > 0 && l.second >= h.nights)) }
        if (won.isEmpty()) return
        setCat(_cat.value.let { p -> p.copy(unlocked = p.unlocked + won.map { "hat:${it.id}" }) })
        _freshHats.value += won
    }

    fun setUi(p: UiPrefs) {
        _ui.value = p
        Local.setSetting("ui_prefs", Ym.json.encodeToString(p))
    }

    fun styleAvailable(id: String, p: CatPrefs = _cat.value): Boolean {
        val s = cats.styles.firstOrNull { it.id == id } ?: return false
        return !s.locked || opened("style:$id", p)
    }

    /** Ввод секретного кода: название открытого или null, если такого кода нет. */
    fun redeem(code: String): String? {
        val clean = code.trim().uppercase()
        if (clean.isEmpty()) return null
        val hash = java.security.MessageDigest.getInstance("SHA-256").digest(clean.toByteArray()).joinToString("") { "%02x".format(it) }
        val hit = cats.codes.firstOrNull { it.hash == hash } ?: return null
        val p = _cat.value
        val style = hit.unlocks.firstOrNull { it.startsWith("style:") }?.removePrefix("style:")
        setCat(p.copy(unlocked = (p.unlocked + hit.unlocks).distinct(), style = style ?: p.style))
        return hit.title
    }

    fun setCat(p: CatPrefs) {
        _cat.value = p
        Local.setSetting("cat_prefs", Ym.json.encodeToString(p))
    }
}
