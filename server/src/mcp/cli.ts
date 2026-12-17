// CLI de administración del MCP (corre como el usuario del servicio; no necesita red). La usa infra/mcp-config.sh.
//   node dist/mcp/cli.js estado | pendientes | aprobar <codigo> | rechazar [codigo] | revocar-todo | revocar-cliente <client_id> | olvidar-clientes
import { Aprobaciones, mostrarCodigo, normalizarCodigo } from './aprobaciones.js';
import { Almacen } from './store.js';

const dir = process.env.MCP_STATE_DIR ?? '/var/lib/app-pesca-mcp';
const a = new Almacen(dir);
const ap = new Aprobaciones(dir);
const [cmd, arg] = process.argv.slice(2);
const hora = (ms: number) => new Date(ms).toLocaleTimeString('es-CL', { hour12: false });
switch (cmd) {
  case 'estado':
    console.log(JSON.stringify({ ...a.resumen(), pendientes: ap.listar().length }));
    break;
  case 'pendientes': {
    const l = ap.listar();
    if (!l.length) console.log('no hay solicitudes pendientes');
    for (const m of l) console.log(`${mostrarCodigo(m.codigo)}   cliente: ${m.cliente || '(sin nombre)'}   ip: ${m.ip}   pedida: ${hora(m.creada)}   vence: ${hora(m.expira)}`);
    process.exitCode = l.length ? 0 : 3;
    break;
  }
  case 'aprobar': {
    const c = normalizarCodigo(arg ?? '');
    const m = c ? ap.aprobar(c) : null;
    if (!m) {
      console.error('código inexistente o vencido');
      process.exitCode = 1;
    } else console.log(`aprobada la solicitud de "${m.cliente || 'cliente'}" (${mostrarCodigo(m.codigo)}): la pantalla de Claude continúa sola`);
    break;
  }
  case 'rechazar': {
    const c = arg && arg !== 'todas' ? normalizarCodigo(arg) : undefined;
    if (arg && arg !== 'todas' && !c) {
      console.error('código inválido');
      process.exitCode = 1;
      break;
    }
    console.log(`${ap.rechazar(c ?? undefined)} solicitud(es) rechazada(s)`);
    break;
  }
  case 'revocar-todo':
    a.revocarTodo();
    console.log('todos los tokens revocados');
    break;
  case 'revocar-cliente':
    if (!arg) throw new Error('falta client_id');
    a.revocarTodo(arg);
    console.log('tokens del cliente revocados');
    break;
  case 'olvidar-clientes':
    a.revocarTodo();
    a.borrarClientes();
    console.log('tokens revocados y clientes olvidados');
    break;
  default:
    console.log('uso: estado | pendientes | aprobar <codigo> | rechazar [codigo|todas] | revocar-todo | revocar-cliente <client_id> | olvidar-clientes');
}
