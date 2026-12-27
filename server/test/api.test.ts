import assert from 'node:assert/strict';
import { once } from 'node:events';
import type { AddressInfo } from 'node:net';
import { after, before, test } from 'node:test';
import { createApi } from '../src/api/server.ts';
import { loadConfig } from '../src/config/index.ts';

const server = createApi();
let base = '';
before(async () => { server.listen(0, '127.0.0.1'); await once(server, 'listening'); base = `http://127.0.0.1:${(server.address() as AddressInfo).port}/api/v1`; });
after(() => { server.close(); });

test('health má tvar z kontraktu a nic navíc', async () => {
  const res = await fetch(`${base}/health`);
  assert.equal(res.status, 200);
  const body = await res.json() as { status: string; checks: { name: string; status: string }[] };
  assert.deepEqual(Object.keys(body), ['status', 'checks']);
  assert.ok(['ok', 'degraded', 'down'].includes(body.status));
  assert.deepEqual(body.checks.map((c) => c.name), ['metadata', 'resolver']);
});

test('neznámá adresa vrátí jednotný tvar chyby', async () => {
  const res = await fetch(`${base}/nic`);
  assert.equal(res.status, 404);
  assert.deepEqual(Object.keys(await res.json() as object), ['code', 'message', 'details']);
});

test('konfigurace odmítne neplatný port', () => {
  assert.equal(loadConfig({}).port, 8080);
  assert.throws(() => loadConfig({ PORT: 'abc' }));
});
