import { useEffect, useRef, useState } from "react";
import { listen } from "@tauri-apps/api/event";
import { api, errText, Track, TransferResult, Wanted } from "./api";
import { importList } from "./mylists";
import { findAnywhere } from "./player";
import { useVk } from "./vk";

/**
 * Перенос плейлиста в другой сервис: поиск каждого трека с прогрессом и итог.
 * `run` запускает перенос (Rust шлёт событие «transfer-progress»), `target` — куда переносим.
 */
export function TransferDialog({
  title,
  target,
  run,
  onClose,
}: {
  title: string;
  target: "VK" | "Яндекс" | "Sonora";
  run: (onProgress: (p: { done: number; total: number; found: number }) => void) => Promise<TransferResult>;
  onClose: () => void;
}) {
  const [prog, setProg] = useState({ done: 0, total: 0, found: 0 });
  const [res, setRes] = useState<TransferResult | null>(null);
  const [err, setErr] = useState<string | null>(null);
  const started = useRef(false);
  const open = useRef(true);
  const busy = !res && !err;
  const close = () => {
    open.current = false;
    if (busy) flash("Перенос продолжается в фоне — сообщу, когда закончится");
    onClose();
  };

  useEffect(() => {
    const un = listen<{ done: number; total: number; found: number }>("transfer-progress", (e) => setProg(e.payload));
    if (!started.current) {
      started.current = true;
      run(setProg)
        .then((r) => {
          setRes(r);
          if (!open.current) flash(r.added > 0 ? `«${title}» перенесён в ${target}: ${r.added} из ${r.total}` : `«${title}»: ни одного трека не нашлось в ${target}`);
        })
        .catch((e) => {
          setErr(errText(e));
          if (!open.current) flash(`Перенос «${title}» не удался: ${errText(e)}`);
        });
    }
    return () => void un.then((f) => f());
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, []);

  return (
    <div className="modal-bg" onClick={close}>
      <div className="modal" onClick={(e) => e.stopPropagation()}>
        <h2>Перенос в {target}</h2>
        <p className="muted">«{title}»</p>
        {busy && (
          <>
            <p>
              Ищу треки в {target}: {prog.done} из {prog.total || "…"} · найдено {prog.found}
            </p>
            <div className="upd-bar">
              <div style={{ width: `${prog.total ? (prog.done / prog.total) * 100 : 0}%` }} />
            </div>
            <p className="muted small">Можно закрыть окно — перенос продолжится, а по окончании появится сообщение.</p>
          </>
        )}
        {res && (
          <>
            <p>
              {res.added > 0 ? (
                <>
                  Готово: в {target} плейлист «{res.title}», перенесено <b>{res.added}</b> из {res.total}.
                </>
              ) : (
                <>Ни одного трека не нашлось в {target} — плейлист не создан.</>
              )}
            </p>
            {res.missing.length > 0 && (
              <details>
                <summary>Не нашлось в {target}: {res.missing.length}</summary>
                <ul className="small">
                  {res.missing.map((m, i) => (
                    <li key={i}>{m}</li>
                  ))}
                </ul>
              </details>
            )}
          </>
        )}
        {err && <p className="error-text">{err}</p>}
        <div className="toolbar" style={{ justifyContent: "flex-end", marginTop: 12 }}>
          <button className="btn" onClick={close}>
            {busy ? "Свернуть" : "Закрыть"}
          </button>
        </div>
      </div>
    </div>
  );
}

/** Короткое сообщение внизу окна (перенос идёт в фоне). */
function flash(text: string) {
  const el = document.createElement("div");
  el.className = "flash-msg";
  el.textContent = text;
  document.body.appendChild(el);
  setTimeout(() => el.classList.add("out"), 4500);
  setTimeout(() => el.remove(), 5000);
}

type Target = "sonora" | "yandex" | "vk";
const TARGETS = { sonora: "Sonora", yandex: "Яндекс", vk: "VK" } as const;

/** Каждый трек ищем во всех подключённых сервисах и складываем в плейлист Sonora. */
async function importToSonora(title: string, items: Wanted[], onProgress: (p: { done: number; total: number; found: number }) => void): Promise<TransferResult> {
  const found: (Track | null)[] = items.map(() => null);
  let next = 0;
  let done = 0;
  let failures = 0;
  // По три сразу: заметно быстрее, а сервисы не считают это перебором.
  await Promise.all(
    [0, 1, 2].map(async () => {
      while (next < items.length) {
        const i = next++;
        const w = items[i];
        const r = await findAnywhere(w.artist, w.title, w.durationMs ?? 0);
        found[i] = r.track;
        if (!r.track && r.failed) failures++;
        onProgress({ done: ++done, total: items.length, found: found.filter(Boolean).length });
      }
    }),
  );
  const tracks = [...new Map(found.filter((t): t is Track => !!t).map((t) => [t.id, t])).values()];
  if (!tracks.length && failures) throw new Error("Сервисы не отвечают — проверьте интернет и попробуйте ещё раз");
  if (tracks.length) await importList(title, tracks);
  return { title, total: items.length, added: tracks.length, missing: items.filter((_, i) => !found[i]).map((w) => `${w.artist} — ${w.title}`) };
}

/** Импорт публичного плейлиста или альбома по ссылке Spotify или Apple Music — в Sonora, Яндекс или VK. */
export function LinkImportDialog({ defaultTarget, yandex = true, onClose }: { defaultTarget: Target; yandex?: boolean; onClose: () => void }) {
  const vk = !!useVk().user;
  const [url, setUrl] = useState("");
  const [busy, setBusy] = useState(false);
  const [err, setErr] = useState<string | null>(null);
  const [list, setList] = useState<{ title: string; items: Wanted[] } | null>(null);
  const [target, setTarget] = useState<Target>(defaultTarget);
  const [go, setGo] = useState(false);

  if (go && list)
    return (
      <TransferDialog
        title={list.title}
        target={TARGETS[target]}
        run={(p) => (target === "sonora" ? importToSonora(list.title, list.items, p) : api.importTracks(target, list.title, list.items))}
        onClose={onClose}
      />
    );

  const read = async () => {
    setBusy(true);
    setErr(null);
    try {
      setList(await api.linkRead(url));
    } catch (e) {
      setErr(errText(e));
    } finally {
      setBusy(false);
    }
  };

  return (
    <div className="modal-bg" onClick={() => !busy && onClose()}>
      <div className="modal" onClick={(e) => e.stopPropagation()}>
        <h2>Импорт по ссылке</h2>
        <p className="muted small">Вставьте ссылку на публичный плейлист или альбом Spotify или Apple Music. Входить туда не нужно. Из Spotify берутся первые 100 треков; очень длинные плейлисты Apple Music тоже приходят не целиком.</p>
        <div className="toolbar">
          <input
            className="filter"
            autoFocus
            placeholder="open.spotify.com/… или music.apple.com/…"
            value={url}
            onChange={(e) => {
              setUrl(e.target.value);
              setList(null);
            }}
            onKeyDown={(e) => e.key === "Enter" && url.trim() && void read()}
          />
          <button className="btn" disabled={!url.trim() || busy} onClick={() => void read()}>
            {busy ? "Читаю…" : "Найти"}
          </button>
        </div>
        {list && (
          <>
            <p>
              «{list.title}» — треков: {list.items.length}. Куда перенести?
            </p>
            <div className="seg">
              {(["sonora", ...(yandex ? ["yandex"] : []), ...(vk ? ["vk"] : [])] as Target[]).map((k) => (
                <button key={k} className={target === k ? "on" : ""} onClick={() => setTarget(k)}>
                  {TARGETS[k]}
                </button>
              ))}
            </div>
            {target === "sonora" && <p className="muted small">Плейлист на этом устройстве. Треки ищутся во всех подключённых сервисах и в SoundCloud.</p>}
          </>
        )}
        {err && <p className="error-text">{err}</p>}
        <div className="toolbar" style={{ justifyContent: "flex-end", marginTop: 12 }}>
          <button className="btn" onClick={onClose} disabled={busy}>
            Отмена
          </button>
          <button className="btn primary" disabled={!list || !list.items.length} onClick={() => setGo(true)}>
            Перенести
          </button>
        </div>
      </div>
    </div>
  );
}
