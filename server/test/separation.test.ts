// Oddělení vrstev podle kontraktu adaptéru, kap. 8.3. Názvy zdrojů se berou ze složek adaptérů,
// aby je tento test sám nemusel vypisovat.
import assert from 'node:assert/strict';
import { existsSync, readdirSync, readFileSync } from 'node:fs';
import { join } from 'node:path';
import { test } from 'node:test';

const root = join(import.meta.dirname, '..');
const adaptersDir = join(root, 'src/adapters');
const names = existsSync(adaptersDir) ? readdirSync(adaptersDir, { withFileTypes: true }).filter((d) => d.isDirectory()).map((d) => d.name) : [];
const files = ['src', 'test'].flatMap((dir) => readdirSync(join(root, dir), { recursive: true, encoding: 'utf8' }).map((f) => join(dir, f)))
  .filter((f) => f.endsWith('.ts') && !f.startsWith(join('src', 'adapters')));

function violations(source: string, adapters: string[]): string[] {
  const found = adapters.filter((n) => source.toLowerCase().includes(n.toLowerCase()));
  if (/from\s+['"][^'"]*adapters\/(?!registry\.ts['"])/.test(source)) found.push('import adaptéru');
  return found;
}

test('mimo src/adapters není název zdroje ani import adaptéru', () => {
  assert.ok(files.length > 0);
  for (const f of files) {
    if (f.endsWith('separation.test.ts')) continue;
    assert.deepEqual(violations(readFileSync(join(root, f), 'utf8'), names), [], f);
  }
});

test('kontrola oddělení porušení opravdu najde', () => {
  assert.deepEqual(violations(`import { x } from '../adapters/${'zdroj'}/index.ts';`, ['zdroj']), ['zdroj', 'import adaptéru']);
  assert.deepEqual(violations("import { getActiveAdapter } from '../adapters/registry.ts';", ['zdroj']), []);
});
