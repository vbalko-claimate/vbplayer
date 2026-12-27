// Kontraktní testy: node --test contract/contract-tests.mjs
// Tady běží proti falešnému backendu prototypu. Stejná pravidla má v Kotlinu splnit každý :backend-*.
import test from 'node:test';
import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import '../prototype/mock-backend.js';

const kt = readFileSync(new URL('./TvBackend.kt', import.meta.url), 'utf8');
/** Jiný backend dodá ten, kdo test spouští: api/test/contract-http.test.mjs tu pouští stejná pravidla přes HTTP. */
const make = globalThis.CONTRACT_BACKEND ?? (async (scenario = 'normal', opts = {}) => { const b = MockBackend.create({ latency: 0.01, ...opts }); b._demo.setScenario(scenario); return b; });
const until = (flow, done, ms = 3000) => new Promise((res, rej) => { const seen = []; let off; const t = setTimeout(() => { off?.(); rej(new Error('flow nedoběhl')); }, ms); const cb = (v) => { seen.push(v); if (done(v)) { clearTimeout(t); queueMicrotask(() => off?.()); res(seen); } }; off = flow.observe(cb); });
const settled = (l) => l.every((s) => s.content.type !== 'Loading');
const val = (o) => { assert.equal(o.ok, true, JSON.stringify(o)); return o.value; };
const code = async (p) => { const o = await p; assert.equal(o.ok, false, JSON.stringify(o)); return o.error.code; };
const sleep = (ms) => new Promise((r) => setTimeout(r, ms));
const pages = async (c, q) => { const l = []; let cur = null, p; do { p = val(await c.browse(q, cur)); l.push(...p.items); cur = p.next; } while (cur); return { list: l, total: p.total }; };
const all = { concurrency: true };

