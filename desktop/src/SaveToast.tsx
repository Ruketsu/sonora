import { useEffect } from "react";
import { clearNotice, showFile, useDownloads } from "./downloads";
import { Icon } from "./components";
import { useNav } from "./nav";

/** Плашка «Сохранено на компьютер»: куда лёг файл и кнопка, чтобы его открыть. */
export function SaveToast() {
  const { notice } = useDownloads();
  const nav = useNav();
  useEffect(() => {
    if (!notice) return;
    const t = setTimeout(clearNotice, notice.fix ? 15_000 : 8_000);
    return () => clearTimeout(t);
  }, [notice]);
  if (!notice) return null;
  return (
    <div className="update-toast save-toast" role="status">
      <Icon name={notice.fix ? "close" : "check"} size={18} />
      <div className="grow">
        <b>{notice.title}</b>
        <div className="muted small save-path" title={notice.text}>{notice.text}</div>
      </div>
      {notice.show && (
        <button className="btn" onClick={() => { showFile(notice.show!); clearNotice(); }}>
          Показать
        </button>
      )}
      {notice.fix && (
        <button className="btn" onClick={() => { nav.go({ name: "settings", sec: "downloads" }); clearNotice(); }}>
          Настройки
        </button>
      )}
      <button className="icon-btn" onClick={clearNotice} title="Закрыть">✕</button>
    </div>
  );
}
