import { ReactNode, useEffect, useState } from "react";
import { getVersion } from "@tauri-apps/api/app";
import { check } from "@tauri-apps/plugin-updater";
import { errText } from "./api";
import { QUALITIES, setAudioPrefs, useAudioPrefs } from "./audioFx";
import { isAutoDownload, setAutoDownload } from "./autodl";
import { Cat } from "./Cat";
import { FilterInput, Icon } from "./components";
import { setDiscordOn, useDiscordOn } from "./discord";
import { useNav } from "./nav";
import { useMiniOn, useHotkeys } from "./remote";
import { autoScale, SCALES, setUiPrefs, themeDef, useUiPrefs } from "./theme";
import { autoCheckOn, lastChecked, markChecked, setAutoCheck, setPendingInstall } from "./updates";
import { YandexAccountInfo } from "./SettingsView";
import { redeemCode } from "./catPrefs";
import { api } from "./api";
import { useVk } from "./vk";
import { useSc } from "./sc";
import { useSp } from "./sp";
import { useBlocked } from "./blocked";

/** Строка настроек: значок, название, подпись, справа — значение, переключатель или «›». */
function Row({ icon, color, title, sub, value, right, onClick }: { icon: ReactNode; color: string; title: string; sub?: string; value?: string; right?: ReactNode; onClick?: () => void }) {
  return (
    <div className={"srow" + (onClick ? " link" : "")} onClick={onClick} role={onClick ? "button" : undefined}>
      <span className="sico" style={{ background: color }}>
        {icon}
      </span>
      <div className="stxt">
        <b>{title}</b>
        {sub && <small>{sub}</small>}
      </div>
      {value && <span className="sval">{value}</span>}
      {right}
      {onClick && !right && <Icon name="chevron" size={16} />}
    </div>
  );
}

function Toggle({ on, onChange }: { on: boolean; onChange: (v: boolean) => void }) {
  return (
    <button
      className={"tgl" + (on ? " on" : "")}
      onClick={(e) => {
        e.stopPropagation();
        onChange(!on);
      }}
      aria-pressed={on}
    />
  );
}

/** Главная настроек: группы строк в две колонки, как в макете. Строка открывает подробный раздел. */
/** Строка ввода секретного кода прямо в списке настроек: скрытые питомцы и другие фишки. */
function CodeRow() {
  const [code, setCode] = useState("");
  const [msg, setMsg] = useState<{ ok: boolean; text: string } | null>(null);
  const submit = async () => {
    const title = await redeemCode(code);
    setMsg(title ? { ok: true, text: `Открыто: ${title}` } : { ok: false, text: "Такого кода нет" });
    if (title) setCode("");
  };
  return (
    <div className="srow code-row">
      <span className="sico" style={{ background: "#8a2e5a" }}>
        <b>#</b>
      </span>
      <div className="stxt">
        <b>Секретный код</b>
        <input
          className="code-input"
          placeholder="Введите код"
          value={code}
          onChange={(e) => {
            setCode(e.target.value);
            setMsg(null);
          }}
          onKeyDown={(e) => e.key === "Enter" && code.trim() && void submit()}
        />
        {msg && <small className={msg.ok ? "ok-text" : "error-text"}>{msg.text}</small>}
      </div>
      <button className="btn small-btn" disabled={!code.trim()} onClick={() => void submit()}>
        ОК
      </button>
    </div>
  );
}

