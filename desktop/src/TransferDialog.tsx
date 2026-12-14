import { useEffect, useRef, useState } from "react";
import { listen } from "@tauri-apps/api/event";
import { api, errText, TransferResult, Wanted } from "./api";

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
  target: "VK" | "Яндекс";
  run: () => Promise<TransferResult>;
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
      run()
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

/** Импорт публичного плейлиста или альбома Spotify по ссылке — в Яндекс или VK. */
export function SpotifyImportDialog({ defaultTarget, onClose }: { defaultTarget: "yandex" | "vk"; onClose: () => void }) {
  const [url, setUrl] = useState("");
  const [busy, setBusy] = useState(false);
  const [err, setErr] = useState<string | null>(null);
  const [list, setList] = useState<{ title: string; items: Wanted[] } | null>(null);
  const [target, setTarget] = useState(defaultTarget);
  const [go, setGo] = useState(false);

  if (go && list)
    return (
      <TransferDialog
        title={list.title}
        target={target === "vk" ? "VK" : "Яндекс"}
        run={() => api.importTracks(target, list.title, list.items)}
        onClose={onClose}
      />
    );

  const read = async () => {
    setBusy(true);
    setErr(null);
    try {
      setList(await api.spotifyRead(url));
    } catch (e) {
      setErr(errText(e));
    } finally {
      setBusy(false);
    }
  };

  return (
    <div className="modal-bg" onClick={() => !busy && onClose()}>
      <div className="modal" onClick={(e) => e.stopPropagation()}>
        <h2>Импорт из Spotify</h2>
        <p className="muted small">Вставьте ссылку на публичный плейлист или альбом Spotify. Входить в Spotify не нужно; берутся первые 100 треков.</p>
        <div className="toolbar">
          <input
            className="filter"
            autoFocus
            placeholder="https://open.spotify.com/playlist/…"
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
              «{list.title}» — {list.items.length} треков. Куда перенести?
            </p>
            <div className="seg">
              <button className={target === "yandex" ? "on" : ""} onClick={() => setTarget("yandex")}>
                Яндекс Музыка
              </button>
              <button className={target === "vk" ? "on" : ""} onClick={() => setTarget("vk")}>
                VK Музыка
              </button>
            </div>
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
