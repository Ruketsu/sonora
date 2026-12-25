import { useEffect, useState } from "react";
import { api, artistNames, localToTrack, SpFound, Track, vkToTrack } from "./api";
import { Async, Icon, Section, TrackList, useAsync } from "./components";
import { useDownloads } from "./downloads";
import { useNav } from "./nav";
import { spCall, useSp } from "./sp";
import { useVk } from "./vk";

/** Поле поиска в шапке: ищет сразу по Яндексу, VK и своим файлам. */
export function GlobalSearchBox({ autoFocus }: { autoFocus?: boolean } = {}) {
  const nav = useNav();
  const cur = nav.route.name === "find" ? nav.route.q : "";
  const [text, setText] = useState(cur);
  useEffect(() => setText(cur), [cur]);
  useEffect(() => {
    const q = text.trim();
    if (q.length < 2 || q === cur) return;
    const t = setTimeout(() => nav.go({ name: "find", q }), 450);
    return () => clearTimeout(t);
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [text]);
  return (
    <label className="top-search">
      <Icon name="search" size={16} />
      <input
        value={text}
        autoFocus={autoFocus}
        placeholder="Трек, исполнитель или альбом — во всех сервисах и ваших файлах"
        onChange={(e) => setText(e.target.value)}
        onKeyDown={(e) => e.key === "Enter" && text.trim() && nav.go({ name: "find", q: text.trim() })}
      />
      {text && (
        <button className="icon-btn small" onClick={() => setText("")} title="Очистить">
          <Icon name="close" size={14} />
        </button>
      )}
    </label>
  );
}

const norm = (s: string) => s.toLowerCase().replace(/ё/g, "е");

/** Результаты по всем сервисам: Яндекс, VK, SoundCloud и «Локально». */
export function GlobalSearchView({ q, yandexReady }: { q: string; yandexReady: boolean }) {
  const nav = useNav();
  const vk = useVk();
  const dl = useDownloads();
  const ya = useAsync(() => (yandexReady ? api.search(q, "all", 0).then((r) => r.tracks?.results ?? []) : Promise.resolve([] as Track[])), [q, yandexReady]);
  const vkRes = useAsync(() => (vk.user ? api.vkSearch(q).then((r) => r.items.map(vkToTrack)) : Promise.resolve([] as Track[])), [q, !!vk.user]);
  const sp = useSp();
  const spRes = useAsync(() => (sp.user ? spCall<SpFound>("search", { q, limit: 10 }).then((r) => r.tracks) : Promise.resolve([] as Track[])), [q, !!sp.user]);
  const scRes = useAsync(() => api.scSearch(q), [q]);
  const local = useAsync(async () => {
    const f = norm(q);
    const files = (await api.localScan().catch(() => [])).map(localToTrack);
    const all = [...[...dl.done.values()].map((d) => d.track), ...files];
    return all.filter((t) => norm(`${artistNames(t.artists)} ${t.title}`).includes(f)).slice(0, 30);
  }, [q]);

  return (
    <div className="page">
      <h1 className="page-title">Поиск: «{q}»</h1>
      {yandexReady && (
        <Section
          title="Яндекс Музыка"
          action={
            <button className="link" onClick={() => nav.go({ name: "search", q })}>
              Все результаты Яндекса →
            </button>
          }
        >
          <Async state={ya}>{(list) => (list.length ? <TrackList tracks={list.slice(0, 10)} single /> : <div className="empty">Ничего не нашлось</div>)}</Async>
        </Section>
      )}
      {vk.user && (
        <Section title="VK Музыка">
          <Async state={vkRes}>{(list) => (list.length ? <TrackList tracks={list.slice(0, 10)} showAlbum={false} single /> : <div className="empty">Ничего не нашлось</div>)}</Async>
        </Section>
      )}
      <Section
        title="SoundCloud"
        action={
          <button className="link" onClick={() => nav.go({ name: "sc", tab: "search" })}>
            Искать в SoundCloud →
          </button>
        }
      >
        <Async state={scRes}>{(list) => (list.length ? <TrackList tracks={list.slice(0, 10)} showAlbum={false} single /> : <div className="empty">Ничего не нашлось</div>)}</Async>
      </Section>
      {sp.user && (
        <Section
          title="Spotify"
          action={
            <button className="link" onClick={() => nav.go({ name: "sp", tab: "search" })}>
              Искать в Spotify →
            </button>
          }
        >
          <Async state={spRes}>{(list) => (list.length ? <TrackList tracks={list} single /> : <div className="empty">Ничего не нашлось</div>)}</Async>
        </Section>
      )}
      <Section title="Локально">
        <Async state={local}>{(list) => (list.length ? <TrackList tracks={list} /> : <div className="empty">Среди скачанных и своих файлов нет</div>)}</Async>
      </Section>
      {!yandexReady && !vk.user && <p className="muted">Подключите Яндекс Музыку или VK, чтобы искать и в них.</p>}
    </div>
  );
}
