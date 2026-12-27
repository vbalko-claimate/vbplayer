/** Konfigurace z prostředí. Žádný adaptér se tu neimportuje (kontrakt adaptéru, kap. 8.2). */
export interface Config {
  host: string;
  port: number;
}

export function loadConfig(env: NodeJS.ProcessEnv = process.env): Config {
  const port = Number(env.PORT ?? 8080);
  if (!Number.isInteger(port) || port < 0 || port > 65535) throw new Error('PORT musí být celé číslo 0 až 65535');
  // Bez certifikátu a párování server do sítě nepatří, proto výchozí adresa jen pro tento počítač.
  return { host: env.HOST ?? '127.0.0.1', port };
}
