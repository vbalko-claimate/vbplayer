import { createServer, type Server, type ServerResponse } from 'node:http';

function json(res: ServerResponse, status: number, body: unknown): void {
  res.writeHead(status, { 'content-type': 'application/json; charset=utf-8', 'cache-control': 'no-store' });
  res.end(JSON.stringify(body));
}

/** Tvar podle kontraktu adaptéru, kap. 8.4. Dokud není žádný zdroj, server poctivě hlásí „down“. */
const health = { status: 'down', checks: [{ name: 'metadata', status: 'down' }, { name: 'resolver', status: 'down' }] };

export function createApi(): Server {
  return createServer((req, res) => {
    const path = (req.url ?? '/').split('?')[0];
    if (req.method === 'GET' && path === '/api/v1/health') return json(res, 200, health);
    json(res, 404, { code: 'NOT_FOUND', message: 'Neznámá adresa', details: null });
  });
}