test('Domů: pořadí řad je dané první emisí a už se nemění', all, async () => {
  for (const sc of ['normal', 'partial', 'offline', 'unreachable', 'unpaired']) {
    const seen = await until((await make(sc)).catalog.home(), settled);
    const order = seen[0].map((s) => s.id).join();
    seen.forEach((e) => assert.equal(e.map((s) => s.id).join(), order));
  }
});
test('Domů: Ready není nikdy prázdné, výpadek jedné řady nezasáhne ostatní', all, async () => {
  const last = (await until((await make('partial')).catalog.home(), settled)).at(-1);
  last.forEach((s) => s.content.type === 'Ready' && assert.ok(s.content.items.length));
  assert.equal(last.filter((s) => s.content.type === 'Failed').length, 1);
  assert.ok(last.filter((s) => s.content.type === 'Ready').length >= 5);
});
test('Domů: retryShelf opraví právě tu jednu řadu', all, async () => {
  const b = await make('partial'); let retried = false;
  const seen = await until(b.catalog.home(), (l) => { if (!settled(l)) return false; if (!retried) { retried = true; b.catalog.retryShelf('new-episodes'); return false; } return l.every((s) => s.content.type === 'Ready'); });
  assert.ok(seen.length > 2);
});
test('Offline: každé volání vrátí OFFLINE, nic nevyhodí a nevrátí prázdno', all, async () => {
  const b = await make('offline'); const c = b.catalog;
  for (const o of await Promise.all([c.genres('MOVIE'), c.browse({ kind: 'MOVIE', filter: { type: 'All' }, sort: 'RecentlyAdded' }), c.search('maj'), c.detail('m1'), c.similar('m1'), b.library.setWatchlisted('m1', true), b.library.removeFromHistory('m1'), b.playback.open('m1', 'RESUME'), b.session.connect('doma.example')])) {
    assert.equal(o.ok, false); assert.equal(o.error.code, 'OFFLINE'); assert.equal(o.error.retryable, true);
  }
});
test('Hledání: bez výsledku je Ok([]), nezáleží na diakritice', all, async () => {
  const c = (await make()).catalog;
  assert.deepEqual(val(await c.search('xyzq')), []);
  assert.equal(val(await c.search('udoli'))[0].title, 'Údolí mlhy');
  assert.deepEqual(val(await c.search('majak')).map((t) => t.id), val(await c.search('MAJÁK')).map((t) => t.id));
});
test('Stránkování: kurzory projdou vše bez duplicit a skončí null', all, async () => {
  const { list, total } = await pages((await make()).catalog, { kind: 'MOVIE' }); const ids = list.map((t) => t.id);
  assert.equal(new Set(ids).size, ids.length); assert.equal(ids.length, 18); assert.equal(total, 18);
});
test('Karta: epizoda má EpisodeRef, ostatní ne; hodnocení je v rozsahu', all, async () => {
  const last = (await until((await make()).catalog.home(), settled)).at(-1);
  last.flatMap((s) => s.content.items).forEach((t) => { assert.equal(!!t.episode, t.kind === 'EPISODE'); assert.ok(t.rating === null || (t.rating >= 0 && t.rating <= 10)); });
  assert.ok(last.flatMap((s) => s.content.items).some((t) => t.rating === null), 'mock má mít i nehodnocený titul');
});
test('Epizoda: seriesId vede na svůj seriál', all, async () => {
  const c = (await make()).catalog, d = val(await c.detail('s2'));
  for (const e of d.seasons.flatMap((x) => x.episodes)) { assert.equal(e.episode.seriesId, 's2'); assert.equal(e.title, d.card.title); }
  assert.equal(val(await c.detail(d.primaryPlay.episode.seriesId)).card.kind, 'SERIES');
});
test('Katalog: výchozí je Nově přidané, řazení má směr z kontraktu', all, async () => {
  const c = (await make()).catalog, q = { kind: 'MOVIE', filter: { type: 'All' } }, ids = async (x) => (await pages(c, x)).list.map((t) => t.id);
  assert.deepEqual(await ids({ kind: 'MOVIE' }), await ids({ ...q, sort: 'RecentlyAdded' }));
  const rate = (await pages(c, { ...q, sort: 'TopRated' })).list.map((t) => t.rating ?? -1); assert.deepEqual(rate, [...rate].sort((a, b) => b - a)); assert.equal(rate.at(-1), -1);
  const year = (await pages(c, { ...q, sort: 'ByYear' })).list.map((t) => t.year); assert.deepEqual(year, [...year].sort((a, b) => b - a));
  const name = (await pages(c, { ...q, sort: 'ByTitle' })).list.map((t) => t.title); assert.deepEqual(name, [...name].sort((a, b) => a.localeCompare(b, 'cs')));
});
test('Katalog: filtr platí spolu s řazením, prázdný filtr je Ok([])', all, async () => {
  const c = (await make()).catalog, drama = (await pages(c, { kind: 'MOVIE', filter: { type: 'InGenre', id: 'drama' }, sort: 'TopRated' })).list;
  assert.ok(drama.length > 2); drama.forEach((t, i) => { assert.ok(t.genres.includes('Drama')); if (i) assert.ok(drama[i - 1].rating >= t.rating); });
  const y = (await pages(c, { kind: 'MOVIE', filter: { type: 'Year', year: 2024 }, sort: 'ByTitle' })).list; assert.ok(y.length && y.every((t) => t.year === 2024));
  const p = (await pages(c, { kind: 'MOVIE', filter: { type: 'Letter', letter: 'P' } })).list; assert.ok(p.length && p.every((t) => /^P/.test(t.title)));
  for (const filter of [{ type: 'Letter', letter: '#' }, { type: 'Year', year: 1950 }]) assert.deepEqual((await pages(c, { kind: 'MOVIE', filter })).list, []);
});
test('Schopnosti: odpovídají adaptéru a jsou jen z kontraktu', all, async () => {
  const known = kt.split('enum class Capability {')[1].split('\n}')[0].replace(/\/\/.*/g, '').match(/[A-Z_]+/g);
  (await make()).contract.capabilities.forEach((x) => assert.ok(known.includes(x), x));
  const less = (await make('normal', { adapter: { similar: false, year: false } })).contract.capabilities;
  assert.ok(!less.includes('SIMILAR_TITLES') && !less.includes('BROWSE_BY_YEAR') && less.includes('BROWSE_BY_GENRE'));
  const lim = await make('normal', { adapter: { subtitles: false, audioLanguages: false, qualitySelection: false } });
  const ps = val(await lim.playback.open('m1', 'BEGINNING'));
  assert.equal(ps.subtitles.length, 0); assert.equal(ps.selectedSubtitleId, null);
  assert.equal(ps.variants.length, 1); assert.equal(ps.variants[0].audio, null); assert.equal(ps.source.audioLanguage, null);
});
test('Schopnosti: každá chybějící omezí jen svoji část a nabídnuté volby jdou vybrat', all, async () => {
  const open = async (adapter, id) => { const b = await make('normal', { adapter }), s = val(await b.playback.open(id, 'BEGINNING'));
    for (const v of s.variants) assert.equal(val(await b.playback.selectVariant(s.id, v.id)).selectedVariantId, v.id); return s; };
  for (const [id, langs] of [['m1', ['cs', 'en']], ['m2', ['cs', 'en', 'sk']], ['m3', [null]], ['m4', ['cs']]]) {
    const q = await open({ qualitySelection: false }, id); assert.deepEqual(q.variants.map((v) => v.audio), langs, id); assert.ok(q.subtitles.length);
    const a = await open({ audioLanguages: false }, id); assert.ok(a.variants.every((v) => v.audio === null)); assert.equal(a.source.audioLanguage, null); assert.ok(a.subtitles.length);
    const t = await open({ subtitles: false }, id), full = await open({}, id); assert.deepEqual(t.subtitles, []); assert.deepEqual(t.variants, full.variants);
  }
  const b = await make('normal', { adapter: { qualitySelection: false } }), s = val(await b.playback.open('m2', 'BEGINNING')), en = val(await b.playback.selectVariant(s.id, s.variants[1].id));
  assert.equal(en.source.url, s.source.url); assert.equal(en.source.audioLanguage, 'en');
});
test('Detail seriálu: primaryPlay je rozkoukaný díl, série jsou vzestupně', all, async () => {
  const d = val(await (await make()).catalog.detail('s1'));
  assert.equal(d.primaryPlay.id, 's1e2-4');
  assert.deepEqual(d.seasons.map((s) => s.number), [1, 2, 3]);
  const c = (await make()).catalog; assert.equal(await code(c.detail('nic')), 'NOT_FOUND'); assert.equal(await code(c.similar('nic')), 'NOT_FOUND');
  const near = val(await c.similar('s1')); assert.ok(near.length && near.every((t) => t.kind === 'SERIES' && t.id !== 's1'));
});
test('Chci vidět: idempotentní a propíše se do knihovny', all, async () => {
  const b = await make(); val(await b.library.setWatchlisted('m2', true)); val(await b.library.setWatchlisted('m2', true));
  const l = val((await until(b.library.library(), () => true)).at(-1));
  assert.equal(l.watchlist.filter((t) => t.id === 'm2').length, 1);
  val(await b.library.setWatchlisted('m2', false)); val(await b.library.setWatchlisted('m2', false)); assert.equal(val(await b.catalog.detail('m2')).card.watchlisted, false);
});
test('Historie: odebrání platí pro rozkoukané, dokoukané i celý seriál', all, async () => {
  const b = await make(), lib = async () => val((await until(b.library.library(), () => true)).at(-1)), has = (l, id) => l.some((t) => t.id === id);
  let l = await lib(); assert.ok(has(l.inProgress, 'm1') && has(l.finished, 'm16') && has(l.inProgress, 's1e2-4'));
  for (const id of ['m1', 'm16', 's1e2-4', 'm1']) val(await b.library.removeFromHistory(id));
  l = await lib(); assert.ok(!has(l.inProgress, 'm1') && !has(l.finished, 'm16') && !l.inProgress.some((t) => t.episode?.seriesId === 's1'));
  const d = val(await b.catalog.detail('s1')); assert.equal(d.primaryPlay.id, 's1e1-1'); assert.ok(d.seasons[0].episodes.every((e) => e.progress.type === 'None'));
  assert.equal(await code(b.library.removeFromHistory('nic')), 'NOT_FOUND');
});
test('Kvalita: počítá se z rozměrů a platí vyšší výsledek', all, async () => {
  for (const [w, h, q] of [[720, 576, 'SD'], [1279, 719, 'SD'], [1280, 536, 'HD'], [1280, 720, 'HD'], [1920, 800, 'FHD'], [1440, 1080, 'FHD'], [3840, 1600, 'UHD'], [undefined, 2160, 'UHD'], [1920, undefined, 'FHD'], [undefined, undefined, null]]) assert.equal(MockBackend.qualityOf(w, h), q, `${w}×${h}`);
});
test('Varianty: jedno video bez údajů dá jednu volbu', all, async () => {
  const s = val(await (await make()).playback.open('m3', 'BEGINNING'));
  assert.equal(s.variants.length, 1); const [v] = s.variants; assert.deepEqual([v.audio, v.quality, v.qualityLabel], [null, null, null]);
  assert.equal(s.selectedVariantId, v.id); assert.equal(s.source.audioLanguage, null); assert.equal(s.selectedSubtitleId, null);
});
test('Varianty: soubor s více jazyky jen přepne stopu, adresa zůstane', all, async () => {
  const b = await make(), s = val(await b.playback.open('m2', 'BEGINNING')); assert.equal(s.variants.length, 6); assert.equal(s.source.audioLanguage, 'cs');
  const now = s.variants.find((v) => v.id === s.selectedVariantId), en = s.variants.find((v) => v.audio === 'en' && v.quality === now.quality);
  const e = val(await b.playback.selectVariant(s.id, en.id)); assert.equal(e.source.url, s.source.url); assert.equal(e.source.audioLanguage, 'en');
  const hd = val(await b.playback.selectVariant(s.id, s.variants.find((v) => v.audio === 'en' && v.quality === 'HD').id)); assert.notEqual(hd.source.url, s.source.url);
  const n = val(await b.playback.refresh(s.id)); assert.notEqual(n.source.url, hd.source.url); assert.equal(n.selectedVariantId, hd.selectedVariantId);
});
test('Varianty: soubor pro každý jazyk mění adresu', all, async () => {
  const b = await make(), s = val(await b.playback.open('m1', 'BEGINNING')); assert.equal(s.source.audioLanguage, null);
  const e = val(await b.playback.selectVariant(s.id, s.variants.find((v) => v.audio === 'en').id)); assert.notEqual(e.source.url, s.source.url);
  assert.equal(await code(b.playback.selectVariant(s.id, 'nic')), 'NO_STREAM');
});
test('Varianty: neznámá kvalita jen z nouze, vše nad limitem = nejnižší', all, async () => {
  const b = await make(), s = val(await b.playback.open('m4', 'BEGINNING')), v = s.variants.find((x) => x.id === s.selectedVariantId);
  assert.equal(v.quality, 'HD'); assert.ok(s.variants.some((x) => x.quality === null && x.qualityLabel === 'KinoRip'));
  await b.preferences.update({ ...b.preferences.playback.value, maxQuality: 'SD' });
  const low = val(await b.playback.open('m1', 'BEGINNING')); assert.equal(low.variants.find((x) => x.id === low.selectedVariantId).quality, 'HD');
  assert.equal(new Set(low.variants.map((x) => x.id)).size, low.variants.length);
});
test('Titulky: vždy popisek, formát SRT nebo VTT a adresa serveru', all, async () => {
  const { subtitles } = val(await (await make()).playback.open('m1', 'BEGINNING')); assert.ok(subtitles.length);
  for (const x of subtitles) { assert.ok(x.id && x.label); assert.ok(['application/x-subrip', 'text/vtt'].includes(x.mimeType)); assert.match(x.url, /\/subtitles\//); assert.ok(!('encoding' in x)); }
  assert.equal(subtitles[0].label, 'Čeština');
});
test('Přehrávání: session je úplná a respektuje nastavení', all, async () => {
  const b = await make(); await b.preferences.update({ ...b.preferences.playback.value, maxQuality: 'HD', audioOrder: ['en', 'cs', 'sk'] });
  const s = val(await b.playback.open('m1', 'RESUME'));
  const v = s.variants.find((x) => x.id === s.selectedVariantId);
  assert.equal(v.quality, 'HD'); assert.equal(v.audio, 'en'); assert.equal(s.selectedSubtitleId, 'sub-cs'); assert.ok(s.startPositionMs > 0);
  assert.equal(val(await b.playback.open('m1', 'BEGINNING')).startPositionMs, 0);
});
test('Přehrávání: selectVariant i refresh drží id i pozici, mění zdroj', all, async () => {
  const b = await make(); const s = val(await b.playback.open('m1', 'BEGINNING'));
  b.playback.report(s.id, { type: 'Position', positionMs: 600000, durationMs: 1 });
  const v = val(await b.playback.selectVariant(s.id, s.variants.at(-1).id)); const r = val(await b.playback.refresh(s.id));
  for (const x of [v, r]) { assert.equal(x.id, s.id); assert.equal(x.startPositionMs, 600000); assert.equal(x.selectedVariantId, s.variants.at(-1).id); assert.notEqual(x.source.url, s.source.url); }
});
test('Přehrávání: report se propíše do pokračování, dokoukání posune další díl', all, async () => {
  const b = await make(); const s = val(await b.playback.open('s1e2-4', 'RESUME')); assert.equal(s.next.id, 's1e2-5');
  b.playback.report(s.id, { type: 'Completed', positionMs: s.title.durationMs });
  assert.equal(val(await b.catalog.detail('s1')).primaryPlay.id, 's1e2-5');
  assert.equal(val(await b.playback.open('s1e3-8', 'RESUME')).next, null);
});
test('Přehrávání: chyby zdroje mají vlastní kódy', all, async () => {
  for (const [sc, c, retry] of [['nostream', 'NO_STREAM', false], ['denied', 'SOURCE_DENIED', false], ['limited', 'RATE_LIMITED', true]]) {
    const b = await make(sc), o = await b.playback.open('m1', 'RESUME'); assert.equal(o.error.code, c); assert.equal(o.error.retryable, retry); assert.equal(o.error.retryAfterMs > 0, c === 'RATE_LIMITED');
    val(await b.catalog.detail('m1')); assert.equal(b.session.state.value.type, 'Paired'); // procházet jde dál
  }
});
test('Hledání serveru: nejdřív prázdno, pak vždy celý seznam', all, async () => {
  const one = await until((await make('noserver')).session.findServers(), (l) => l.length === 1); assert.deepEqual(one[0], []);
  const two = await until((await make('servers')).session.findServers(), (l) => l.length === 2); assert.equal(two.at(-1)[0].address, two.at(-2)[0].address); two.at(-1).forEach((x) => assert.ok(x.address && x.name));
  const none = []; const off = (await make('noservers')).session.findServers().observe((l) => none.push(l)); await sleep(60); off(); assert.deepEqual(none, [[]]);
  const cut = []; (await make('servers')).session.findServers().observe((l) => cut.push(l))(); await sleep(60); assert.equal(cut.length, 1);
});
test('Připojení: nalezená i ruční adresa vede do Unpaired, neúspěch stav nemění', all, async () => {
  const b = await make('noservers'); assert.equal(b.session.state.value.type, 'NoServer');
  assert.equal(await code(b.session.connect('192.0.2.1')), 'SERVER_UNREACHABLE'); assert.equal(b.session.state.value.type, 'NoServer');
  const server = val(await b.session.connect('doma.example')); assert.deepEqual(b.session.state.value, { type: 'Unpaired', server });
  const c = await make('servers'), l = (await until(c.session.findServers(), (x) => x.length === 2)).at(-1); val(await c.session.connect(l[1].address)); assert.equal(c.session.state.value.server.name, l[1].name);
});
test('Párování: Preparing → Waiting → Verifying → Done, zrušení ho zastaví', all, async () => {
  const b = await make('unpaired'); const seen = await until(b.session.pairWithPhone(), (s) => s.type === 'Done');
  assert.deepEqual(seen.map((s) => s.type), ['Preparing', 'Waiting', 'Verifying', 'Done']); assert.equal(b.session.state.value.type, 'Paired'); assert.ok(b.session.state.value.deviceName);
  assert.ok(seen[1].url.startsWith(b.session.state.value.server.address));
  const c = await make('unpaired'); c.session.pairWithPhone().observe(() => {})(); await sleep(150); assert.equal(c.session.state.value.type, 'Unpaired');
});
test('Párování: vypršený kód není chyba, přijde nový; bez serveru selže', all, async () => {
  const seen = await until((await make('expired')).session.pairWithPhone(), (s) => s.type === 'Done'), codes = seen.filter((s) => s.type === 'Waiting').map((s) => s.code);
  assert.equal(new Set(codes).size, 2); assert.ok(!seen.some((s) => s.type === 'Failed'));
  assert.equal((await until((await make('noserver')).session.pairWithPhone(), (s) => s.type === 'Failed')).at(-1).error.code, 'SERVER_UNREACHABLE');
});
test('Odpojení: unpair funguje i bez serveru a server si pamatuje', all, async () => {
  for (const sc of ['normal', 'unreachable', 'offline']) { const b = await make(sc), { server } = b.session.state.value; val(await b.session.unpair()); assert.deepEqual(b.session.state.value, { type: 'Unpaired', server }); }
  const b = await make(); val(await b.session.unpair()); for (const x of [b.catalog.detail('m1'), b.playback.open('m1', 'RESUME'), b.library.setWatchlisted('m1', true)]) assert.equal(await code(x), 'DEVICE_REVOKED');
});
test('Odpověď 401: volání vrátí DEVICE_REVOKED a stav přejde do Unpaired', all, async () => {
  const b = await make('revoked'), states = []; b.session.state.observe((s) => states.push(s.type));
  assert.equal(await code(b.catalog.detail('m1')), 'DEVICE_REVOKED'); assert.deepEqual(states, ['Paired', 'Unpaired']);
  await until(b.session.pairWithPhone(), (s) => s.type === 'Done'); val(await b.catalog.detail('m1'));
});
test('Nedostupný server: SERVER_UNREACHABLE, spárování zůstane', all, async () => {
  const b = await make('unreachable'); assert.equal(await code(b.catalog.search('maj')), 'SERVER_UNREACHABLE'); assert.equal(b.session.state.value.type, 'Paired');
});
test('Chyby: kódy i možnost opakování odpovídají Kotlinu', all, async () => {
  const codes = Object.fromEntries([...kt.matchAll(/^    ([A-Z_]+)\((true|false)\)/gm)].map((m) => [m[1], m[2] === 'true']));
  assert.deepEqual(codes, MockBackend.ERRORS); assert.equal(Object.keys(codes).length, 11); assert.deepEqual(Object.keys(codes), Object.keys(MockBackend.ERRORS));
});
test('Řazení: názvy, pole a směr odpovídají Kotlinu', all, async () => {
  assert.deepEqual(Object.fromEntries([...kt.matchAll(/^    (\w+)\(SortField\.(\w+), SortDirection\.(\w+)\)/gm)].map((m) => [m[1], [m[2], m[3]]])), MockBackend.SORTS);
});
test('Kotlin a mock mají stejné porty a metody', all, async () => {
  const b = await make();
  for (const [port, name] of [['SessionPort', 'session'], ['CatalogPort', 'catalog'], ['LibraryPort', 'library'], ['PlaybackPort', 'playback'], ['PreferencesPort', 'preferences']]) {
    const body = kt.split(`interface ${port} {`)[1].split('\n}')[0];
    const members = [...body.matchAll(/^    (?:suspend )?(?:fun|val) (\w+)/gm)].map((m) => m[1]).sort();
    assert.deepEqual(Object.keys(b[name]).sort(), members, port);
  }
});
test('Kotlin a mock mají stejná pole v datech', all, async () => {
  const b = await make(), fields = (c) => { const m = kt.match(new RegExp(`data class ${c}(?:<T>)?\\(([\\s\\S]*?)\\)(?: : \\w+)?\\n(?:\\n|data|/\\*\\*|enum|$)`)); assert.ok(m, c); return [...m[1].matchAll(/val (\w+):/g)].map((x) => x[1]); };
  const same = (o, c) => Object.keys(o).forEach((k) => assert.ok(fields(c).includes(k), `${c} nemá pole ${k}`));
  const d = val(await b.catalog.detail('s1')), s = val(await b.playback.open('s1e2-4', 'RESUME'));
  same(d, 'TitleDetail'); same(d.card, 'TitleCard'); same(d.primaryPlay, 'TitleCard'); same(d.primaryPlay.episode, 'EpisodeRef'); same(s, 'PlaybackSession'); same(s.source, 'MediaSource'); same(s.variants[0], 'Variant'); same(s.subtitles[0], 'Subtitle');
  same(val(await b.catalog.browse({ kind: 'MOVIE' })), 'Page'); same(b.session.state.value.server, 'ServerInfo'); same(b.preferences.playback.value, 'PlaybackPreferences');
});
