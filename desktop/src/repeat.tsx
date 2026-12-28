import { useEffect, useSyncExternalStore } from "react";
import { api, fmtTime, Track } from "./api";
import { DownloadAll, Icon, MoreMenu, TrackList } from "./components";
import { coverOf } from "./downloads";
import { countText, Mosaic } from "./ListsView";
import { createList } from "./mylists";
import { useNav } from "./nav";
import { startOwnWave } from "./player";
import { Header, PlayAll } from "./views";

export const REPEAT = "Сейчас на повторе";
const DAYS = 30;
const LIMIT = 30;

let tracks: Track[] = [];
const listeners = new Set<() => void>();

/** Пересчитать: плейлист собирается из истории за последние 30 дней. */
export async function refreshRepeat() {
  const l = await api.onRepeat(DAYS, LIMIT).catch(() => null);
  if (!l) return;
  tracks = l.flatMap((r) => { try { return [JSON.parse(r.track) as Track]; } catch { return []; } });
  listeners.forEach((f) => f());
}

export function useRepeat() {
  useEffect(() => void refreshRepeat(), []);
  return useSyncExternalStore(
    (l) => {
      listeners.add(l);
      return () => listeners.delete(l);
    },
    () => tracks,
  );
}

export const RepeatPic = ({ list, size }: { list: Track[]; size?: number }) => <Mosaic list={{ id: "", title: REPEAT, at: 0, tracks: list }} size={size} />;

export function RepeatView() {
  const nav = useNav();
  const list = useRepeat();
  return (
    <div className="page">
      <Header
        image={list[0] && coverOf(list[0], 400)}
        art={<RepeatPic list={list} />}
        type="Собирается сам"
        title={REPEAT}
        sub={
          <>
            {countText(list.length)} · {fmtTime(list.reduce((s, t) => s + (t.durationMs ?? 0), 0) / 1000)}
            <p className="desc">Чаще всего слушали за {DAYS} дней. Что перестали включать — уходит само.</p>
          </>
        }
        actions={
          <>
            <PlayAll tracks={list} />
            <button className="round-act" disabled={!list.length} onClick={() => void startOwnWave("Волна: " + REPEAT, list)} title="Своя волна по плейлисту">
              <Icon name="wave" size={18} />
            </button>
            <DownloadAll tracks={list} />
            {list.length > 0 && (
              <MoreMenu
                items={[
                  {
                    label: "Сохранить как плейлист",
                    onClick: () => void createList(`На повторе, ${new Date().toLocaleDateString("ru")}`, list).then((id) => nav.go({ name: "myList", id })),
                  },
                ]}
              />
            )}
          </>
        }
      />
      {list.length ? <TrackList tracks={list} tagged numbered /> : <div className="empty">Здесь появятся треки, которые вы слушали хотя бы дважды за месяц.</div>}
    </div>
  );
}
