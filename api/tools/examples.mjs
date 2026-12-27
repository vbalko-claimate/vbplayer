// Příklady k openapi.yaml ze skutečných odpovědí falešného serveru: node tools/examples.mjs
import { writeFileSync } from 'node:fs';
import { createFakeServer } from '../fake-server.mjs';

let n = 0; const T = 1798761600000; let clock = T;
const s = createFakeServer({ latency: 0.01, token: () => `priklad-${String(++n).padStart(3, '0')}`, now: () => clock });
const base = await s.listen(); let token;
const call = async (path, method = 'GET', body) => (await fetch(`${base}/api/v1${path}`, { method, headers: { ...(token && { authorization: `Bearer ${token}` }) }, body: body && JSON.stringify(body) })).json();
const save = (name, value) => writeFileSync(new URL(`../examples/${name}.json`, import.meta.url), JSON.stringify(value, null, 2) + '\n');
const cut = (list, k) => list.slice(0, k);

save('health', await call('/health')); save('error', await call('/home'));
const p = await call('/pairings', 'POST'); save('pairing', p);
clock += 60000; const done = await call(`/pairings/${p.id}`); save('pairing-confirmed', done); token = done.token;
for (const [name, path] of [['capabilities', '/capabilities'], ['home', '/home'], ['genres', '/genres?kind=MOVIE'], ['title-movie', '/titles/m1'], ['preferences', '/preferences']]) save(name, await call(path));
const page = await call('/catalog?kind=MOVIE'); save('catalog', { ...page, items: cut(page.items, 2) });
save('titles', { items: cut((await call('/search?q=maj')).items, 2) });
const d = await call('/titles/s1'); save('title-series', { ...d, seasons: cut(d.seasons, 1).map((x) => ({ ...x, episodes: cut(x.episodes, 2) })) });
const l = await call('/library'); save('library', Object.fromEntries(Object.entries(l).map(([k, v]) => [k, cut(v, 1)])));
save('playback', await call('/playback', 'POST', { titleId: 's1e2-4', start: 'RESUME' }));
s.server.close(); s.server.closeAllConnections();
