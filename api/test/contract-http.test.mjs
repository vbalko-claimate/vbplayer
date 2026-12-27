// Pravidla kontraktu přes HTTP: stejný soubor testů jako u prototypu, jiný backend. K tomu to, co je vidět jen na síti.
import assert from 'node:assert/strict';
import test, { after } from 'node:test';
import { home, LATENCY, operations, statuses, used, violations } from './harness.mjs';

globalThis.CONTRACT_BACKEND = async (scenario, opts) => (await home(scenario, opts)).backend;
await import('../../PRD/design/contract/contract-tests.mjs');

const all = { concurrency: true };
const sleep = (ms) => new Promise((r) => setTimeout(r, ms));
const val = (o) => { assert.equal(o.ok, true, JSON.stringify(o)); return o.value; };
const seen = (flow, done, ms = 3000) => new Promise((res, rej) => { const l = []; let off; const t = setTimeout(() => { off?.(); rej(new Error('flow nedoběhl')); }, ms); off = flow.observe((v) => { l.push(v); if (done(v, l)) { clearTimeout(t); queueMicrotask(() => off?.()); res(l); } }); });

test('HTTP: bez tokenu projde jen health a párování', all, async () => {
  const { base } = await home();
  for (const op of operations) {
    const res = await fetch(`${base}/api/v1${op.path.replace(/\{\w+\}/g, 'x')}`, { method: op.method });
    if (op.security?.length === 0) assert.notEqual(res.status, 401, op.operationId); else assert.equal(res.status, 401, op.operationId);
    await res.arrayBuffer();
  }
  assert.equal((await fetch(`${base}/api/v1/nic`)).status, 404);
});
test('HTTP: Domů má bez sítě hned všechny řady, i po restartu', all, async () => {
  const h = await home(); h.net.online = false;
  const [first] = await seen(h.restart().catalog.home(), () => true); assert.equal(first.length, 7); assert.ok(first.every((s) => s.content.type === 'Loading'));
});
test('HTTP: hlášení po výpadku doručí poslední stav, dokoukání se neztratí', all, async () => {
  const h = await home(), b = h.backend, s = val(await b.playback.open('s1e2-4', 'RESUME')); h.net.reachable = false; h.log.length = 0;
  for (const positionMs of [600000, 630000, 660000]) b.playback.report(s.id, { type: 'Position', positionMs, durationMs: s.title.durationMs });
  b.playback.report(s.id, { type: 'Completed', positionMs: s.title.durationMs }); await sleep(20); assert.equal(h.log.length, 0);
  h.net.reachable = true; val(await b.catalog.genres('MOVIE'));
  for (let i = 0; i < 50 && !h.log.some((x) => x.requestBody?.type === 'Completed'); i++) await sleep(10);
  assert.deepEqual(h.log.filter((x) => x.path === '/playback/{}/events').map((x) => x.requestBody.type), ['Completed']);
  assert.equal(val(await b.catalog.detail('s1')).primaryPlay.id, 's1e2-5');
});
test('HTTP: nastavení změněné bez sítě dorazí před dalším přehráním', all, async () => {
  const h = await home(), b = h.backend; h.net.online = false; await b.preferences.update({ ...b.preferences.playback.value, maxQuality: 'HD' }); assert.equal(b.preferences.playback.value.maxQuality, 'HD');
  h.net.online = true; const s = val(await h.restart().playback.open('m1', 'BEGINNING')); assert.equal(s.variants.find((v) => v.id === s.selectedVariantId).quality, 'HD');
});
test('HTTP: zápis se sám propíše do Domů i do Mého seznamu', all, async () => {
  const { backend: b } = await home(), settled = (l) => l.every((s) => s.content.type !== 'Loading'), row = (l) => l.find((s) => s.id === 'watchlist').content.items.map((t) => t.id);
  let wrote = false;
  const homeSeen = seen(b.catalog.home(), (l) => { if (settled(l) && !wrote) { wrote = true; void b.library.setWatchlisted('m2', true); } return wrote && settled(l) && row(l).includes('m2'); });
  const libSeen = seen(b.library.library(), (o) => o.ok && o.value.watchlist.some((t) => t.id === 'm2'));
  await Promise.all([homeSeen, libSeen]);
});
test('HTTP: zrušené párování zneplatní kód', all, async () => {
  const h = await home('unpaired'); await new Promise((done) => { const off = h.backend.session.pairWithPhone().observe((p) => { if (p.type === 'Waiting') { queueMicrotask(() => { off(); done(); }); } }); });
  for (let i = 0; i < 50 && !h.log.some((x) => x.method === 'DELETE'); i++) await sleep(5);
  assert.ok(h.log.some((x) => x.method === 'DELETE' && x.path === '/pairings/{}')); await sleep(6900 * LATENCY + 30); assert.equal(h.backend.session.state.value.type, 'Unpaired');
});
test('HTTP: krátký výpadek při párování kód neruší', all, async () => {
  const h = await home('unpaired'); const l = await seen(h.backend.session.pairWithPhone(), (p) => { if (p.type === 'Waiting') { h.net.reachable = false; setTimeout(() => { h.net.reachable = true; }, 15); } return p.type === 'Done'; });
  assert.equal(l.filter((p) => p.type === 'Waiting').length, 1);
});
test('HTTP: token se vydá jen jednou a po spárování přežije restart', all, async () => {
  const h = await home('unpaired'); await seen(h.backend.session.pairWithPhone(), (p) => p.type === 'Done');
  const id = h.log.find((x) => x.body?.status === 'CONFIRMED').url; assert.equal((await fetch(h.base + id)).status, 404);
  const b = h.restart(); assert.equal(b.session.state.value.type, 'Paired'); assert.ok(b.contract.capabilities.includes('WATCHLIST')); val(await b.catalog.detail('m1'));
});
test('HTTP: schopnosti jsou známé až po spárování', all, async () => {
  const { backend: b } = await home('unpaired', { adapter: { year: false } }); assert.deepEqual(b.contract.capabilities, []);
  await seen(b.session.pairWithPhone(), (p) => p.type === 'Done'); assert.ok(b.contract.capabilities.includes('BROWSE_SORT') && !b.contract.capabilities.includes('BROWSE_BY_YEAR'));
});
test('HTTP: chybějící schopnost vrátí UNSUPPORTED', all, async () => {
  const { backend: b } = await home('normal', { adapter: { genre: false, letter: false, year: false, sort: false, similar: false } }), q = { kind: 'MOVIE' };
  for (const o of [await b.catalog.genres('MOVIE'), await b.catalog.similar('m1'), await b.catalog.browse({ ...q, sort: 'TopRated' }), await b.catalog.browse({ ...q, filter: { type: 'Year', year: 2024 } }), await b.catalog.browse({ ...q, filter: { type: 'Letter', letter: 'P' } }), await b.catalog.browse({ ...q, filter: { type: 'InGenre', id: 'drama' } })]) assert.equal(o.error?.code, 'UNSUPPORTED');
  val(await b.catalog.browse(q));
});
test('HTTP: pomalý server je TIMEOUT, starší data jsou označená', all, async () => {
  const slow = await home('slow', { client: { timeoutMs: 5 } }); assert.equal((await slow.backend.catalog.detail('m1')).error.code, 'TIMEOUT');
  const stale = await home('stale'); assert.equal((await stale.backend.catalog.search('maj')).stale, true); assert.equal((await (await home()).backend.catalog.search('maj')).stale, false);
});
test('HTTP: na adrese běží něco jiného → SERVER_UNREACHABLE', all, async () => {
  for (const body of ['<html></html>', '{"status":"fajn"}', '']) { const h = await home('noserver', { client: { fetch: async () => new Response(body) } }); assert.equal((await h.backend.session.connect('cokoli.example')).error.code, 'SERVER_UNREACHABLE'); assert.equal(h.backend.session.state.value.type, 'NoServer'); }
});
test('HTTP: opožděná 401 na starý token nezruší nové spárování', all, async () => {
  const h = await home('normal'); let release; const gate = new Promise((r) => { release = r; }); let hold = true;
  const b = (await import('../http-backend.mjs')).createHttpBackend({ saved: h.disk.saved, pollMs: 2, discover: () => () => {}, fetch: async (u, i) => { const r = await h.fetch(u, i); if (hold && String(u).includes('/titles/')) { hold = false; await gate; } return r; } });
  h.server.revokeAll(); const late = b.catalog.detail('m1'); await sleep(20); await b.session.unpair();
  await seen(b.session.pairWithPhone(), (p) => p.type === 'Done'); release(); assert.equal((await late).error.code, 'DEVICE_REVOKED'); assert.equal(b.session.state.value.type, 'Paired');
});
test('HTTP: video umí Range, obrázky a titulky jdou bez hlavičky, stará adresa neplatí', all, async () => {
  const h = await home(), s = val(await h.backend.playback.open('m1', 'BEGINNING')), full = await h.fetch(s.source.url); assert.equal(full.status, 200); assert.equal((await full.arrayBuffer()).byteLength, 4096);
  const part = await h.fetch(s.source.url, { headers: { range: 'bytes=100-199' } }); assert.equal(part.status, 206); assert.equal(part.headers.get('content-range'), 'bytes 100-199/4096'); assert.equal((await part.arrayBuffer()).byteLength, 100);
  assert.equal((await h.fetch(s.source.url, { headers: { range: 'bytes=9999-' } })).status, 416);
  const sub = await h.fetch(s.subtitles[0].url); assert.match(sub.headers.get('content-type'), /utf-8/); assert.match(await sub.text(), /žluťoučký/);
  assert.match(await (await h.fetch(s.title.art.poster)).text(), /^<svg/);
  assert.equal((await h.fetch(s.source.url + 'x')).status, 404);
});
test('HTTP: vymyšlené a příliš velké požadavky skončí 400, ne pádem', all, async () => {
  const h = await home(), headers = { authorization: `Bearer ${h.disk.saved.token}` }, get = (p, i) => fetch(`${h.base}/api/v1${p}`, { headers, ...i });
  for (const [p, i] of [['/catalog?kind=NIC'], ['/catalog?kind=MOVIE&sort=nic'], ['/catalog?kind=MOVIE&genre=drama&year=2024'], ['/playback', { method: 'POST', body: '{' }], ['/playback', { method: 'POST', body: '{}' }], ['/playback', { method: 'POST', body: `"${'x'.repeat(70000)}"` }]]) assert.equal((await get(p, i)).status, 400, p);
});

after(() => {
  assert.deepEqual([...new Set(violations)].slice(0, 10), [], 'výměny neodpovídají openapi.yaml');
  const missing = operations.map((o) => o.operationId).filter((id) => ![...statuses].some((s) => s.startsWith(id + ' 2')));
  assert.deepEqual(missing, [], 'tahle volání žádný test úspěšně nepoužil'); assert.ok(used.size === operations.length);
});
