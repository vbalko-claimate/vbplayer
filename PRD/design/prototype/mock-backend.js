/* Falešný backend prototypu. Drží kontrakt z contract/TvBackend.kt: stejné porty, názvy i pravidla.
   Flow je tu observe(cb) → funkce pro odhlášení, Outcome je {ok:true,value} nebo {ok:false,error}.
   Všechny tituly jsou vymyšlené. */
(function (root) {
  'use strict';
  const MIN = 60000;
  const ok = (value, stale = false) => ({ ok: true, value, stale });
  // kód → jde zkusit znovu; stejné pořadí a hodnoty jako ErrorCode v Kotlinu
  const ERRORS = { OFFLINE: true, TIMEOUT: true, SERVER_UNREACHABLE: true, SERVICE_DOWN: true, SOURCE_DENIED: false, DEVICE_REVOKED: false, NOT_FOUND: false, NO_STREAM: false, RATE_LIMITED: true, UNSUPPORTED: false, INTERNAL: true };
  const err = (code) => ({ code, retryable: ERRORS[code], diagnostic: 'mock', retryAfterMs: code === 'RATE_LIMITED' ? 5000 : null });
  const fail = (code) => ({ ok: false, error: err(code) });
  const fold = (s) => s.normalize('NFD').replace(/[\u0300-\u036f]/g, '').toLowerCase();
  const GENRES = [['action', 'Akční'], ['comedy', 'Komedie'], ['drama', 'Drama'], ['thriller', 'Thriller'], ['crime', 'Krimi'], ['horror', 'Horor'], ['sci-fi', 'Sci-fi'], ['fantasy', 'Fantasy'], ['adventure', 'Dobrodružný'], ['animation', 'Animovaný'], ['family', 'Rodinný'], ['romance', 'Romantický'], ['documentary', 'Dokument'], ['war', 'Válečný'], ['history', 'Historický'], ['mystery', 'Mysteriózní'], ['fairytales', 'Pohádky']];
  const G = Object.fromEntries(GENRES);
  const SORTS = { RecentlyAdded: ['ADDED', 'DESC'], TopRated: ['RATING', 'DESC'], ByTitle: ['TITLE', 'ASC'], ByYear: ['YEAR', 'DESC'] };
  const LANG_LABEL = { cs: 'Čeština', sk: 'Slovenština', en: 'Angličtina' };
  const SERVERS = [{ address: 'https://doma.example', name: 'Domácí server' }, { address: 'https://chata.example', name: 'Server na chatě' }];

  // ---- převod dat adaptéru (kontrakt adaptéru 1.3) na volby pro diváka
  const Q = ['SD', 'HD', 'FHD', 'UHD'];
  /** Kvalita z rozměrů; širokoúhlý film má nižší výšku, proto platí vyšší z obou výsledků. */
  function qualityOf(width, height) {
    if (!width && !height) return null;
    const step = (v, a) => (!v ? 0 : v >= a[2] ? 3 : v >= a[1] ? 2 : v >= a[0] ? 1 : 0);
    return Q[Math.max(step(width, [1280, 1920, 3840]), step(height, [720, 1080, 2160]))];
  }
  /** Jedna volba za každý jazyk v souboru; soubor bez údajů dá jednu volbu. */
  const toVariants = (files, includeAudio = true) => files.flatMap((f) => ((includeAudio && f.audioLanguages?.length) ? f.audioLanguages : [null]).map((audio) => ({ id: `${f.id}~${audio || ''}`, audio, quality: qualityOf(f.width, f.height), qualityLabel: f.qualityLabel || null })));
  /** Nejdřív jazyk, pak nejlepší kvalita do limitu. Neznámá kvalita, jen když žádná jiná není; vše nad limitem = nejnižší. */
  function choose(vs, p) {
    const lang = p.audioOrder.find((l) => vs.some((v) => v.audio === l)), pool = lang ? vs.filter((v) => v.audio === lang) : vs;
    const known = pool.filter((v) => v.quality).sort((a, b) => Q.indexOf(b.quality) - Q.indexOf(a.quality));
    return known.find((v) => Q.indexOf(v.quality) <= Q.indexOf(p.maxQuality)) || known.at(-1) || pool[0];
  }
  // Čtyři podoby, ve kterých adaptér může video dodat.
  const FILES = [
    [['cs-uhd', 3840, 1600, 'cs'], ['cs-fhd', 1920, 800, 'cs'], ['cs-hd', 1280, 536, 'cs'], ['en-fhd', 1920, 800, 'en'], ['en-hd', 1280, 536, 'en']].map(([id, width, height, l]) => ({ id, width, height, audioLanguages: [l] })), // soubor pro každý jazyk
    [{ id: 'multi-fhd', width: 1920, height: 1080, audioLanguages: ['cs', 'en', 'sk'] }, { id: 'multi-hd', width: 1280, height: 720, audioLanguages: ['cs', 'en', 'sk'] }], // jeden soubor s více jazyky
    [{ id: 'video' }], // jedno video bez údajů
    [{ id: 'raw', qualityLabel: 'KinoRip', audioLanguages: ['cs'] }, { id: 'hd', width: 1280, height: 720, audioLanguages: ['cs'] }], // jedna varianta s neznámou kvalitou
  ];
  const SUBTITLES = [{ id: 'sub-cs', language: 'cs', format: 'srt', encoding: 'windows-1250' }, { id: 'sub-en', language: 'en', format: 'vtt', label: 'Angličtina (pro neslyšící)' }];
  const MIME = { srt: 'application/x-subrip', vtt: 'text/vtt' };

  // název | rok | minuty | scéna | žánry | hodnocení (- = nehodnoceno) | popis
  const MOVIES = `Poslední přívoz|2026|118|sea|drama,mystery|7.9|Převozník Matěj dostane výpověď ve stejný den, kdy na druhém břehu zmizí jeho dcera. Řeka má ale vlastní paměť.
Noc nad Hvozdem|2025|104|forest|thriller,horror|7.1|Hlídka lesní správy najde uprostřed noci opuštěný stan, ve kterém zvoní telefon.
Signál z Kalisto|2026|131|space|sci-fi,adventure|8.2|Posádka údržbářské lodi zachytí volání o pomoc, které sama odešle až za šest let.
Hodina mezi psem a vlkem|2024|112|city|crime,drama|7.6|Vyšetřovatelka má jedinou hodinu denně, kdy svědek mluví pravdu.
Dům u kolejí|2023|97|train|mystery,thriller|6.9|Každou noc ve 3:12 projede kolem domu vlak, který v jízdním řádu není.
Sůl a popel|2025|143|desert|history,war|7.4|Dva bratři vedou karavanu přes frontu, o které jim nikdo neřekl.
Kapitán Vlnobití|2026|88|sea|animation,family|7.5|Nejmenší kapitán v přístavu má největší loď a velký strach z vody.
Třetí směna|2024|109|city|thriller,action|6.7|Noční řidič tramvaje pozná v cestujícím muže, kterého pomohl odsoudit.
Bílá stopa|2025|121|mountain|adventure,drama|8.0|Horská služba hledá skialpinistu, který se nechce nechat najít.
Tichá pošta|2026|94|city|comedy,romance|-|Celý panelák si předává jeden dopis a každý v něm něco opraví.
Perníkový trůn|2025|91|forest|fairytales,family|7.0|Princezna zdědí království, ve kterém je všechno k jídlu. I trůn.
Pod hladinou jezera|2024|82|sea|documentary|8.1|Potápěči mapují zatopenou vesnici a s ní i vzpomínky těch, kdo z ní odešli.
Motel Severka|2023|99|desert|horror,mystery|6.4|Motel u staré silnice má třináct pokojů a čtrnáct klíčů.
Orbita nula|2026|126|space|sci-fi,action|7.7|Na oběžné dráze zbývá místo pro jedinou stanici. Přiletěly dvě.
Až přijde sníh|2025|102|mountain|romance,drama|6.9|Dva cizí lidé zůstanou zavření na chatě s jednou svíčkou a dvěma verzemi pravdy.
Muzikant z nástupiště|2024|107|train|drama,comedy|7.4|Houslista hraje každé ráno pro jediného člověka, který nikdy nezastaví.
Zahrada za zdí|2026|115|forest|fantasy,family|7.2|Za zdí sídliště roste zahrada, kterou vidí jen ti, kdo se už jednou ztratili.
Přímý přenos|2025|101|city|thriller,crime|7.0|Moderátorka se během živého vysílání dozví, kdo sedí v publiku.`;
  // název | rok | série | díly | min | scéna | žánry | hodnocení | popis
  const SERIES = `Hlídka 17|2024|3|8|52|city|crime,drama|8.3|Nejhorší okrsek ve městě dostane nejlepší vyšetřovatelku. Nikdo z toho nemá radost.
Stanice Vega|2025|2|10|48|space|sci-fi,mystery|8.1|Na stanici Vega slouží dvanáct lidí. Podle záznamů jich je třináct.
Údolí mlhy|2023|1|24|44|forest|mystery,thriller|7.6|Mlha přijde vždy v úterý a vždy si něco odnese.
Malá kuchyně|2026|2|6|31|train|comedy|7.8|Jídelní vůz, tři kuchaři a jedna plotýnka.
Strážci hvozdu|2025|2|8|57|mountain|fantasy,adventure|7.9|Poslední strážci hranice zjistí, že hlídali špatnou stranu.
Maják|2024|1|6|50|sea|drama,mystery|7.3|Světlo majáku je vidět na třicet mil. To, co přivolává, je blíž.
Spis Meridian|2026|1|8|49|desert|crime,thriller|7.2|Archivářka najde vlastní jméno ve spisu starém čtyřicet let.`;
  const EP = ['První noc', 'Co zůstalo', 'Druhý hlas', 'Bez světla', 'Zpátky na začátek', 'Cizí klíč', 'Dlouhá cesta', 'Ticho', 'Svědek', 'Poslední zpráva', 'Mezi řádky', 'Návrat'];
  const DESC = ['Všechno začíná telefonátem, který nikdo neměl zvednout.', 'Stopa vede tam, kde už jednou hledali.', 'Jeden z týmu ví víc, než přiznal.', 'Výpadek proudu odhalí, kdo se ve tmě vyzná.'];
  const num = (x) => (x === '-' ? null : +x);

  function build() {
    const movies = MOVIES.split('\n').map((l, i) => {
      const [title, year, min, scene, g, rating, synopsis] = l.split('|');
      return { id: 'm' + (i + 1), kind: 'MOVIE', title, year: +year, durationMs: min * MIN, synopsis, genreIds: g.split(','), genres: g.split(',').map((x) => G[x]), rating: num(rating), art: { scene, seed: i + 1 }, files: FILES[i % 4], progress: { type: 'None' }, watchlisted: false, added: 100 - i * 3 };
    });
    const details = {};
    const series = SERIES.split('\n').map((l, i) => {
      const [title, year, sc, ec, min, scene, g, rating, synopsis] = l.split('|');
      const id = 's' + (i + 1);
      const card = { id, kind: 'SERIES', title, year: +year, seasonCount: +sc, synopsis, genreIds: g.split(','), genres: g.split(',').map((x) => G[x]), rating: num(rating), art: { scene, seed: 40 + i }, files: FILES[i % 4], progress: { type: 'None' }, watchlisted: false, added: 98 - i * 5 };
      details[id] = Array.from({ length: +sc }, (_, s) => ({ number: s + 1, episodes: Array.from({ length: +ec }, (_, e) => ({ ...card, id: `${id}e${s + 1}-${e + 1}`, kind: 'EPISODE', synopsis: DESC[(e + s) % 4], durationMs: (+min + (e % 3)) * MIN, art: { scene, seed: 100 + i * 50 + s * 25 + e }, episode: { seriesId: id, season: s + 1, number: e + 1, name: EP[(e + s * 5) % 12] }, progress: { type: 'None' } })) }));
      return card;
    });
    return { movies, series, details };
  }

  function create(opts = {}) {
    const db = build();
    let scenario = opts.scenario || 'normal';
    const factor = opts.latency ?? 1;
    const all = () => [...db.movies, ...db.series];
    const eps = (sid) => db.details[sid].flatMap((s) => s.episodes);
    const find = (id) => all().find((t) => t.id === id) || Object.keys(db.details).flatMap(eps).find((e) => e.id === id);
    const part = (id, r) => { const t = find(id); t.progress = { type: 'Partial', positionMs: Math.round(t.durationMs * r), durationMs: t.durationMs }; t.touched = Date.now() - r * 1000; };
    part('m1', .42); part('m8', .71); part('m14', .18);
    eps('s1').slice(0, 11).forEach((e) => { e.progress = { type: 'Finished' }; }); part('s1e2-4', .35); find('s1e2-4').touched = Date.now();
    eps('s3').slice(0, 5).forEach((e) => { e.progress = { type: 'Finished' }; });
    ['m3', 'm9', 'm12', 's2', 's5'].forEach((id) => { find(id).watchlisted = true; });
    find('m16').progress = { type: 'Finished' }; find('m4').progress = { type: 'Finished' };

    const wait = (ms) => new Promise((r) => setTimeout(r, ms * factor * (scenario === 'slow' ? 5 : 1)));
    // co by server odpověděl místo dat; null = všechno běží
    const blocked = () => (scenario === 'offline' ? 'OFFLINE' : scenario === 'unreachable' || session.value.type === 'NoServer' ? 'SERVER_UNREACHABLE' : session.value.type !== 'Paired' ? 'DEVICE_REVOKED' : null);
    /** Server odpověděl 401: televize token zahodí a přejde do Unpaired. */
    const revoke = () => { scenario = 'normal'; session.set({ type: 'Unpaired', server: session.value.server }); };
    const clone = (x) => (x === undefined ? x : JSON.parse(JSON.stringify(x)));
    const net = async (ms, fn) => { await wait(ms); if (scenario === 'revoked' && paired()) revoke(); const b = blocked(); return b ? fail(b) : fn(); };
    const state = (init) => { let v = init; const subs = new Set(); return { get value() { return v; }, set(n) { v = n; subs.forEach((f) => f(n)); }, observe(f) { subs.add(f); f(v); return () => subs.delete(f); } }; };
    const paired = () => session.value.type === 'Paired';
    const PAIRED = { type: 'Paired', server: SERVERS[0], deviceName: 'Obývák' };
    const session = state(PAIRED);
    const prefs = state({ maxQuality: 'FHD', audioOrder: ['cs', 'sk', 'en'], subtitlesWhenForeign: true, autoplayNext: true, serverLocation: null });
    const libSubs = new Set();
    /** Ven jdou jen pole z kontraktu. */
    const view = (t) => { const { genreIds, added, touched, files, ...card } = t; return clone(card); };

    function nextUp(sid) {
      const list = eps(sid); const p = list.find((e) => e.progress.type === 'Partial'); if (p) return p;
      let last = -1; list.forEach((e, i) => { if (e.progress.type === 'Finished') last = i; });
      return list[last + 1] || list[0];
    }
    const started = (sid) => eps(sid).some((e) => e.progress.type !== 'None');
    const recent = (a, b) => (b.touched || 0) - (a.touched || 0);
    function continuing() {
      const m = db.movies.filter((t) => t.progress.type === 'Partial');
      const s = db.series.filter((x) => started(x.id)).map((x) => nextUp(x.id));
      return [...s, ...m].sort(recent);
    }
    const lib = () => ({ inProgress: continuing().map(view), watchlist: all().filter((t) => t.watchlisted).map(view), finished: db.movies.filter((t) => t.progress.type === 'Finished').map(view) });
    const emitLib = () => { libSubs.forEach((f) => f(ok(lib()))); homeSubs.forEach((h) => h.refresh()); };

    // ---- Domů: pořadí řad je dané hned první emisí
    const desc = (k) => (a, b) => (b[k] ?? -1) - (a[k] ?? -1);
    const SHELVES = [
      ['continue', 'Pokračovat ve sledování', 'WIDE', 'PLAY', 160, () => continuing(), true],
      ['for-you', 'Pro vás', 'POSTER', 'OPEN_DETAIL', 420, () => ['m3', 's2', 'm9', 's5', 'm17', 'm12', 'm18', 'm7', 's7'].map((id, i) => ({ ...find(id), reason: ['Protože sledujete sci-fi', 'Podobné jako Orbita nula', 'Vysoké hodnocení'][i % 3] }))],
      ['new-episodes', 'Nové epizody', 'WIDE', 'PLAY', 520, () => ['s2', 's4', 's7', 's5', 's6'].map((s) => eps(s).at(-1))],
      ['watchlist', 'Chci vidět', 'POSTER', 'OPEN_DETAIL', 300, () => all().filter((t) => t.watchlisted), true],
      ['new-movies', 'Nově přidané filmy', 'POSTER', 'OPEN_DETAIL', 640, () => [...db.movies].sort(desc('added'))],
      ['new-series', 'Nově přidané seriály', 'POSTER', 'OPEN_DETAIL', 700, () => [...db.series].sort(desc('added'))],
      ['top', 'Nejlépe hodnocené', 'POSTER', 'OPEN_DETAIL', 760, () => [...db.movies].sort(desc('rating'))],
    ];
    const homeSubs = new Set();
    let shelfBroken = true;
    function home() {
      return { observe(cb) {
        const defs = SHELVES;
        let live = true;
        let shelves = defs.map(([id, title, layout, onSelect]) => ({ id, title, layout, onSelect, content: { type: 'Loading' } }));
        const put = (id, content) => { if (!live) return; shelves = shelves.map((s) => (s.id === id ? { ...s, content } : s)); cb(clone(shelves)); };
        const fill = (d) => { const items = d[5]().map(view); put(d[0], items.length ? { type: 'Ready', items } : { type: 'Empty' }); };
        const load = async (d) => {
          await wait(d[4]); if (!live) return;
          if (blocked()) return put(d[0], { type: 'Failed', error: err(blocked()) });
          if (scenario === 'partial' && d[0] === 'new-episodes' && shelfBroken) return put(d[0], { type: 'Failed', error: err('SERVICE_DOWN') });
          fill(d);
        };
        const h = { retry(id) { const d = defs.find((x) => x[0] === id); if (!d) return; if (id === 'new-episodes') shelfBroken = false; put(id, { type: 'Loading' }); load(d); },
          refresh() { shelves.forEach((s) => { if (s.content.type === 'Ready' || s.content.type === 'Empty') { const d = defs.find((x) => x[0] === s.id); if (d[6]) fill(d); } }); } };
        homeSubs.add(h); cb(clone(shelves)); defs.forEach(load);
        return () => { live = false; homeSubs.delete(h); };
      } };
    }

    const sessions = new Map(); let seq = 0;
    /** Volby podle schopností adaptéru. Bez výběru kvality zbude za každý jazyk první soubor, výchozí volba adaptéru. */
    const optionsOf = (t) => { const vs = toVariants(t.files, ad.audioLanguages); return ad.qualitySelection ? vs : vs.filter((v, i) => vs.findIndex((x) => x.audio === v.audio) === i); };
    // Adresa souboru drží, dokud ji refresh neobnoví. Jiný jazyk ve stejném souboru má proto stejnou adresu.
    function makeSession(id, t, startPositionMs, variantId, urls) {
      const vs = optionsOf(t), p = prefs.value, pick = vs.find((v) => v.id === variantId) || choose(vs, p);
      const file = t.files.find((f) => pick.id.startsWith(f.id + '~'));
      urls[file.id] ??= `mock://video/${t.id}/${file.id}?t=${++seq}`;
      const subtitles = ad.subtitles ? SUBTITLES.map((x) => ({ id: x.id, language: x.language, label: x.label || LANG_LABEL[x.language], url: `mock://server/subtitles/${t.id}/${x.id}.${x.format}`, mimeType: MIME[x.format] })) : [];
      let next = null;
      if (t.kind === 'EPISODE') { const l = eps(t.episode.seriesId); next = l[l.findIndex((e) => e.id === t.id) + 1] || null; }
      return { id, title: view(t), source: { url: urls[file.id], mimeType: 'video/mp4', headers: {}, audioLanguage: ad.audioLanguages && file.audioLanguages?.length > 1 ? pick.audio : null }, startPositionMs, variants: vs, selectedVariantId: pick.id, subtitles, selectedSubtitleId: subtitles.length && pick.audio && pick.audio !== 'cs' && p.subtitlesWhenForeign ? 'sub-cs' : null, creditsStartMs: t.durationMs - 90000, next: next && view(next) };
    }

    const FIELD = { ADDED: 'added', RATING: 'rating', YEAR: 'year' };
    const queryItems = ({ kind, filter = { type: 'All' }, sort = 'RecentlyAdded' }) => {
      const initial = (t) => { const c = fold(t.title)[0].toUpperCase(); return /[A-Z]/.test(c) ? c : '#'; };
      const keep = { All: () => true, InGenre: (t) => t.genreIds.includes(filter.id), Letter: (t) => initial(t) === filter.letter, Year: (t) => t.year === filter.year }[filter.type];
      const [field, dir] = SORTS[sort], list = (kind === 'SERIES' ? db.series : db.movies).filter(keep), mul = dir === 'ASC' ? 1 : -1;
      if (field === 'TITLE') return list.sort((a, b) => mul * a.title.localeCompare(b.title, 'cs'));
      const key = FIELD[field];
      return list.sort((a, b) => mul * ((a[key] ?? -1) - (b[key] ?? -1)));
    };
    // schopnosti adaptéru → Capability
    const ad = { genre: true, letter: true, year: true, sort: true, similar: true, subtitles: true, audioLanguages: true, qualitySelection: true, ...opts.adapter };
    const derived = { genre: 'BROWSE_BY_GENRE', letter: 'BROWSE_BY_LETTER', year: 'BROWSE_BY_YEAR', sort: 'BROWSE_SORT', similar: 'SIMILAR_TITLES', subtitles: 'SUBTITLES', audioLanguages: 'AUDIO_TRACKS', qualitySelection: 'QUALITY_SELECTION' };
    const host = (a) => a.trim().toLowerCase().replace(/^https?:\/\//, '').replace(/\/$/, '');

    return {
      contract: { major: 1, minor: 0, capabilities: ['WATCHLIST', 'WATCH_PROGRESS', 'CREDITS_MARKER', ...Object.keys(derived).filter((k) => ad[k]).map((k) => derived[k])] },
      catalog: {
        home, async retryShelf(id) { homeSubs.forEach((h) => h.retry(id)); },
        genres: () => net(60, () => ok(GENRES.map(([id, label]) => ({ id, label })))),
        browse: (q, after = null) => net(380, () => { const l = queryItems(q); const from = after ? +after : 0; const next = from + 12 < l.length ? String(from + 12) : null; return ok({ items: l.slice(from, from + 12).map(view), next, total: l.length }); }),
        search: (text) => net(260, () => { const q = fold(text.trim()); if (!q) return ok([]); const score = (t) => { const f = fold(t.title); return f === q ? 4 : f.startsWith(q) ? 3 : f.split(' ').some((w) => w.startsWith(q)) ? 2 : f.includes(q) ? 1 : 0; }; return ok(all().map((t) => [score(t), t]).filter((x) => x[0]).sort((a, b) => b[0] - a[0] || (b[1].rating ?? 0) - (a[1].rating ?? 0)).map((x) => view(x[1]))); }),
        detail: (id) => net(320, () => { const t = find(id); if (!t) return fail('NOT_FOUND'); const isS = t.kind === 'SERIES'; return ok({ card: view(t), seasons: isS ? db.details[id].map((s) => ({ number: s.number, episodes: s.episodes.map(view) })) : [], primaryPlay: view(isS ? nextUp(id) : t) }); }),
        similar: (id) => net(520, () => { const t = find(id); if (!t) return fail('NOT_FOUND'); return ok(all().filter((x) => x.id !== id && (x.kind === t.kind)).sort((a, b) => b.genreIds.filter((g) => t.genreIds.includes(g)).length - a.genreIds.filter((g) => t.genreIds.includes(g)).length).slice(0, 10).map(view)); }),
      },
      library: {
        library: () => ({ observe(cb) { let live = true; const f = (v) => live && cb(clone(v)); wait(260).then(() => { if (!live) return; libSubs.add(f); f(blocked() ? fail(blocked()) : ok(lib())); }); return () => { live = false; libSubs.delete(f); }; } }),
        setWatchlisted: (id, wanted) => net(180, () => { const t = find(id); if (!t) return fail('NOT_FOUND'); t.watchlisted = wanted; emitLib(); return ok(null); }),
        removeFromHistory: (id) => net(180, () => { const t = find(id); if (!t) return fail('NOT_FOUND'); const sid = t.kind === 'SERIES' ? id : t.episode?.seriesId; (sid ? eps(sid) : [t]).forEach((x) => { x.progress = { type: 'None' }; delete x.touched; }); emitLib(); return ok(null); }),
      },
      playback: {
        open: (id, start) => net(650, () => {
          const t = find(id); if (!t) return fail('NOT_FOUND'); const refuse = { nostream: 'NO_STREAM', denied: 'SOURCE_DENIED', limited: 'RATE_LIMITED' }[scenario]; if (refuse) return fail(refuse); if (t.kind === 'SERIES') return fail('NO_STREAM');
          const pos = start === 'RESUME' && t.progress.type === 'Partial' ? t.progress.positionMs : 0, urls = {}, s = makeSession('p' + (++seq), t, pos, null, urls);
          sessions.set(s.id, { t, urls, pos, variantId: s.selectedVariantId }); return ok(s);
        }),
        selectVariant: (sid, variantId) => net(420, () => { const s = sessions.get(sid); if (!s) return fail('NOT_FOUND'); if (!optionsOf(s.t).some((v) => v.id === variantId)) return fail('NO_STREAM'); s.variantId = variantId; return ok(makeSession(sid, s.t, s.pos, variantId, s.urls)); }),
        refresh: (sid) => net(420, () => { const s = sessions.get(sid); if (!s) return fail('NOT_FOUND'); s.urls = {}; return ok(makeSession(sid, s.t, s.pos, s.variantId, s.urls)); }),
        report(sid, e) {
          const s = sessions.get(sid); if (!s) return; s.pos = e.positionMs; if (!paired() || e.type === 'Started') return;
          const d = s.t.durationMs; s.t.touched = Date.now();
          if (e.type === 'Completed' || e.positionMs > d - 60000) s.t.progress = { type: 'Finished' };
          else if (e.positionMs >= 10000) s.t.progress = { type: 'Partial', positionMs: e.positionMs, durationMs: d };
          if (e.type !== 'Position') emitLib();
        },
      },
      session: {
        state: session,
        findServers: () => ({ observe(cb) {
          let live = true; const found = { servers: 2, noservers: 0, offline: 0 }[scenario] ?? 1; cb([]);
          (async () => { for (let n = 1; n <= found; n++) { await wait(n === 1 ? 700 : 300); if (!live) return; cb(clone(SERVERS.slice(0, n))); } })();
          return () => { live = false; };
        } }),
        async connect(address) {
          await wait(400); if (scenario === 'offline') return fail('OFFLINE');
          const server = SERVERS.find((x) => host(x.address) === host(address)); if (!server || scenario === 'unreachable') return fail('SERVER_UNREACHABLE');
          session.set({ type: 'Unpaired', server }); return ok(clone(server));
        },
        pairWithPhone: () => ({ observe(cb) { let live = true; const emit = (x) => live && cb(x); emit({ type: 'Preparing' }); (async () => {
          await wait(400); if (!live) return; const b = scenario === 'offline' || scenario === 'unreachable' || session.value.type === 'NoServer' ? blocked() : session.value.type === 'Paired' ? 'INTERNAL' : null; if (b) return emit({ type: 'Failed', error: err(b) });
          const { server } = session.value, waiting = (code, ttl) => emit({ type: 'Waiting', url: server.address + '/tv', code, expiresAtEpochMs: Date.now() + ttl });
          if (scenario === 'expired') { waiting('1593', 500); await wait(500); } // kód vypršel, přijde nový
          waiting('4827', 5 * MIN); await wait(6000); emit({ type: 'Verifying' }); await wait(900); if (!live) return;
          session.set({ ...PAIRED, server }); emit({ type: 'Done' }); })(); return () => { live = false; }; } }),
        async unpair() { if (scenario !== 'offline' && scenario !== 'unreachable') await wait(180); if (paired()) session.set({ type: 'Unpaired', server: session.value.server }); return ok(null); },
      },
      preferences: { playback: prefs, async update(v) { prefs.set(clone(v)); } },
      /* mimo kontrakt, jen pro prototyp a testy */
      _demo: { setScenario(x) {
        scenario = x; shelfBroken = true; const want = { unpaired: 'Unpaired', expired: 'Unpaired', noserver: 'NoServer', servers: 'NoServer', noservers: 'NoServer' }[x] || 'Paired';
        if (session.value.type !== want) session.set(want === 'NoServer' ? { type: want } : want === 'Unpaired' ? { type: want, server: SERVERS[0] } : PAIRED);
      }, get scenario() { return scenario; } },
    };
  }
  root.MockBackend = { create, qualityOf, toVariants, choose, ERRORS, SORTS };
})(globalThis);
