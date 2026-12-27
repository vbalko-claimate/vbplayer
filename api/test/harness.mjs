// Spojí HTTP klienta s falešným serverem. Situace, které vznikají v televizi (bez sítě, hledání serverů),
// napodobuje tady, ostatní dělá server. Každou výměnu kontroluje proti openapi.yaml.
import { readFileSync } from 'node:fs';
import Ajv from 'ajv/dist/2020.js';
import addFormats from 'ajv-formats';
import { parse } from 'yaml';
import { createFakeServer, SCENARIOS } from '../fake-server.mjs';
import { createHttpBackend } from '../http-backend.mjs';

export const spec = parse(readFileSync(new URL('../openapi.yaml', import.meta.url), 'utf8'), { merge: true });
const ajv = addFormats(new Ajv({ strict: false, allErrors: true })); ajv.addSchema(spec, 'spec');
const deref = (x) => (x?.$ref ? x.$ref.slice(2).split('/').reduce((o, k) => o[k], spec) : x);
const compiled = new Map();
export function check(schema, value) {
  const key = JSON.stringify(schema);
  if (!compiled.has(key)) compiled.set(key, ajv.compile(JSON.parse(key.replaceAll('"#/', '"spec#/'))));
  const v = compiled.get(key); return v(value) ? null : ajv.errorsText(v.errors.slice(0, 5));
}

export const operations = Object.entries(spec.paths).flatMap(([path, item]) => ['get', 'post', 'put', 'delete'].filter((m) => item[m]).map((m) => ({ ...item[m], method: m.toUpperCase(), path, parameters: [...(item.parameters ?? []), ...(item[m].parameters ?? [])].map(deref) })));
const shape = (p) => p.replace(/\{\w*\}/g, '{}');

export const violations = [], used = new Set(), statuses = new Set();
export function inspect(x) {
  if (x.path === null) return; // adresa mimo rozhraní, zkouší to jen test 404
  const op = operations.find((o) => o.method === x.method && shape(o.path) === x.path), say = (t) => violations.push(`${x.method} ${x.url} ${x.status}: ${t}`);
  if (!op) return say('chybí v openapi.yaml');
  used.add(op.operationId); statuses.add(`${op.operationId} ${x.status}`);
  const res = deref(op.responses[x.status]); if (!res) return say('nepopsaný stav');
  for (const [name, h] of Object.entries(res.headers ?? {})) { const d = deref(h), v = x.headers[name.toLowerCase()]; if (d.required && v === undefined) say(`chybí hlavička ${name}`); }
  const json = res.content?.['application/json'];
  if (json) { const e = check(json.schema, x.body); if (e) say(e); } else if (x.body !== undefined && x.body !== null) say('tělo navíc');
  if (x.status >= 400) return; // u odmítnutého požadavku se jeho tvar nehodnotí
  const params = op.parameters.filter((p) => p.in === 'query');
  for (const p of params) { const v = x.query.get(p.name); if (v === null) { if (p.required) say(`chybí ${p.name}`); } else { const e = check(p.schema, p.schema.type === 'integer' ? Number(v) : v); if (e) say(`${p.name}: ${e}`); } }
  for (const k of x.query.keys()) if (!params.some((p) => p.name === k)) say(`nepopsaný parametr ${k}`);
  const body = op.requestBody?.content['application/json'].schema;
  if (body) { const e = check(body, x.requestBody); if (e) say(`požadavek: ${e}`); } else if (x.requestBody !== undefined) say('nepopsané tělo požadavku');
}

export const LATENCY = 0.01;
const HOSTS = { 'https://doma.example': 'Domácí server', 'https://chata.example': 'Server na chatě' };

/** Televize v domácí síti se dvěma servery. `net` jde měnit za běhu. */
export async function home(scenario = 'normal', opts = {}) {
  const net = { online: true, reachable: true, ...opts.net }, bases = {}, servers = {}, log = [];
  for (const [address, name] of Object.entries(HOSTS)) {
    const s = createFakeServer({ latency: LATENCY, name, adapter: opts.adapter, scenario: SCENARIOS.includes(scenario) ? scenario : 'normal', onExchange: (x) => { log.push(x); inspect(x); } });
    bases[address] = await s.listen(); s.server.unref(); servers[address] = s;
  }
  const main = servers['https://doma.example'], address = 'https://doma.example', server = { address, name: HOSTS[address] };
  const fetchHere = async (url, init) => {
    const base = Object.keys(bases).find((a) => String(url).startsWith(a));
    if (!net.online || !net.reachable || !base) throw new TypeError('fetch failed');
    return fetch(bases[base] + String(url).slice(base.length), init);
  };
  // Hledání v síti dodá v televizi mDNS, tady ho hraje falešný backend.
  const radar = MockBackend.create({ latency: LATENCY }); radar._demo.setScenario(scenario);
  let saved = {};
  if (!['noserver', 'servers', 'noservers'].includes(scenario)) saved = { server };
  if (saved.server && !['unpaired', 'expired'].includes(scenario)) {
    const token = main.issueDevice(), get = async (p) => (await fetch(`${bases[address]}/api/v1${p}`, { headers: { authorization: `Bearer ${token}` } })).json();
    saved = { server, token, deviceName: 'Obývák', contract: await get('/capabilities'), preferences: await get('/preferences'), shelves: (await get('/home')).shelves };
  }
  if (scenario === 'offline') net.online = false; if (scenario === 'unreachable') net.reachable = false; if (scenario === 'revoked') main.revokeAll();
  const disk = { saved };
  const start = () => createHttpBackend({ fetch: fetchHere, online: () => net.online, discover: (cb) => radar.session.findServers().observe(cb), saved: disk.saved, save: (x) => { disk.saved = structuredClone(x); }, pollMs: 2, ...opts.client });
  return { backend: start(), restart: start, net, disk, log, server: main, base: bases[address], fetch: fetchHere };
}
