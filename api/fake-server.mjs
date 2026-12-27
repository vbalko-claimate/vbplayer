// Falešný domácí server podle openapi.yaml. Data a chování bere z falešného backendu prototypu,
// aby existovala jen jedna sada pravidel. Spuštění: node fake-server.mjs --port 8765 --scenario partial
import { randomBytes } from 'node:crypto';
import { createServer } from 'node:http';
import { pathToFileURL } from 'node:url';
import { parseArgs } from 'node:util';
import '../PRD/design/prototype/art.js';
import '../PRD/design/prototype/mock-backend.js';

const API = '/api/v1';
const STATUS = { NOT_FOUND: 404, SOURCE_DENIED: 403, DEVICE_REVOKED: 401, NO_STREAM: 422, RATE_LIMITED: 429, UNSUPPORTED: 501, SERVICE_DOWN: 502, INTERNAL: 500 };
const SORT_NAME = Object.fromEntries(Object.entries(MockBackend.SORTS).map(([name, [field, dir]]) => [`${field}_${dir}`, name]));
const DEFAULT_DIR = { added: 'desc', rating: 'desc', title: 'asc', year: 'desc' };
/** Řady, jejichž obsah závisí na divákovi. */
const PERSONAL = new Set(['continue', 'watchlist']);
export const SCENARIOS = ['normal', 'slow', 'partial', 'nostream', 'denied', 'limited', 'expired', 'stale'];

class HttpError extends Error { constructor(code, status = STATUS[code], retryAfterMs = null) { super(code); Object.assign(this, { code, status, retryAfterMs }); } }
const bad = () => new HttpError('INTERNAL', 400);

