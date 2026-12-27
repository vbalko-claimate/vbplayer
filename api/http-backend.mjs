// Kontrakt TvBackend nad HTTP: vzor pro :backend-http v Kotlinu a důkaz, že openapi.yaml na kontrakt stačí.
// Síť, hledání serverů a úložiště dostává zvenku, v televizi je dodá Android.
import '../PRD/design/prototype/mock-backend.js';

const { ERRORS, SORTS } = MockBackend;
const FROM_SERVER = new Set(['SERVICE_DOWN', 'SOURCE_DENIED', 'DEVICE_REVOKED', 'NOT_FOUND', 'NO_STREAM', 'RATE_LIMITED', 'UNSUPPORTED', 'INTERNAL']);
const NETWORK = new Set(['OFFLINE', 'TIMEOUT', 'SERVER_UNREACHABLE']);
const err = (code, retryAfterMs = null, diagnostic = null) => ({ code, retryable: ERRORS[code], diagnostic, retryAfterMs });
const fail = (code, ...x) => ({ ok: false, error: err(code, ...x) });
const ok = (value, stale = false) => ({ ok: true, value, stale });
const map = (o, f) => (o.ok ? ok(f(o.value), o.stale) : o);
const seg = encodeURIComponent;
const DEFAULT_PREFS = { maxQuality: 'FHD', audioOrder: ['cs', 'sk', 'en'], subtitlesWhenForeign: true, autoplayNext: true, serverLocation: null };

function state(init) { let v = init; const subs = new Set(); return { get value() { return v; }, set(n) { v = n; subs.forEach((f) => f(n)); }, observe(f) { subs.add(f); f(v); return () => subs.delete(f); } }; }

/**
 * @param saved uložený stav z minula: { server, token, deviceName, contract, preferences, shelves }
 * @param save zavolá se při každé změně, null = nic neukládat
 */
