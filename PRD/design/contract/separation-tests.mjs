// Oddělení vrstev podle kontraktu adaptéru, kap. 8.3: znalost zdroje smí být jen v jeho modulu, v :app jen jeho výběr.
// Názvy zdrojů bere ze složek tv/backend-*, takže je sám nevypisuje a nový zdroj hlídá bez úpravy.
import test from 'node:test';
import assert from 'node:assert/strict';
import { readdirSync, readFileSync } from 'node:fs';
import { join, relative } from 'node:path';
import { fileURLToPath } from 'node:url';

const TV = fileURLToPath(new URL('../../../tv', import.meta.url)), GENERIC = ['backend-direct', 'backend-fake'];
const modules = readdirSync(TV, { withFileTypes: true }).filter((d) => d.isDirectory()).map((d) => d.name);
const sources = modules.filter((m) => m.startsWith('backend-') && !GENERIC.includes(m)), names = sources.map((m) => m.slice('backend-'.length));
const files = (dir) => readdirSync(dir, { withFileTypes: true }).flatMap((e) => (['build', '.gradle', '.kotlin'].includes(e.name) ? [] : e.isDirectory() ? files(join(dir, e.name)) : /\.(kts?|java|xml|json|properties)$/.test(e.name) ? [join(dir, e.name)] : []));
const leaks = (text) => names.filter((n) => text.toLowerCase().includes(n.toLowerCase()));

test('Moduly, které test hlídá, existují', () => { for (const m of ['contract', 'tv-ui', 'app', ...GENERIC]) assert.ok(modules.includes(m), m); assert.ok(sources.length, 'žádný modul zdroje'); });
test('Obecné moduly neznají název zdroje ani jeho modul', () => {
  const bad = ['contract', 'tv-ui', ...GENERIC].flatMap((m) => files(join(TV, m))).filter((f) => leaks(readFileSync(f, 'utf8')).length || leaks(f.slice(TV.length)).length);
  assert.deepEqual(bad.map((f) => relative(TV, f)), []);
});
test(':app zdroj jen vybírá: závislost v sestavení a jediný soubor', () => {
  const app = files(join(TV, 'app')).filter((f) => !f.endsWith('build.gradle.kts') && leaks(readFileSync(f, 'utf8')).length).map((f) => relative(TV, f));
  assert.ok(app.length <= 1, `zdroj zná víc souborů: ${app}`); assert.ok(app.every((f) => f.endsWith('SourceRegistry.kt')), `výběr patří do SourceRegistry.kt, ne do ${app}`);
});
test('Rozhraní závisí jen na kontraktu, zdroj jen na obecné části', () => {
  const deps = (m) => [...readFileSync(join(TV, m, 'build.gradle.kts'), 'utf8').matchAll(/project\(":([\w-]+)"\)/g)].map((x) => x[1]);
  assert.deepEqual(deps('contract'), []); for (const m of ['tv-ui', 'backend-direct']) assert.deepEqual(deps(m), ['contract'], m); for (const m of ['backend-fake', ...sources]) assert.deepEqual(deps(m), ['backend-direct'], m);
});
