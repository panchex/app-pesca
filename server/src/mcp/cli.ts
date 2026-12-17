// CLI de administración del MCP (corre como el usuario del servicio; no necesita red).
//   node dist/mcp/cli.js estado | revocar-todo | revocar-cliente <client_id> | olvidar-clientes | ultimo-intento
import { existsSync, readFileSync } from 'node:fs';
import { join } from 'node:path';
import { Almacen } from './store.js';

const dir = process.env.MCP_STATE_DIR ?? '/var/lib/app-pesca-mcp';
const a = new Almacen(dir);
const [cmd, arg] = process.argv.slice(2);
switch (cmd) {
  case 'estado':
    console.log(JSON.stringify(a.resumen()));
    break;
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
  case 'ultimo-intento': {
    const f = join(dir, 'ultimo-intento.json');
    console.log(existsSync(f) ? readFileSync(f, 'utf8') : 'sin intentos');
    break;
  }
  default:
    console.log('uso: estado | revocar-todo | revocar-cliente <client_id> | olvidar-clientes | ultimo-intento');
}
