import { useEffect, useMemo, useState } from "react";
import { api, artistNames, Track } from "./api";
import { getDownloaded, useDownloads } from "./downloads";
import { srcOf } from "./mylists";

/** Номера одинаковых треков (сравнивает ядро: sonora-core/src/dupes.rs). Пока ответа нет — null. */
export function useGroups(tracks: Track[]): number[][] | null {
  const [res, setRes] = useState<{ of: Track[]; groups: number[][] } | null>(null);
  useEffect(() => {
    let off = false;
    if (tracks.length < 2) return;
    api
      .dupeGroups(tracks.map((t) => ({ key: t.id, src: srcOf(t), artist: artistNames(t.artists), title: t.version ? `${t.title} (${t.version})` : t.title, durationMs: t.durationMs ?? 0 })))
      .then((groups) => !off && setRes({ of: tracks, groups }))
      .catch(() => {});
    return () => {
      off = true;
    };
  }, [tracks]);
  return res?.of === tracks ? res.groups : null;
}

/** Из копий выбирает ту, что лучше играть: скачанную, затем целую и доступную. Остальные — в `also`. */
export function glue(tracks: Track[], group: number[]): Track {
  const list = group.map((i) => tracks[i]).filter((t, i, a) => a.findIndex((x) => x.id === t.id) === i);
  if (list.length < 2) return list[0];
  const rank = (t: Track) => (getDownloaded(t.id) ? 0 : t.available === false ? 3 : t.preview ? 2 : 1);
  const best = [...list].sort((a, b) => rank(a) - rank(b))[0]; // сортировка устойчивая: при равенстве — порядок списка
  return { ...best, also: list.filter((t) => t !== best) };
}

/** Список, где один трек из разных сервисов и файлов — одна строка. */
export function useMerged(tracks: Track[]): Track[] {
  const groups = useGroups(tracks);
  const { done } = useDownloads();
  // eslint-disable-next-line react-hooks/exhaustive-deps
  return useMemo(() => (groups ? groups.map((g) => glue(tracks, g)) : tracks), [groups, tracks, done]);
}