export function createHttpBackend({ fetch = globalThis.fetch, online = () => true, discover, saved = {}, save = () => {}, timeoutMs = 15000, openTimeoutMs = 20000, pollMs = 1500 }) {
  let mem = { ...saved };
  const store = (patch) => { mem = { ...mem, ...patch }; save(mem); };
  const session = state(mem.token ? { type: 'Paired', server: mem.server, deviceName: mem.deviceName } : mem.server ? { type: 'Unpaired', server: mem.server } : { type: 'NoServer' });
  const prefs = state(mem.preferences ?? DEFAULT_PREFS);
  const changes = new Set(), changed = () => changes.forEach((f) => f());
  let found = [];

  // ---- jedno volání
  async function http(method, path, { body, address = mem.server?.address, token = mem.token, timeout = timeoutMs } = {}) {
    if (!online()) return fail('OFFLINE');
    let res, data;
    try {
      res = await fetch(`${address}/api/v1${path}`, { method, headers: { ...(token && { authorization: `Bearer ${token}` }), ...(body !== undefined && { 'content-type': 'application/json' }) }, body: body === undefined ? undefined : JSON.stringify(body), signal: AbortSignal.timeout(timeout) });
      const text = await res.text(); data = text ? JSON.parse(text) : null;
    } catch (e) {
      if (e.name === 'TimeoutError') return fail('TIMEOUT');
      if (e instanceof SyntaxError) return fail('SERVICE_DOWN', null, `HTTP ${res.status}, tělo není JSON`);
      return fail(online() ? 'SERVER_UNREACHABLE' : 'OFFLINE');
    }
    if (res.ok) return ok(data, res.headers.get('x-stale') === 'true');
    const code = FROM_SERVER.has(data?.code) ? data.code : 'INTERNAL';
    return fail(code, code === 'RATE_LIMITED' ? 1000 * (Number(res.headers.get('retry-after')) || 1) : null, `HTTP ${res.status}`);
  }
  /** Volání spárované televize. */
  async function api(method, path, opts) {
    if (!online()) return fail('OFFLINE');
    const token = mem.token; if (!token) return fail(mem.server ? 'DEVICE_REVOKED' : 'SERVER_UNREACHABLE');
    if (!lastReportFailed) await flush(); // zápis pozice má přednost, aby čtení po něm vidělo nový stav
    // Nastavení změněné bez sítě musí na server dřív, než podle něj vybere kvalitu a zvuk.
    if (mem.unsentPreferences && path !== '/preferences') await sendPreferences();
    const o = await http(method, path, opts);
    // Opožděná odpověď na starý token nesmí zrušit nové spárování.
    if (!o.ok && o.error.code === 'DEVICE_REVOKED' && mem.token === token) forget();
    if (o.ok && reports.size) { lastReportFailed = false; void flush(); }
    return map(o, absolute);
  }
  /** Adresy z API jsou relativní, UI dostane hotové. */
  function absolute(x) {
    if (Array.isArray(x)) return x.map(absolute);
    if (x && typeof x === 'object') return Object.fromEntries(Object.entries(x).map(([k, v]) => [k, absolute(v)]));
    return typeof x === 'string' && x.startsWith('/api/v1/') ? mem.server.address + x : x;
  }
  function forget() { reports.clear(); store({ token: null, deviceName: null }); session.set({ type: 'Unpaired', server: mem.server }); }

  async function sendPreferences() { const v = mem.preferences, o = await api('PUT', '/preferences', { body: v }); if (o.ok && mem.preferences === v) store({ unsentPreferences: false }); }

  // ---- hlášení pozice: fronta, která přežije výpadek a posílá jen to podstatné
  const reports = new Map(); let sending = null, lastReportFailed = false;
  function report(id, event) {
    if (!mem.token) return;
    const q = reports.get(id) ?? []; if (event.type === 'Started' && q.length) return;
    // Novější pozice nahradí starší. Dokoukání se zahodit nesmí, posouvá další díl.
    if (q.length && q.at(-1).type !== 'Completed') q.pop();
    q.push(event); reports.set(id, q); void flush();
  }
  function flush() { if (!reports.size) return null; return sending ??= (async () => {
    let notify = false; await null; // jinak by se `sending` vynulovalo dřív, než se nastaví
    try {
      while (reports.size) {
        const [id, q] = reports.entries().next().value, event = q[0], token = mem.token;
        const o = await http('POST', `/playback/${seg(id)}/events`, { body: event });
        if (mem.token !== token) return;
        if (!o.ok && o.error.code === 'DEVICE_REVOKED') return forget();
        if (!o.ok && (NETWORK.has(o.error.code) || ['SERVICE_DOWN', 'RATE_LIMITED'].includes(o.error.code))) { lastReportFailed = true; return; }
        lastReportFailed = false; if (event.type !== 'Position') notify = true;
        const at = q.indexOf(event); if (at >= 0) q.splice(at, 1); if (!q.length) reports.delete(id);
      }
    } finally { sending = null; if (notify) changed(); }
  })(); }

  // ---- Domů: seznam řad je v paměti, proto má první emise vždy všechny
  const homes = new Set();
  function home() { return { observe(cb) {
    let live = true; const defs = mem.shelves ?? [];
    let shelves = defs.map(({ personal, ...s }) => ({ ...s, content: { type: 'Loading' } }));
    const put = (id, content) => { if (!live) return; shelves = shelves.map((s) => (s.id === id ? { ...s, content } : s)); cb(structuredClone(shelves)); };
    const load = async (id, quiet) => { const o = await api('GET', `/home/shelves/${seg(id)}`); if (o.ok) put(id, o.value.items.length ? { type: 'Ready', items: o.value.items } : { type: 'Empty' }); else if (!quiet) put(id, { type: 'Failed', error: o.error }); };
    const h = { retry(id) { if (defs.some((d) => d.id === id)) { put(id, { type: 'Loading' }); void load(id); } } };
    const refresh = () => defs.filter((d) => d.personal).forEach((d) => { if (['Ready', 'Empty'].includes(shelves.find((s) => s.id === d.id).content.type)) void load(d.id, true); });
    homes.add(h); changes.add(refresh); cb(structuredClone(shelves)); defs.forEach((d) => void load(d.id));
    // Nové pořadí řad platí až pro příští otevření, pod fokusem se nic nehýbe.
    void api('GET', '/home').then((o) => { if (o.ok) store({ shelves: o.value.shelves }); });
    return () => { live = false; homes.delete(h); changes.delete(refresh); };
  } }; }

  const write = async (method, path) => { const o = await api(method, path); if (o.ok) changed(); return map(o, () => null); };
  const address = (a) => { const t = a.trim().toLowerCase().replace(/\/+$/, ''); return /^https?:\/\//.test(t) ? t : `https://${t}`; };
  const isHealth = (h) => ['ok', 'degraded', 'down'].includes(h?.status) && Array.isArray(h.checks);

  function pairWithPhone() { return { observe(cb) {
    let live = true, id = null, timer, wake; const server = mem.server, emit = (x) => { if (live) cb(x); };
    const pause = () => new Promise((r) => { wake = r; timer = setTimeout(r, pollMs); });
    const cancel = () => { if (id) void http('DELETE', `/pairings/${seg(id)}`, { address: server.address, token: null }); id = null; };
    (async () => {
      emit({ type: 'Preparing' });
      if (session.value.type !== 'Unpaired') return emit({ type: 'Failed', error: err(session.value.type === 'NoServer' ? 'SERVER_UNREACHABLE' : 'INTERNAL') });
      const call = (method, path) => http(method, path, { address: server.address, token: null });
      while (live) {
        const p = await call('POST', '/pairings'); if (!p.ok) return emit({ type: 'Failed', error: p.error });
        id = p.value.id; if (!live) return cancel();
        emit({ type: 'Waiting', url: server.address + p.value.page, code: p.value.code, expiresAtEpochMs: p.value.expiresAt });
        let verifying = false, s;
        do {
          await pause(); if (!live) return;
          s = await call('GET', `/pairings/${seg(id)}`);
          // Krátký výpadek sítě kód neruší, zkusí se to znovu.
          if (!s.ok && !NETWORK.has(s.error.code)) { id = null; return emit({ type: 'Failed', error: s.error }); }
          if (s.ok && ['VERIFYING', 'CONFIRMED'].includes(s.value.status) && !verifying) { verifying = true; emit({ type: 'Verifying' }); }
        } while (live && (!s.ok || ['WAITING', 'VERIFYING'].includes(s.value.status)));
        id = null; if (s.value?.status !== 'CONFIRMED') continue; // kód vypršel, přijde nový
        const { token, deviceName, serverName } = s.value, base = await bootstrap(server.address, token);
        if (!base.ok || !live) { void http('DELETE', '/devices/current', { address: server.address, token }); return emit({ type: 'Failed', error: base.error }); }
        const named = { ...server, name: serverName };
        store({ server: named, token, deviceName, unsentPreferences: false, ...base.value }); prefs.set(base.value.preferences);
        session.set({ type: 'Paired', server: named, deviceName }); emit({ type: 'Done' }); live = false;
      }
    })();
    return () => { if (!live) return; live = false; clearTimeout(timer); wake?.(); cancel(); };
  } }; }
  /** Co musí televize znát, než ukáže Domů. */
  async function bootstrap(addr, token) {
    const [contract, preferences, h] = await Promise.all(['/capabilities', '/preferences', '/home'].map((p) => http('GET', p, { address: addr, token })));
    return [contract, preferences, h].find((o) => !o.ok) ?? ok({ contract: contract.value, preferences: preferences.value, shelves: h.value.shelves });
  }

  return {
    /** Platí ve stavu Paired. Před spárováním server neznáme, proto je prázdný. */
    get contract() { return mem.contract ?? { major: 1, minor: 0, capabilities: [] }; },
    session: {
      state: session,
      findServers: () => ({ observe: (cb) => discover((l) => { found = l; cb(l); }) }),
      async connect(a) {
        const addr = address(a), o = await http('GET', '/health', { address: addr, token: null });
        if (!o.ok) return fail(['OFFLINE', 'TIMEOUT'].includes(o.error.code) ? o.error.code : 'SERVER_UNREACHABLE');
        if (!isHealth(o.value)) return fail('SERVER_UNREACHABLE', null, 'na adrese běží něco jiného');
        // Veřejný health název neprozradí. U ruční adresy ho nahradí adresa, po spárování přijde skutečný.
        const server = found.find((s) => address(s.address) === addr) ?? { address: addr, name: addr.replace(/^https?:\/\//, '') };
        reports.clear(); store({ server, token: null, deviceName: null }); session.set({ type: 'Unpaired', server }); return ok(server);
      },
      pairWithPhone,
      async unpair() { const { token } = mem; if (!token) return ok(null); forget(); await http('DELETE', '/devices/current', { token, timeout: Math.min(timeoutMs, 3000) }); return ok(null); },
    },
    catalog: {
      home, async retryShelf(id) { homes.forEach((h) => h.retry(id)); },
      genres: async (kind) => map(await api('GET', `/genres?kind=${kind}`), (v) => v.items),
      async browse({ kind, filter = { type: 'All' }, sort = 'RecentlyAdded' }, after = null) {
        const [f, d] = SORTS[sort], q = new URLSearchParams({ kind, sort: f.toLowerCase(), direction: d.toLowerCase() });
        if (filter.type === 'InGenre') q.set('genre', filter.id); if (filter.type === 'Letter') q.set('letter', filter.letter); if (filter.type === 'Year') q.set('year', filter.year); if (after) q.set('cursor', after);
        return map(await api('GET', `/catalog?${q}`), ({ items, nextCursor, total }) => ({ items, next: nextCursor, total: total ?? null }));
      },
      search: async (text) => map(await api('GET', `/search?q=${seg(text)}`), (v) => v.items),
      detail: (id) => api('GET', `/titles/${seg(id)}`),
      similar: async (id) => map(await api('GET', `/titles/${seg(id)}/similar`), (v) => v.items),
    },
    library: {
      library: () => ({ observe(cb) { let live = true; const load = async () => { const o = await api('GET', '/library'); if (live) cb(o); }; changes.add(load); void load(); return () => { live = false; changes.delete(load); }; } }),
      setWatchlisted: (id, wanted) => write(wanted ? 'PUT' : 'DELETE', `/favorites/${seg(id)}`),
      removeFromHistory: (id) => write('DELETE', `/history/${seg(id)}`),
    },
    playback: {
      open: (titleId, start) => api('POST', '/playback', { body: { titleId, start }, timeout: openTimeoutMs }),
      selectVariant: (id, variantId) => api('POST', `/playback/${seg(id)}/variant`, { body: { variantId }, timeout: openTimeoutMs }),
      refresh: (id) => api('POST', `/playback/${seg(id)}/refresh`, { timeout: openTimeoutMs }),
      report,
    },
    preferences: { playback: prefs, async update(v) { prefs.set(structuredClone(v)); store({ preferences: structuredClone(v), unsentPreferences: true }); await sendPreferences(); } },
  };
}
