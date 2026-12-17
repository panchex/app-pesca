// Herramienta `shell` del MCP: ejecuta un comando como root en el LXC a través del ayudante root (rootd.ts) por un
// socket Unix. NO es de solo lectura. El servicio MCP sigue sin privilegios; solo el ayudante corre como root.
import { createConnection } from 'node:net';
import { z } from 'zod';
import type { McpServer } from '@modelcontextprotocol/sdk/server/mcp.js';

/** Enmascara tokens, JWT, contraseñas en URLs y direcciones de la red de administración en lo que sale hacia Claude. */
export function redactarShell(t: string): string {
  return t
    .replace(/(authorization\s*[:=]\s*)(bearer\s+)?\S+/gi, '$1[redactado]')
    .replace(/\bbearer\s+[A-Za-z0-9._~+/=-]{8,}/gi, 'Bearer [redactado]')
    .replace(/\beyJ[A-Za-z0-9_-]{8,}\.[A-Za-z0-9_-]{8,}\.[A-Za-z0-9_-]*/g, '[jwt-redactado]')
    .replace(/\b(postgres(?:ql)?:\/\/[^:\s/]+:)[^@\s]+@/gi, '$1[redactado]@')
    .replace(/\b192\.168\.88\.\d{1,3}\b/g, '[ip-admin]');
}

function pedir(ruta: string, cuerpo: object, esperaMs: number): Promise<any> {
  return new Promise((resolve, reject) => {
    const s = createConnection(ruta);
    let buf = '';
    const reloj = setTimeout(() => {
      s.destroy();
      reject(new Error('el ayudante root no respondió a tiempo'));
    }, esperaMs);
    s.setEncoding('utf8');
    s.on('connect', () => s.write(JSON.stringify(cuerpo) + '\n'));
    s.on('data', (d: string) => (buf += d));
    s.on('error', () => {
      clearTimeout(reloj);
      reject(new Error('ayudante root no disponible (servicio app-pesca-mcp-shell)'));
    });
    s.on('close', () => {
      clearTimeout(reloj);
      try {
        resolve(JSON.parse(buf));
      } catch {
        reject(new Error('respuesta inválida del ayudante root'));
      }
    });
  });
}

export function registrarShell(server: McpServer, socket: string, clientId: string, auditar: (tool: string, datos: Record<string, unknown>, ms: number, ok: boolean) => void) {
  server.registerTool(
    'shell',
    {
      title: 'Shell como root',
      description:
        'Ejecuta UN comando de bash como root en el LXC APK-pesca (CT 398). NO es de solo lectura: puede modificar o borrar cualquier cosa. Sin terminal ni stdin; stdout y stderr juntos. Tiempo máximo configurable (1-120 s, 30 por defecto); la salida se recorta a ~60 000 caracteres. Cada llamada queda registrada. Prefiere comandos acotados y explica antes qué vas a cambiar.',
      inputSchema: { comando: z.string().min(1).max(8000).describe('Comando de bash'), timeout_s: z.number().int().min(1).max(120).default(30).describe('Tiempo máximo en segundos (1-120)') },
      annotations: { readOnlyHint: false, destructiveHint: true, idempotentHint: false, openWorldHint: false },
    },
    async ({ comando, timeout_s }) => {
      const t0 = Date.now();
      const resumen = redactarShell(comando).slice(0, 300);
      try {
        const r = await pedir(socket, { comando, timeout_s, cliente: clientId }, (timeout_s + 15) * 1000);
        if (r.error) throw new Error(String(r.error));
        auditar('shell', { comando: resumen, codigo: r.codigo }, Date.now() - t0, r.codigo === 0);
        const cab = r.vencio ? `[TIEMPO AGOTADO tras ${timeout_s} s: proceso terminado]\n` : r.senal ? `[terminado por señal ${r.senal}]\n` : '';
        const texto = `${cab}${redactarShell(String(r.salida ?? '')) || '(sin salida)'}\n[código de salida: ${r.codigo ?? 'n/d'}, ${r.ms} ms${r.truncada ? ', salida recortada' : ''}]`;
        return { content: [{ type: 'text' as const, text: texto }], isError: r.codigo !== 0 };
      } catch (e) {
        auditar('shell', { comando: resumen }, Date.now() - t0, false);
        return { content: [{ type: 'text' as const, text: `Error: ${(e as Error).message}` }], isError: true };
      }
    },
  );
}
