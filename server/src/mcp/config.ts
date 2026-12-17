// Configuración del servidor MCP de solo lectura. Todo sale del entorno (EnvironmentFile del servicio,
// fuera del repositorio): aquí no hay dominios, IPs ni secretos.
export interface McpConfig {
  host: string;
  port: number;
  publicUrl: URL; // https://<dominio>, sin ruta
  googleClientId: string;
  googleClientSecret: string;
  allowedSub: string; // vacío = ningún login es aceptado (modo de fijación del sub)
  allowedEmail: string;
  stateDir: string;
  filesRoot: string;
  stateRoot: string;
  redirectAllow: string[];
  hostsAllow: string[];
  accessTtl: number; // s
  refreshTtl: number; // s
}

function req(name: string): string {
  const v = process.env[name];
  if (!v) throw new Error(`falta la variable ${name}`);
  return v;
}

export function cargarConfig(): McpConfig {
  const publicUrl = new URL(req('MCP_PUBLIC_URL'));
  if (publicUrl.pathname !== '/' || publicUrl.search || publicUrl.hash) throw new Error('MCP_PUBLIC_URL debe ser solo origen (https://dominio)');
  const csv = (s: string | undefined, def: string[]) => (s ? s.split(',').map((x) => x.trim()).filter(Boolean) : def);
  return {
    host: process.env.MCP_HOST ?? '127.0.0.1',
    port: Number(process.env.MCP_PORT ?? 8082),
    publicUrl,
    googleClientId: req('GOOGLE_CLIENT_ID'),
    googleClientSecret: req('GOOGLE_CLIENT_SECRET'),
    allowedSub: (process.env.MCP_ALLOWED_GOOGLE_SUB ?? '').trim(),
    allowedEmail: req('MCP_ALLOWED_EMAIL').trim().toLowerCase(),
    stateDir: process.env.MCP_STATE_DIR ?? '/var/lib/app-pesca-mcp',
    filesRoot: process.env.FILES_ROOT ?? '/srv/app-pesca/files',
    stateRoot: process.env.APP_STATE_DIR ?? '/srv/app-pesca/state',
    redirectAllow: csv(process.env.MCP_REDIRECT_ALLOW, ['https://claude.ai/api/mcp/auth_callback', 'https://claude.com/api/mcp/auth_callback']),
    hostsAllow: [publicUrl.host, ...csv(process.env.MCP_EXTRA_HOSTS, [])],
    accessTtl: 3600,
    refreshTtl: 30 * 86400,
  };
}