export function SettingsHome({ yandex }: { yandex: YandexAccountInfo }) {
  const nav = useNav();
  const vk = useVk();
  const sc = useSc();
  const sp = useSp();
  const audio = useAudioPrefs();
  const blocked = useBlocked();
  const never = blocked.tracks.length + blocked.artists.length;
  const ui = useUiPrefs();
  const discord = useDiscordOn();
  const hk = useHotkeys();
  const mini = useMiniOn();
  const [auto, setAuto] = useState(false);
  const [version, setVersion] = useState("");
  const [autoUpd, setAutoUpd] = useState(autoCheckOn());
  const [upd, setUpd] = useState<string | null>(null);
  const [busy, setBusy] = useState(false);
  const [q, setQ] = useState("");

  useEffect(() => {
    getVersion().then(setVersion).catch(() => {});
    isAutoDownload().then(setAuto);
  }, []);

  const go = (sec: string) => nav.go({ name: "settings", sec });
  const vkName = vk.user ? `${vk.user.first_name} ${vk.user.last_name}`.trim() : null;
  const theme = themeDef(ui.theme).name;
  const quality = QUALITIES.find((x) => x.kbps === (audio.quality ?? 0))?.name ?? "Высокое";
  const checked = lastChecked();
  const when = checked
    ? new Date(checked).toDateString() === new Date().toDateString()
      ? "сегодня в " + new Date(checked).toLocaleTimeString("ru", { hour: "2-digit", minute: "2-digit" })
      : new Date(checked).toLocaleDateString("ru", { day: "numeric", month: "long" })
    : "ещё не проверяли";

  const checkNow = async () => {
    setBusy(true);
    setUpd(null);
    try {
      const u = await check();
      markChecked();
      if (u) {
        setPendingInstall(u);
        go("about");
      } else setUpd("Установлена последняя версия");
    } catch (e) {
      setUpd("Не удалось проверить: " + errText(e));
    } finally {
      setBusy(false);
    }
  };

  // Поиск по строкам: показываем только подходящие.
  const f = q.trim().toLowerCase();
  const has = (...words: string[]) => !f || words.join(" ").toLowerCase().includes(f);

  const groups: { title: string; rows: ReactNode[] }[] = [
    {
      title: "Аккаунты",
      rows: [
        has("яндекс музыка аккаунт вход выход плюс") && (
          <Row key="ya" icon={<b className="ya">Я</b>} color="#3d3414" title="Яндекс Музыка" sub={yandex.name ? `${yandex.name} · ${yandex.plus ? "Плюс активен" : "без Плюса"}` : "не подключена"} onClick={() => go("accounts")} />
        ),
        has("soundcloud саундклауд аккаунт профиль") && <Row key="sc" icon={<b className="sc">SC</b>} color="#4a2410" title="SoundCloud" sub={sc.user?.name ?? "не подключён"} onClick={() => go("accounts")} />,
        has("spotify спотифай аккаунт вход выход premium премиум") && (
          <Row key="sp" icon={<b className="sp">SP</b>} color="#12351f" title="Spotify" sub={sp.user ? `${sp.user.name} · ${sp.user.premium ? "Premium" : "бесплатный"}` : "не подключён"} onClick={() => (sp.user ? go("accounts") : nav.go({ name: "sp" }))} />
        ),
        has("vk вк аккаунт вход выход") && <Row key="vk" icon={<b className="vk">VK</b>} color="#16233d" title="VK Музыка" sub={vkName ?? "не подключена"} onClick={() => go("accounts")} />,
      ],
    },
    {
      title: "Звук",
      rows: [
        has("эквалайзер переход кроссфейд пресет") && (
          <Row key="eq" icon={<Icon name="eq" size={16} />} color="#7a5cff" title="Эквалайзер и переход" sub={`${audio.eqOn ? audio.preset : "выкл"} · ${audio.crossfade ? audio.crossfade + " с" : "без перехода"}`} onClick={() => go("sound")} />
        ),
        has("качество битрейт трафик") && <Row key="q" icon={<Icon name="music" size={16} />} color="#3d6fd6" title="Качество потока" value={quality} onClick={() => go("sound")} />,
        has("волна после трека поиск") && (
          <Row key="w" icon={<Icon name="radio" size={16} />} color="#c9437a" title="Волна после трека" sub="Трек из поиска доиграл — дальше похожие" right={<Toggle on={audio.autoWave !== false} onChange={(v) => setAudioPrefs({ autoWave: v })} />} />
        ),
        has("одинаковая громкость выравнивание нормализация тихо громко") && (
          <Row key="norm" icon={<Icon name="volume" size={16} />} color="#2f7d9e" title="Одинаковая громкость" sub="Тихие и громкие треки звучат ровно" right={<Toggle on={!!audio.norm} onChange={(v) => setAudioPrefs({ norm: v })} />} />
        ),
        has("не ставить волна заблокированные исполнитель трек скрыть") && (
          <Row key="never" icon={<Icon name="ban" size={16} />} color="#8a3d3d" title="Не ставить в волне" value={never ? String(never) : "пусто"} onClick={() => go("never")} />
        ),
      ],
    },
    {
      title: "Приложение",
      rows: [
        has("оформление тема цвет акцент светлая тёмная чёрная белая") && <Row key="look" icon={<Icon name="settings" size={16} />} color="#c9a23d" title="Оформление" value={theme} onClick={() => go("look")} />,
        has("живая сцена анимация темы движение") && (
          <Row key="live" icon={<Icon name="radio" size={16} />} color="#6b3fd6" title="Живая сцена" sub="Картинка темы двигается, пока играет музыка" right={<Toggle on={ui.snow !== false} onChange={(v) => setUiPrefs({ snow: v })} />} />
        ),
        has("размер интерфейса масштаб крупнее мельче") && (
          <Row
            key="scale"
            icon={<Icon name="grid" size={16} />}
            color="#4a5568"
            title="Размер интерфейса"
            right={
              <select className="scale-sel" value={ui.scale} onChange={(e) => setUiPrefs({ scale: +e.target.value })}>
                {SCALES.map((s) => (
                  <option key={s} value={s}>
                    {s ? `${Math.round(s * 100)}%` : `Авто (${Math.round(autoScale() * 100)}%)`}
                  </option>
                ))}
              </select>
            }
          />
        ),
        has("питомец котик") && (
          <Row key="pet" icon={<Cat size={22} />} color="#2a2140" title="Питомец" sub="Вид, цвет и эмоции" onClick={() => go("pet")} />
        ),
        has("секретный код коды фишки питомец") && <CodeRow key="code" />,
        has("горячие клавиши мини-плеер") && (
          <Row key="hk" icon={<Icon name="queue" size={16} />} color="#3a7d4a" title="Горячие клавиши и мини-плеер" sub={`${hk === "off" ? "клавиши выкл" : "клавиши вкл"} · ${mini ? "мини вкл" : "мини выкл"}`} onClick={() => go("keys")} />
        ),
        has("discord дискорд статус") && (
          <Row key="ds" icon={<Icon name="user" size={16} />} color="#5865f2" title="Статус в Discord" sub="«Слушает: трек — исполнитель»" right={<Toggle on={discord} onChange={setDiscordOn} />} />
        ),
        has("загрузки скачивание автоскачивание") && (
          <Row
            key="dl"
            icon={<Icon name="download" size={16} />}
            color="#2f9e8f"
            title="Автоскачивание лайков"
            sub="Новые лайки сразу на диск"
            right={
              <Toggle
                on={auto}
                onChange={async (v) => {
                  const ids = v ? await api.likedIds().catch(() => [] as string[]) : [];
                  await setAutoDownload(v, ids);
                  setAuto(v);
                }}
              />
            }
          />
        ),
        has("загрузки папка имя файла теги обложка скачанное") && <Row key="dls" icon={<Icon name="folder" size={16} />} color="#4a5568" title="Загрузки" sub="Папка, имена файлов, теги" onClick={() => go("downloads")} />,
      ],
    },
    {
      title: "Обновления",
      rows: [
        has("обновление версия о приложении") && (
          <Row
            key="ver"
            icon={<Icon name="download" size={16} />}
            color="#3d6fd6"
            title={`Версия ${version}`}
            sub={upd ?? `Проверено ${when}`}
            right={
              <button className="btn primary small-btn" disabled={busy} onClick={checkNow}>
                {busy ? "Проверяю…" : "Проверить"}
              </button>
            }
          />
        ),
        has("обновление автопроверка") && (
          <Row
            key="auto"
            icon={<Icon name="timer" size={16} />}
            color="#2f9e8f"
            title="Проверять при запуске"
            right={
              <Toggle
                on={autoUpd}
                onChange={(v) => {
                  setAutoCheck(v);
                  setAutoUpd(v);
                }}
              />
            }
          />
        ),
        has("о приложении журнал изменения") && <Row key="about" icon={<Icon name="more" size={16} />} color="#4a5568" title="О приложении" sub="Что нового, ссылки" onClick={() => go("about")} />,
      ],
    },
  ];
  const visible = groups.map((g) => ({ ...g, rows: g.rows.filter(Boolean) })).filter((g) => g.rows.length);
  const half = Math.ceil(visible.length / 2);

  return (
    <div className="page settings-home">
      <div className="page-head">
        <h1 className="page-title">Настройки</h1>
        <FilterInput className="filter" placeholder="Найти настройку" value={q} onChange={setQ} />
      </div>
      {visible.length ? (
        <div className="sgrid">
          {[visible.slice(0, half), visible.slice(half)].map((col, i) => (
            <div key={i} className="scol">
              {col.map((g) => (
                <section key={g.title}>
                  <h4 className="sgroup-title">{g.title}</h4>
                  <div className="sbox">{g.rows}</div>
                </section>
              ))}
            </div>
          ))}
        </div>
      ) : (
        <div className="empty">Ничего не нашлось</div>
      )}
    </div>
  );
}