export function createFakeServer({ latency = 1, scenario = 'normal', adapter, name = 'Domácí server', token = () => randomBytes(18).toString('base64url'), now = Date.now, onExchange } = {}) {
  const mock = MockBackend.create({ latency, adapter });
  if (!['expired', 'stale'].includes(scenario)) mock._demo.setScenario(scenario);
  const caps = new Set(mock.contract.capabilities);
  const devices = new Set(), pairings = new Map(), playbacks = new Set(), links = new Map(), linkTokens = new Map();
  const failedOnce = new Set();
  let pairingCount = 0;

  const need = (cap) => { if (!caps.has(cap)) throw new HttpError('UNSUPPORTED'); };
  const unwrap = (o) => { if (!o.ok) throw new HttpError(o.error.code, undefined, o.error.retryAfterMs); return o.value; };

  // ---- podepsané adresy: stejný cíl má stejnou adresu
  const link = (path, target) => {
    const key = JSON.stringify([path, target]);
    if (!linkTokens.has(key)) { const t = token(); linkTokens.set(key, t); links.set(`${path}/${t}`, target); }
    return `${API}/${path}/${linkTokens.get(key)}`;
  };
  const card = ({ art, ...c }) => ({ ...c, art: { ...(c.kind === 'EPISODE' ? { still: link('images', { ...art, wide: true }) } : { poster: link('images', art) }), backdrop: link('images', { ...art, wide: true }) } });
  const session = (s) => {
    playbacks.add(s.id);
    return { ...s, title: card(s.title), next: s.next && card(s.next), source: { ...s.source, url: link('media', s.source.url) }, subtitles: s.subtitles.map((x) => ({ ...x, url: link('subtitles', { mimeType: x.mimeType, id: x.id }) })) };
  };
  const first = (flow, done = () => true) => new Promise((resolve) => { let off, ended = false; off = flow.observe((v) => { if (ended || !done(v)) return; ended = true; resolve(v); queueMicrotask(() => off?.()); }); });

  // ---- párování: telefon tu zastupuje časovač
  function newPairing() {
    const early = scenario === 'expired' && pairingCount === 0, t = now(), code = ['4827', '1593', '7316', '2048'][pairingCount++ % 4], id = token();
    const ttl = early ? 500 * latency : 5 * 60000, confirmAt = early ? Infinity : t + 6900 * latency;
    pairings.set(id, { code, expiresAt: t + ttl, verifyAt: early ? Infinity : t + 6000 * latency, confirmAt });
    return { id, code, page: '/tv', expiresAt: Math.round(t + ttl) };
  }
  function pairingStatus(id) {
    const p = pairings.get(id), t = now(); if (!p) throw new HttpError('NOT_FOUND');
    if (t >= p.confirmAt) { pairings.delete(id); return { status: 'CONFIRMED', token: issueDevice(), deviceName: 'Obývák', serverName: name }; }
    if (t >= p.expiresAt) { pairings.delete(id); return { status: 'EXPIRED' }; }
    return { status: t >= p.verifyAt ? 'VERIFYING' : 'WAITING' };
  }
  const issueDevice = () => { const t = token(); devices.add(t); return t; };

  async function catalog(q) {
    const kind = kindOf(q), sort = q.get('sort') ?? 'added', dir = q.get('direction') ?? DEFAULT_DIR[sort], filters = ['genre', 'letter', 'year'].filter((k) => q.has(k));
    const name = SORT_NAME[`${sort}_${dir}`.toUpperCase()]; if (!name || filters.length > 1) throw bad();
    if (name !== 'RecentlyAdded') need('BROWSE_SORT');
    let filter = { type: 'All' };
    if (q.has('genre')) { need('BROWSE_BY_GENRE'); filter = { type: 'InGenre', id: q.get('genre') }; }
    if (q.has('letter')) { need('BROWSE_BY_LETTER'); filter = { type: 'Letter', letter: q.get('letter') }; }
    if (q.has('year')) { need('BROWSE_BY_YEAR'); filter = { type: 'Year', year: Number(q.get('year')) }; }
    const page = unwrap(await mock.catalog.browse({ kind, filter, sort: name }, q.get('cursor')));
    return { items: page.items.map(card), nextCursor: page.next, total: page.total };
  }
  const kindOf = (q) => { const k = q.get('kind'); if (k !== 'MOVIE' && k !== 'SERIES') throw bad(); return k; };
  const known = (id) => { if (!playbacks.has(id)) throw new HttpError('NOT_FOUND'); return id; };
  const field = (b, k) => { if (typeof b?.[k] !== 'string') throw bad(); return b[k]; };

  async function shelf(id) {
    const all = await first(mock.catalog.home(), (l) => { const s = l.find((x) => x.id === id); return !s || s.content.type !== 'Loading'; });
    const s = all.find((x) => x.id === id); if (!s) throw new HttpError('NOT_FOUND');
    if (s.content.type === 'Failed') {
      // Opakovaný dotaz už projde, stejně jako „Zkusit znovu“ v prototypu.
      if (!failedOnce.has(id)) { failedOnce.add(id); throw new HttpError(s.content.error.code); }
      mock._demo.setScenario('normal'); return shelf(id);
    }
    return { items: (s.content.items ?? []).map(card) };
  }

  const none = { status: 204 }, open = { auth: false };
  const routes = [
    ['GET', '/health', () => ({ body: { status: 'ok', checks: [{ name: 'metadata', status: 'ok', latencyMs: 0 }, { name: 'resolver', status: 'ok', latencyMs: 0 }] } }), open],
    ['POST', '/pairings', () => ({ status: 201, body: newPairing() }), open],
    ['GET', '/pairings/:id', ({ id }) => ({ body: pairingStatus(id) }), open],
    ['DELETE', '/pairings/:id', ({ id }) => { pairings.delete(id); return none; }, open],
    ['GET', '/capabilities', () => ({ body: mock.contract })],
    ['DELETE', '/devices/current', ({ device }) => { devices.delete(device); return none; }],
    ['GET', '/home', async () => ({ body: { shelves: (await first(mock.catalog.home())).map(({ content, ...s }) => ({ ...s, personal: PERSONAL.has(s.id) })) } })],
    ['GET', '/home/shelves/:id', async ({ id }) => ({ body: await shelf(id) })],
    ['GET', '/genres', async ({ query }) => { need('BROWSE_BY_GENRE'); return { body: { items: unwrap(await mock.catalog.genres(kindOf(query))) } }; }],
    ['GET', '/catalog', async ({ query }) => ({ body: await catalog(query) })],
    ['GET', '/search', async ({ query }) => { if (!query.has('q')) throw bad(); return { body: { items: unwrap(await mock.catalog.search(query.get('q'))).map(card) } }; }],
    ['GET', '/titles/:id', async ({ id }) => { const d = unwrap(await mock.catalog.detail(id)); return { body: { card: card(d.card), seasons: d.seasons.map((s) => ({ ...s, episodes: s.episodes.map(card) })), primaryPlay: d.primaryPlay && card(d.primaryPlay) } }; }],
    ['GET', '/titles/:id/similar', async ({ id }) => { need('SIMILAR_TITLES'); return { body: { items: unwrap(await mock.catalog.similar(id)).map(card) } }; }],
    ['GET', '/library', async () => { const l = unwrap(await first(mock.library.library())); return { body: Object.fromEntries(Object.entries(l).map(([k, v]) => [k, v.map(card)])) }; }],
    ['PUT', '/favorites/:id', async ({ id }) => { unwrap(await mock.library.setWatchlisted(id, true)); return none; }],
    ['DELETE', '/favorites/:id', async ({ id }) => { unwrap(await mock.library.setWatchlisted(id, false)); return none; }],
    ['DELETE', '/history/:id', async ({ id }) => { unwrap(await mock.library.removeFromHistory(id)); return none; }],
    ['POST', '/playback', async ({ body }) => ({ body: session(unwrap(await mock.playback.open(field(body, 'titleId'), field(body, 'start')))) })],
    ['POST', '/playback/:id/variant', async ({ id, body }) => ({ body: session(unwrap(await mock.playback.selectVariant(known(id), field(body, 'variantId')))) })],
    ['POST', '/playback/:id/refresh', async ({ id }) => ({ body: session(unwrap(await mock.playback.refresh(known(id)))) })],
    ['POST', '/playback/:id/events', ({ id, body }) => { field(body, 'type'); mock.playback.report(known(id), body); return none; }],
    ['GET', '/preferences', () => ({ body: mock.preferences.playback.value })],
    ['PUT', '/preferences', async ({ body }) => { field(body, 'maxQuality'); await mock.preferences.update(body); return none; }],
    ['GET', '/images/:id', ({ id }) => { const a = target('images', id); return { raw: decodeURIComponent((a.wide ? ART.wide(a) : ART.poster(a)).slice('url("data:image/svg+xml,'.length, -2)), type: 'image/svg+xml' }; }, open],
    // Video je jen výplň: ověří Range a vypršení adresy, přehrát se nedá.
    ['GET', '/media/:id', ({ id, req }) => { target('media', id); return ranged(Buffer.alloc(4096, 7), req.headers.range); }, open],
    ['GET', '/subtitles/:id', ({ id }) => { const s = target('subtitles', id), vtt = s.mimeType === 'text/vtt', c = vtt ? '.' : ','; return { raw: `${vtt ? 'WEBVTT\n\n' : '1\n'}00:00:01${c}000 --> 00:00:04${c}000\nPříliš žluťoučký kůň\n`, type: `${s.mimeType}; charset=utf-8` }; }, open],
  ].map(([method, path, handler, o]) => ({ method, path, handler, auth: o?.auth ?? true, re: new RegExp(`^${path.replace(':id', '([^/]+)')}$`) }));

  function target(path, id) { const t = links.get(`${path}/${id}`); if (!t) throw new HttpError('NOT_FOUND'); return t; }
  function ranged(data, range) {
    const base = { type: 'video/mp4', headers: { 'accept-ranges': 'bytes' } }, m = /^bytes=(\d*)-(\d*)$/.exec(range ?? '');
    if (!m || (!m[1] && !m[2])) return { ...base, raw: data };
    const from = m[1] ? Number(m[1]) : Math.max(0, data.length - Number(m[2])), to = m[1] && m[2] ? Math.min(Number(m[2]), data.length - 1) : data.length - 1;
    if (from > to) return { status: 416, headers: { 'content-range': `bytes */${data.length}` } };
    return { ...base, status: 206, raw: data.subarray(from, to + 1), headers: { ...base.headers, 'content-range': `bytes ${from}-${to}/${data.length}` } };
  }

  async function readBody(req) {
    const parts = []; let size = 0;
    for await (const p of req) { size += p.length; if (size > 65536) throw bad(); parts.push(p); }
    if (!size) return undefined;
    try { return JSON.parse(Buffer.concat(parts).toString('utf8')); } catch { throw bad(); }
  }
  async function handle(req, url, route, body) {
    if (!route) throw new HttpError('NOT_FOUND');
    const device = /^Bearer (.+)$/.exec(req.headers.authorization ?? '')?.[1];
    if (route.auth && !devices.has(device)) throw new HttpError('DEVICE_REVOKED');
    const res = await route.handler({ id: decodeURIComponent(route.re.exec(url.pathname.slice(API.length))[1] ?? ''), query: url.searchParams, body, device, req });
    if (scenario === 'stale' && req.method === 'GET' && route.auth && res.body?.items) res.headers = { ...res.headers, 'x-stale': 'true' };
    return res;
  }

  const server = createServer(async (req, res) => {
    const url = new URL(req.url, 'http://localhost'), route = url.pathname.startsWith(API) ? routes.find((r) => r.method === req.method && r.re.test(url.pathname.slice(API.length))) : undefined;
    let body, out;
    try { body = await readBody(req); out = await handle(req, url, route, body); } catch (e) {
      const known = e instanceof HttpError; if (!known) console.error(e);
      out = { status: known ? e.status : 500, body: { code: known ? e.code : 'INTERNAL', message: known ? e.code : 'Neočekávaná chyba', details: null }, headers: e.retryAfterMs ? { 'retry-after': String(Math.ceil(e.retryAfterMs / 1000)) } : {} };
    }
    const status = out.status ?? 200, headers = { 'cache-control': 'no-store', ...out.headers }, payload = out.body !== undefined ? JSON.stringify(out.body) : out.raw;
    if (payload !== undefined) headers['content-type'] = out.body !== undefined ? 'application/json; charset=utf-8' : out.type;
    onExchange?.({ method: req.method, path: route ? route.path.replace(':id', '{}') : null, url: url.pathname, query: url.searchParams, requestBody: body, status, headers, body: payload === undefined ? undefined : JSON.parse(out.body !== undefined ? payload : 'null') });
    res.writeHead(status, headers); res.end(payload);
  });

  return { server, issueDevice, name, revokeAll: () => devices.clear(), async listen(port = 0, host = '127.0.0.1') { await new Promise((ok, no) => { server.once('error', no); server.listen(port, host, ok); }); return `http://${host}:${server.address().port}`; } };
}

if (process.argv[1] && import.meta.url === pathToFileURL(process.argv[1]).href) {
  const { values } = parseArgs({ options: { port: { type: 'string', default: '8765' }, scenario: { type: 'string', default: 'normal' } } });
  if (!SCENARIOS.includes(values.scenario)) { console.error(`Neznámá situace. Na výběr: ${SCENARIOS.join(', ')}`); process.exit(1); }
  // Jen pro tento počítač: párování se tu potvrzuje samo, do sítě nepatří. Z emulátoru je to http://10.0.2.2.
  console.log(`Falešný server: ${await createFakeServer({ scenario: values.scenario }).listen(Number(values.port))}${API}/health`);
}
