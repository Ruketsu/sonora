import { useEffect, useState } from "react";
import { listen } from "@tauri-apps/api/event";
import { api, errText, TransferResult } from "./api";

/** Перенос плейлиста Яндекса в новый плейлист VK: поиск каждого трека с прогрессом. */
export function TransferDialog({ owner, kind, title, onClose }: { owner: string; kind: string; title: string; onClose: () => void }) {
  const [prog, setProg] = useState({ done: 0, total: 0, found: 0 });
  const [res, setRes] = useState<TransferResult | null>(null);
  const [err, setErr] = useState<string | null>(null);
  const busy = !res && !err;

  useEffect(() => {
    const un = listen<{ done: number; total: number; found: number }>("transfer-progress", (e) => setProg(e.payload));
    api
      .transferToVk(owner, kind)
      .then(setRes)
      .catch((e) => setErr(errText(e)));
    return () => void un.then((f) => f());
  }, [owner, kind]);

  return (
    <div className="modal-bg" onClick={() => !busy && onClose()}>
      <div className="modal" onClick={(e) => e.stopPropagation()}>
        <h2>Перенос в VK</h2>
        <p className="muted">«{title}»</p>
        {busy && (
          <>
            <p>
              Ищу треки в VK: {prog.done} из {prog.total || "…"} · найдено {prog.found}
            </p>
            <div className="upd-bar">
              <div style={{ width: `${prog.total ? (prog.done / prog.total) * 100 : 0}%` }} />
            </div>
            <p className="muted small">VK ограничивает частоту запросов, поэтому большой плейлист переносится несколько минут.</p>
          </>
        )}
        {res && (
          <>
            <p>
              {res.added > 0 ? (
                <>
                  Готово: в VK создан плейлист «{res.title}», перенесено <b>{res.added}</b> из {res.total}.
                </>
              ) : (
                <>Ни одного трека не нашлось в VK — плейлист не создан.</>
              )}
            </p>
            {res.missing.length > 0 && (
              <details>
                <summary>Не нашлось в VK: {res.missing.length}</summary>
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
          <button className="btn" disabled={busy} onClick={onClose}>
            Закрыть
          </button>
        </div>
      </div>
    </div>
  );
}
