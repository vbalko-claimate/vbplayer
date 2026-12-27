// openapi.yaml je platné, příklady odpovídají schématům a každé volání má metodu kontraktu a využití v UI.
import assert from 'node:assert/strict';
import { readdirSync, readFileSync } from 'node:fs';
import test from 'node:test';
import { Validator } from '@seriousme/openapi-schema-validator';
import { check, operations, spec } from './harness.mjs';

const read = (p) => readFileSync(new URL(p, import.meta.url), 'utf8');
const kt = read('../../tv/contract/src/main/kotlin/app/vbplayer/contract/TvBackend.kt'), ui = read('../../PRD/design/prototype/proto.js');
const deref = (x) => (x?.$ref ? x.$ref.slice(2).split('/').reduce((o, k) => o[k], spec) : x);

/** Metody kontraktu: { 'CatalogPort.search': 'catalog.search', … } */
const PORTS = { SessionPort: 'session', CatalogPort: 'catalog', LibraryPort: 'library', PlaybackPort: 'playback', PreferencesPort: 'preferences' };
const members = { 'TvBackend.contract': 'contract' };
for (const [port, name] of Object.entries(PORTS)) for (const m of kt.split(`interface ${port} {`)[1].split('\n}')[0].matchAll(/^    (?:suspend )?(?:fun|val) (\w+)/gm)) members[`${port}.${m[1]}`] = `${name}.${m[1]}`;
/** Co televize ví nebo dělá sama, bez volání serveru. */
const LOCAL = { 'SessionPort.state': 'stav drží televize', 'SessionPort.findServers': 'mDNS v domácí síti' };
/** Adresy, které nedostává kontrakt, ale přehrávač a obrázky. */
const CONSUMERS = { Artwork: /ART\.\w+\([\w.]+\.art\)/, MediaSource: /\.source\.url/, Subtitle: /\.subtitles/ };

/** Která volání kontraktu UI opravdu používá, včetně `const P = backend.preferences`. */
const usedIn = (code) => {
  const src = code.replace(/\/\*[\s\S]*?\*\//g, '').replace(/^\s*\/\/.*$/gm, ''), out = new Set([...src.matchAll(/\bbackend\.(\w+(?:\.\w+)?)/g)].map((m) => m[1]));
  if (/\bbackend\.contract\b/.test(src)) out.add('contract');
  for (const [, alias, port] of src.matchAll(/(\w+) = backend\.(\w+)\b(?!\.)/g)) for (const m of src.matchAll(new RegExp(`\\b${alias}\\.(\\w+)`, 'g'))) out.add(`${port}.${m[1]}`);
  return out;
};

test('openapi.yaml projde validací', async () => { const r = await new Validator().validate(read('../openapi.yaml')); assert.ok(r.valid, JSON.stringify(r.errors)); });
test('Příklady odpovídají schématům a žádný nepřebývá', () => {
  const linked = new Set();
  for (const op of operations) for (const r of Object.values(op.responses).map(deref)) for (const c of Object.values(r.content ?? {})) for (const { externalValue } of Object.values(c.examples ?? {})) { linked.add(externalValue); assert.equal(check(c.schema, JSON.parse(read(`../${externalValue}`))), null, externalValue); }
  assert.deepEqual([...linked].sort(), readdirSync(new URL('../examples', import.meta.url)).map((f) => `examples/${f}`).sort());
});
test('Každá úspěšná odpověď s JSON má příklad', () => {
  for (const op of operations) for (const [status, r] of Object.entries(op.responses)) { const c = deref(r).content?.['application/json']; if (c && status < 300) assert.ok(c.examples, `${op.operationId} ${status}`); }
});
test('Každé volání má metodu kontraktu a využití v UI', () => {
  const used = usedIn(ui), problems = [];
  for (const op of operations) {
    if (!op['x-port'] && !op['x-consumer']) problems.push(`${op.operationId}: chybí x-port`);
    for (const p of op['x-port'] ?? []) if (!members[p]) problems.push(`${op.operationId}: ${p} v kontraktu není`); else if (!used.has(members[p])) problems.push(`${op.operationId}: ${p} rozhraní nepoužívá`);
    if (op['x-consumer'] && !CONSUMERS[op['x-consumer']]?.test(ui)) problems.push(`${op.operationId}: ${op['x-consumer']} rozhraní nepoužívá`);
  }
  assert.deepEqual(problems, []);
});
test('Každá metoda kontraktu má volání, nebo důvod, proč ho nemá', () => {
  const served = new Set(operations.flatMap((o) => o['x-port'] ?? []));
  assert.deepEqual(Object.keys(members).filter((m) => !served.has(m) && !LOCAL[m]), []);
  assert.deepEqual(Object.keys(LOCAL).filter((m) => served.has(m) || !members[m]), []);
});
test('Schopnosti a chyby serveru jsou z kontraktu', () => {
  const block = (n) => kt.split(`enum class ${n}`)[1].split('\n}')[0].replace(/\/\/.*/g, '');
  assert.deepEqual([...spec.components.schemas.Capability.enum].sort(), block('Capability {').match(/\b[A-Z][A-Z_]+\b/g).sort());
  const codes = [...block('ErrorCode').matchAll(/^    ([A-Z_]+)\(/gm)].map((m) => m[1]), local = ['OFFLINE', 'TIMEOUT', 'SERVER_UNREACHABLE'];
  assert.deepEqual([...spec.components.schemas.Error.properties.code.enum].sort(), codes.filter((c) => !local.includes(c)).sort());
});
test('Kontrola využití pozná volání, které v UI chybí', () => { const used = usedIn(ui.replaceAll('backend.playback.refresh(', 'nic(')); assert.ok(!used.has('playback.refresh') && used.has('preferences.update') && usedIn(ui).has('playback.refresh')); });
