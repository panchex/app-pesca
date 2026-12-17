// Ayudante root del MCP: ejecuta UN comando de shell por conexión que le pide el servicio MCP (usuario sin privilegios)
// por un socket Unix. Vive aparte para que el servicio expuesto a Internet conserve su sandbox. Cada comando queda en el
// journal de este servicio (app-pesca-mcp-shell). Ver docs/mcp.md.
import { spawn } from 'node:child_process';
import { chmodSync, existsSync, unlinkSync } from 'node:fs';
import { createServer } from 'node:net';

const RUTA = process.env.MCP_SHELL_SOCKET ?? '/run/app-pesca-shell/shell.sock';
const MAX_ENTRADA = 16 * 1024;
const MAX_SALIDA = 60_000; // bytes devueltos (se conservan el principio y el final)
const MAX_SIMULTANEOS = 2;
const TIMEOUT_MAX_S = 120;
let activos = 0;

const log = (evt: string, d: Record<string, unknown> = {}) => console.log(JSON.stringify({ t: new Date().toISOString(), evt, ...d }));
const corto = (s: string, n: number) => (s.length > n ? `${s.slice(0, n)}…[+${s.length - n}]` : s);

function ejecutar(comando: string, timeoutS: number): Promise<{ codigo: number | null; senal: string | null; salida: string; truncada: boolean; ms: number; vencio: boolean }> {
  return new Promise((resolve) => {
    const t0 = Date.now();
    const hijo = spawn('/bin/bash', ['-c', comando], { cwd: '/', uid: 0, gid: 0, detached: true, stdio: ['ignore', 'pipe', 'pipe'], env: { PATH: '/usr/local/sbin:/usr/local/bin:/usr/sbin:/usr/bin:/sbin:/bin', LANG: 'C.UTF-8', HOME: '/root', TERM: 'dumb' } });
    const trozos: Buffer[] = [];
    let bytes = 0;
    const guardar = (b: Buffer) => {
      if (bytes < 4 * 1024 * 1024) {
        trozos.push(b);
        bytes += b.length;
      }
    };
    hijo.stdout.on('data', guardar);
    hijo.stderr.on('data', guardar);
    let vencio = false;
    const reloj = setTimeout(() => {
      vencio = true;
      try {
        process.kill(-hijo.pid!, 'SIGKILL'); // todo el grupo de procesos
      } catch {}
    }, timeoutS * 1000);
    const fin = (codigo: number | null, senal: string | null) => {
      clearTimeout(reloj);
      const todo = Buffer.concat(trozos).toString('utf8');
      const truncada = todo.length > MAX_SALIDA;
      const salida = truncada ? `${todo.slice(0, MAX_SALIDA * 0.6)}\n[... recortado ${todo.length - MAX_SALIDA} caracteres ...]\n${todo.slice(-MAX_SALIDA * 0.4)}` : todo;
      resolve({ codigo, senal, salida, truncada, ms: Date.now() - t0, vencio });
    };
    hijo.on('error', (e) => {
      trozos.push(Buffer.from(`error al lanzar: ${e.message}`));
      fin(null, null);
    });
    hijo.on('close', fin);
  });
}

if (existsSync(RUTA)) unlinkSync(RUTA);
const srv = createServer((con) => {
  let entrada = '';
  let atendida = false;
  con.setEncoding('utf8');
  con.setTimeout((TIMEOUT_MAX_S + 20) * 1000, () => con.destroy());
  con.on('error', () => {});
  con.on('data', async (d: string) => {
    if (atendida) return;
    entrada += d;
    if (entrada.length > MAX_ENTRADA) return void con.end(JSON.stringify({ error: 'entrada demasiado grande' }));
    if (!entrada.includes('\n')) return;
    atendida = true;
    let p: { comando?: unknown; timeout_s?: unknown; cliente?: unknown };
    try {
      p = JSON.parse(entrada.split('\n')[0]);
    } catch {
      return void con.end(JSON.stringify({ error: 'petición inválida' }));
    }
    const comando = typeof p.comando === 'string' ? p.comando : '';
    const cliente = typeof p.cliente === 'string' ? p.cliente.slice(0, 40) : '';
    const timeoutS = Math.min(Math.max(Math.trunc(Number(p.timeout_s) || 30), 1), TIMEOUT_MAX_S);
    if (!comando.trim() || comando.length > 8000) return void con.end(JSON.stringify({ error: 'comando vacío o demasiado largo' }));
    if (activos >= MAX_SIMULTANEOS) return void con.end(JSON.stringify({ error: 'hay demasiados comandos en curso' }));
    activos++;
    log('comando_inicio', { cliente, timeoutS, comando: corto(comando, 400) });
    const r = await ejecutar(comando, timeoutS);
    activos--;
    log('comando_fin', { cliente, codigo: r.codigo, senal: r.senal, vencio: r.vencio, ms: r.ms, truncada: r.truncada, bytes: r.salida.length });
    con.end(JSON.stringify({ codigo: r.codigo, senal: r.senal, vencio: r.vencio, ms: r.ms, truncada: r.truncada, salida: r.salida }));
  });
});
srv.listen(RUTA, () => {
  chmodSync(RUTA, 0o660); // dueño root, grupo app-pesca-mcp (el servicio MCP)
  log('inicio', { socket: RUTA });
});
