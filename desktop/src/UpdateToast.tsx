import { useEffect, useState } from "react";
import { Update } from "@tauri-apps/plugin-updater";
import { Icon } from "./components";
import { useNav } from "./nav";
import { checkIfDue, setPendingInstall } from "./updates";

/**
 * Ненавязчивое уведомление о новой версии: в углу окна, закрывается крестиком,
 * само исчезает через 15 секунд и ничего не ставит без нажатия «Обновить».
 */
export function UpdateToast() {
  const nav = useNav();
  const [u, setU] = useState<Update | null>(null);
  const [left, setLeft] = useState(false);

  useEffect(() => {
    const run = () => void checkIfDue().then((x) => x && setU(x));
    const first = setTimeout(run, 5_000); // не мешаем запуску
    const t = setInterval(run, 30 * 60 * 1000); // повтор, если не было сети или прошли сутки
    return () => {
      clearTimeout(first);
      clearInterval(t);
    };
  }, []);

  useEffect(() => {
    if (!u) return;
    setLeft(false);
    const t = setTimeout(() => setLeft(true), 15_000);
    return () => clearTimeout(t);
  }, [u]);

  if (!u || left) return null;
  const close = () => {
    localStorage.setItem("update_dismissed", u.version);
    setU(null);
  };
  return (
    <div className="update-toast" role="status">
      <Icon name="download" size={18} />
      <span>
        Доступна Sonora <b>{u.version}</b>
      </span>
      <button
        className="btn primary"
        onClick={() => {
          setPendingInstall(u);
          setU(null);
          nav.go({ name: "settings" });
        }}
      >
        Обновить
      </button>
      <button className="icon-btn" onClick={close} title="Закрыть">
        <Icon name="close" size={16} />
      </button>
      <i className="update-timer" />
    </div>
  );
}
