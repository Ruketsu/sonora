/*
 * Мост между Sonora и веб-плеером Spotify. Один файл для ПК и телефона.
 *
 * Работает внутри страницы open.spotify.com, куда пользователь вошёл сам: читает его
 * библиотеку и управляет обычным плеером Spotify его же методами. Звук, защита и реклама
 * остаются такими, как их отдаёт Spotify. Пароль и ключи входа мост не читает и не передаёт.
 *
 * Наружу уходит JSON: {t:"ready"|"state"|"ended"|"error"|"reply", …}.
 * Внутрь — window.__sonoraSp.call(id, метод, {параметры}).
 */
(() => {
  if (window.top !== window || location.hostname !== "open.spotify.com" || window.__sonoraSp) return;

  const post = (m) => {
    const s = JSON.stringify(m);
    try {
      if (window.SonoraHost) window.SonoraHost.postMessage(s);
      else window.__TAURI_INTERNALS__.invoke("plugin:event|emit", { event: "sp-msg", payload: s }).catch(() => {});
    } catch {
      /* приложение закрывается */
    }
  };

  // Окно скрыто, но музыка нужна: страница не должна считать себя свёрнутой.
  const fix = (o, k, v) => {
    try {
      Object.defineProperty(o, k, { get: () => v, set: () => {}, configurable: true });
    } catch {
      /* не страшно */
    }
  };
  fix(document, "hidden", false);
  fix(document, "visibilityState", "visible");
  // Системные кнопки «Пауза / Дальше» ведёт сама Sonora.
  if (navigator.mediaSession) {
    navigator.mediaSession.setActionHandler = () => {};
    navigator.mediaSession.setPositionState = () => {};
    fix(navigator.mediaSession, "metadata", null);
  }

  const wait = (ms) => new Promise((r) => setTimeout(r, ms));

  // ---------- внутренние объекты веб-плеера ----------

  let platform = null;
  const cache = {};

  function findPlatform() {
    const root = document.getElementById("main");
    const key = root && Object.keys(root).find((k) => k.startsWith("__reactContainer"));
    if (!key) return null;
    const stack = [root[key]];
    for (let n = 0; stack.length && n < 50000; n++) {
      const f = stack.pop();
      const v = f.memoizedProps && f.memoizedProps.value;
      if (v && typeof v === "object" && typeof v.getRegistry === "function") return v;
      if (f.sibling) stack.push(f.sibling);
      if (f.child) stack.push(f.child);
    }
    return null;
  }

  function api(name) {
    if (cache[name]) return cache[name];
    const reg = platform.getRegistry();
    const key = [...reg._map.keys()].find((k) => String(k) === `Symbol(${name})`);
    if (!key) throw new Error("Spotify обновил веб-плеер — нужна новая версия Sonora");
    return (cache[name] = reg.resolve(key));
  }

  // Ключи запросов на случай, если страница ещё не загрузила нужную часть.
  const HASHES = {
    searchTracks: "b02683192a98dde7966b5e6655a79eeb62713eab703eda9902c932818dd52751",
    searchPlaylists: "d520014e748f9ea44f7707d8df1819867ac1205e8b7f3e28f22fe5fc858921b1",
    getAlbum: "0b6ce3511e1b02e4a40fa95440f992acbe85080eb308af9194322d708fc1914f",
  };
  const found = {};
  let req = null;
  /** Свежий ключ берём из кода самой страницы: после обновлений Spotify он меняется. */
  function hashOf(op) {
    if (found[op]) return found[op];
    try {
      if (!req) window.rspackChunk.push([[Symbol("sonora")], {}, (r) => (req = r)]);
      const re = new RegExp(`"${op}","query","([0-9a-f]{64})"`);
      for (const f of Object.values(req.m)) {
        const m = re.exec(String(f));
        if (m) return (found[op] = m[1]);
      }
    } catch {
      /* возьмём запасной */
    }
    return HASHES[op];
  }
  async function query(op, variables) {
    const r = await api("GraphQLLoader")({ name: op, operation: "query", sha256Hash: hashOf(op), value: null }, variables, {}, [], null);
    if (!r || !r.data) throw new Error("Spotify не ответил на запрос");
    return r.data;
  }

  // ---------- приведение к виду Sonora ----------

  const idOf = (uri) => String(uri || "").split(":").pop();
  function pic(list) {
    const l = (list || []).filter((x) => x && x.url && /^https:/.test(x.url));
    const good = l.filter((x) => (x.width || 300) >= 250).sort((a, b) => (a.width || 300) - (b.width || 300));
    return (good[0] || l[0] || {}).url || null;
  }
  function mk(uri, title, ms, artists, album, img, playable) {
    const names = artists.filter(Boolean);
    return {
      id: "sp:" + idOf(uri),
      title,
      durationMs: ms || 0,
      artists: names.map((name) => ({ id: "", name, genres: [] })),
      albums: album ? [{ id: "", title: album, artists: [] }] : [],
      coverUri: img,
      available: playable !== false,
      source: "sp",
      link: "https://open.spotify.com/track/" + idOf(uri),
    };
  }
  /** Трек из библиотеки или плейлиста. */
  function track(t) {
    if (!t || t.type !== "track" || t.isLocal || !t.name) return null;
    return mk(t.uri, t.name, t.duration && t.duration.milliseconds, (t.artists || []).map((a) => a.name), t.album && t.album.name, pic(t.album && t.album.images), t.isPlayable);
  }
  /** Трек из ответа поиска или альбома. */
  function gqlTrack(t, album) {
    if (!t || !t.uri || !t.name) return null;
    const al = t.albumOfTrack || album || {};
    const d = t.duration || t.trackDuration || {};
    return mk(t.uri, t.name, d.totalMilliseconds, ((t.artists && t.artists.items) || []).map((a) => a.profile && a.profile.name), al.name, pic(al.coverArt && al.coverArt.sources), t.playability ? t.playability.playable : true);
  }
  const some = (l) => l.filter(Boolean);

  /** Собирает длинный список страницами. */
  async function pages(get, size, max) {
    const out = [];
    for (let offset = 0; offset < max; offset += size) {
      const p = await get(offset, size);
      const items = (p && p.items) || [];
      out.push(...items);
      if (items.length < size || out.length >= (p.totalLength || 0)) break;
    }
    return out;
  }

  // ---------- методы ----------

  async function account() {
    const u = await api("UserAPI").getUser();
    if (!u) return null;
    let v = {};
    try {
      v = (await api("ProductStateAPI").getValues()) || {};
    } catch {
      /* тариф неизвестен */
    }
    let sound = false;
    try {
      sound = await api("PlayerAPI").canPlayEncryptedContent();
    } catch {
      /* защищённый звук здесь не работает */
    }
    return {
      id: u.username || idOf(u.uri),
      name: u.displayName || u.name || u.username || "Spotify",
      avatar: pic(u.images),
      premium: (v.product || v.catalogue || v.type) === "premium",
      sound,
    };
  }

  const methods = {
    account,

    async likes() {
      const l = await pages((offset, limit) => api("LibraryAPI").getTracks({ offset, limit }), 50, 5000);
      return some(l.map(track));
    },

    async lists() {
      const l = await pages((offset, limit) => api("LibraryAPI").getContents({ offset, limit, textFilter: "", expandedFolders: [] }), 50, 500);
      return l
        .filter((x) => x && (x.type === "playlist" || x.type === "album") && x.name)
        .map((x) => ({
          uri: x.uri,
          kind: x.type,
          title: x.name,
          author: x.type === "album" ? (x.artists || []).map((a) => a.name).join(", ") : (x.owner && (x.owner.displayName || x.owner.name)) || "Spotify",
          cover: pic(x.images),
        }));
    },

    async list({ uri }) {
      if (uri.includes(":album:")) {
        const a = (await query("getAlbum", { uri, locale: "", offset: 0, limit: 300 })).albumUnion;
        if (!a || !a.name) throw new Error("Альбом не найден");
        return {
          uri,
          kind: "album",
          title: a.name,
          author: ((a.artists && a.artists.items) || []).map((x) => x.profile && x.profile.name).filter(Boolean).join(", "),
          cover: pic(a.coverArt && a.coverArt.sources),
          tracks: some(((a.tracksV2 && a.tracksV2.items) || []).map((x) => gqlTrack(x.track, a))),
        };
      }
      const P = api("PlaylistAPI");
      const [m, items] = await Promise.all([P.getMetadata(uri), pages((offset, limit) => P.getContents(uri, { offset, limit }), 100, 5000)]);
      return { uri, kind: "playlist", title: m.name, author: (m.owner && m.owner.displayName) || "Spotify", cover: pic(m.images), tracks: some(items.map(track)) };
    },

    async search({ q, limit = 30 }) {
      const v = { searchTerm: q, offset: 0, limit, numberOfTopResults: 5, includeAudiobooks: false, includeArtistHasConcertsField: false, includePreReleases: false, includeAuthors: false };
      const [a, b] = await Promise.all([query("searchTracks", v), query("searchPlaylists", { ...v, limit: 12 }).catch(() => null)]);
      const tr = (a.searchV2 && a.searchV2.tracksV2 && a.searchV2.tracksV2.items) || [];
      const pl = (b && b.searchV2 && b.searchV2.playlists && b.searchV2.playlists.items) || [];
      return {
        tracks: some(tr.map((x) => gqlTrack((x.item && x.item.data) || x.data))),
        lists: some(
          pl.map(({ data: p }) => {
            const img = p && p.images && p.images.items && p.images.items[0];
            const o = p && p.ownerV2 && p.ownerV2.data;
            return p && p.uri && p.name ? { uri: p.uri, kind: "playlist", title: p.name, author: (o && o.name) || "Spotify", cover: pic(img && img.sources) } : null;
          }),
        ),
      };
    },

    async like({ id, on }) {
      const uris = ["spotify:track:" + id];
      if (on) await api("LibraryAPI").add({ uris, silent: true });
      else await api("LibraryAPI").remove({ uris, silent: true });
      return true;
    },

    play,
    async pause() {
      if (job) job.held = true;
      return quiet(() => api("PlayerAPI").pause());
    },
    async resume() {
      if (job) job.held = false;
      if (job) await quiet(() => api("PlayerAPI").resume());
    },
    async seek({ ms }) {
      if (job && job.began) await quiet(() => api("PlayerAPI").seekTo(ms));
      else if (job) job.from = ms;
    },
    volume: ({ v }) => quiet(() => api("PlaybackAPI").setVolume(v)),
    async stop() {
      job = null;
      await quiet(() => api("PlayerAPI").pause());
    },
  };

  /** Пауза на паузе и подобное — не ошибка. */
  async function quiet(f) {
    try {
      await f();
    } catch {
      /* плеер уже в нужном состоянии */
    }
    return true;
  }

  // ---------- проигрывание ----------

  /** Текущее задание: что просили, что реально играет (Spotify подменяет копии трека) и началось ли. */
  let job = null;
  let token = 0;

  const now = () => api("PlayerAPI").getState();
  const isAd = (s) => !!(s && s.item && s.item.type === "ad");
  const posOf = (s) => Math.max(0, s.positionAsOfTimestamp + (s.isPaused || s.isBuffering ? 0 : Date.now() - s.timestamp));

  async function play({ id, ms = 0, volume }) {
    const my = ++token;
    const uri = "spotify:track:" + id;
    const before = now();
    job = { uri, actual: null, began: false, from: ms, stale: before && before.item ? before.item.uri : null, at: Date.now() };
    const mine = job;
    if (volume != null) await methods.volume({ v: volume });
    if (isAd(before)) {
      // Рекламу бесплатного Spotify не пропускаем: доигрывает — и только потом трек.
      if (before.isPaused) await quiet(() => api("PlayerAPI").resume());
      report(before);
      while (job === mine && isAd(now())) await wait(400);
      if (job !== mine) return false;
      mine.stale = (now() && now().item && now().item.uri) || null;
    }
    mine.at = Date.now();
    await api("PlayerAPI").play({ uri, url: "context://" + uri }, { featureIdentifier: "track" }, {});
    // Если за 12 секунд не заиграло (и это не реклама) — честно сообщаем.
    void (async () => {
      while (job === mine && !mine.began) {
        await wait(500);
        if (isAd(now()) || mine.held) mine.at = Date.now();
        if (my === token && job === mine && !mine.began && Date.now() - mine.at > 12000) {
          job = null;
          await quiet(() => api("PlayerAPI").pause());
          post({ t: "error", id, text: "Spotify не начал играть этот трек" });
        }
      }
    })();
    return true;
  }

  function report(s) {
    if (!job) return;
    post({ t: "state", id: idOf(job.uri), ad: isAd(s), began: job.began, paused: !!s.isPaused, buffering: !!s.isBuffering, ms: Math.round(job.began && !isAd(s) ? posOf(s) : 0), duration: s.duration || 0 });
  }

  function finish() {
    const id = idOf(job.uri);
    job = null;
    post({ t: "ended", id });
  }

  function onState(s) {
    if (!job || !s || !s.item) return;
    if (isAd(s)) {
      // Реклама после трека: он закончился. Она доиграет, следующий трек подождёт.
      if (job.began) return finish();
      return report(s);
    }
    const uri = s.item.uri;
    if (!job.began) {
      const ours = uri === job.uri || uri !== job.stale;
      if (!ours || s.isBuffering || s.isPaused) return report(s);
      job.began = true;
      job.actual = uri;
      if (job.from > 1500) void quiet(() => api("PlayerAPI").seekTo(job.from));
      return report(s);
    }
    if (uri !== job.actual) {
      // Дальше Spotify включает своё — очередь ведёт Sonora.
      finish();
      void quiet(() => api("PlayerAPI").pause());
      return;
    }
    const left = (s.duration || 0) - posOf(s);
    if (s.duration && ((s.isPaused && left < 700) || !s.hasContext)) return finish();
    report(s);
  }

  function onError(e) {
    const d = (e && e.data) || {};
    const code = String(d.code || d.message || "");
    if (!job || job.began) return;
    const id = idOf(job.uri);
    job = null;
    post({ t: "error", id, text: /autoplay/i.test(code) ? "Spotify ждёт нажатия в своём окне" : "Spotify не смог включить трек" });
  }

  // ---------- запуск ----------

  window.__sonoraSp = {
    async call(id, method, args) {
      try {
        if (!platform) throw new Error("Spotify ещё загружается");
        const r = await methods[method](args || {});
        post({ t: "reply", id, ok: true, r });
      } catch (e) {
        const text = String((e && e.message) || e);
        post({ t: "reply", id, ok: false, error: /[а-яё]/i.test(text) ? text : "Spotify не ответил: " + text.slice(0, 160) });
      }
    },
  };

  void (async () => {
    for (let i = 0; i < 200 && !platform; i++) {
      await wait(300);
      try {
        platform = findPlatform();
      } catch {
        /* страница ещё строится */
      }
    }
    if (!platform) return post({ t: "ready", user: null, error: "Веб-плеер Spotify не загрузился" });
    try {
      const ev = api("PlayerAPI").getEvents();
      ev.addListener("update", (e) => onState(e && e.data));
      ev.addListener("error", onError);
      // Страница сообщает о событиях, а не о каждой секунде: сверяем позицию сами.
      setInterval(() => job && onState(now()), 1000);
      let user = null;
      for (let i = 0; i < 3; i++) {
        try {
          user = await account();
          break;
        } catch (e) {
          if (i === 2) throw e;
          await wait(1500);
        }
      }
      post({ t: "ready", user });
    } catch (e) {
      post({ t: "ready", user: null, error: String((e && e.message) || e) });
    }
  })();
})();
