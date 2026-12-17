// CLI de administración del MCP (corre como el usuario del servicio; no necesita red).
//   node dist/mcp/cli.js estado | revocar-todo | revocar-cliente <client_id> | olvidar-clientes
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
  default:
    console.log('uso: estado | revocar-todo | revocar-cliente <client_id> | olvidar-clientes');
}
