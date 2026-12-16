// Punto de entrada de los trabajos programados: node dist/jobcli.js <nombre>
import { runJob, reintentarAvisos } from './jobs.js';
import { revisarNormativa } from './normativa.js';
import { validacionDiaria } from './mareas-validacion.js';
import { TIPOS, verificar } from './datos.js';
import { pool } from './db.js';

const trabajos: Record<string, () => Promise<string | void>> = {
  normativa: revisarNormativa,
  'mareas-validacion': validacionDiaria,
  'datos-verificar': async () => {
    const malos: string[] = [];
    for (const t of TIPOS) malos.push(...(await verificar(t)));
    if (malos.length) throw new Error(malos.join('; '));
    return 'todos los archivos coinciden con su sha256';
  },
  'avisos': async () => { await reintentarAvisos(); },
};
const n = process.argv[2];
if (!n || !trabajos[n]) { console.error('Trabajos: ' + Object.keys(trabajos).join(', ')); process.exit(2); }
await reintentarAvisos().catch(() => undefined);
await runJob(n, trabajos[n]);
await pool.end();
