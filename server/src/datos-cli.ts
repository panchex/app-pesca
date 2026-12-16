// CLI de datos: node dist/datos-cli.js <publicar|aprobar|listar|verificar> ...
import { TIPOS, aprobar, esTipo, publicarImagen, escribirIndiceSiFalta, leerIndice, publicar, verificar } from './datos.js';

const [cmd, a, b, ...rest] = process.argv.slice(2);
function opt(name: string): string | undefined {
  const i = rest.indexOf(`--${name}`);
  return i >= 0 ? rest[i + 1] : undefined;
}
try {
  if (cmd === 'publicar' && a && b && esTipo(a)) {
    const v = await publicar(a, b, { sourceDate: opt('fecha-fuente') ?? '', notes: opt('notas') });
    console.log(`publicado ${a} ${v.version} (borrador) sha256=${v.sha256}`);
  } else if (cmd === 'aprobar' && a && b && esTipo(a)) {
    const v = await aprobar(a, b);
    console.log(`vigente ${a} = ${v.version}`);
  } else if (cmd === 'imagen' && (a === 'especies' || a === 'guias') && b && rest[0]) {
    const r = await publicarImagen(a, b, rest[0]);
    console.log(`${r.ruta} sha256=${r.sha256} (${r.sizeBytes} B)`);
  } else if (cmd === 'init') {
    for (const t of TIPOS) if (await escribirIndiceSiFalta(t)) console.log(`índice vacío creado: ${t}`);
    console.log('índices listos');
  } else if (cmd === 'listar') {
    for (const t of a && esTipo(a) ? [a] : TIPOS) {
      const i = await leerIndice(t);
      console.log(`${t}: vigente=${i.vigente ?? '-'}`);
      for (const v of i.versiones) console.log(`  ${v.version} ${v.status} ${v.sizeBytes}B fuente=${v.sourceDate} ${v.notes}`);
    }
  } else if (cmd === 'verificar') {
    const malos: string[] = [];
    for (const t of TIPOS) malos.push(...(await verificar(t)));
    if (malos.length) { console.error(malos.join('\n')); process.exit(1); }
    console.log('datos verificados');
  } else {
    console.error('Uso: init | imagen <especies|guias> <nombre.jpg> <archivo> | publicar <tipo> <archivo.json> --fecha-fuente YYYY-MM-DD [--notas "..."] | aprobar <tipo> <version> | listar [tipo] | verificar\nTipos: ' + TIPOS.join(', '));
    process.exit(2);
  }
} catch (e) {
  console.error((e as Error).message);
  process.exit(1);
}
