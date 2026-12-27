import { createApi } from './api/server.ts';
import { loadConfig } from './config/index.ts';

const { host, port } = loadConfig();
const server = createApi().listen(port, host, () => console.log(JSON.stringify({ level: 'info', event: 'listening', host, port })));
for (const signal of ['SIGINT', 'SIGTERM'] as const) process.once(signal, () => server.close());
