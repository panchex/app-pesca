#!/usr/bin/env node
// Cambia la licencia del código en un paso: node tools/set-license.mjs <MIT|Apache-2.0|propietaria> ["Titular"]
// Reescribe LICENSE y el campo "license" de todos los package.json. Los datos tienen su propia licencia (LICENSE-DATA).
import { readFileSync, writeFileSync, readdirSync, existsSync } from 'node:fs';
import { join } from 'node:path';

const [, , id = 'MIT', holder = 'El titular del proyecto'] = process.argv;
const year = new Date().getFullYear();
const texts = {
  MIT: `MIT License\n\nCopyright (c) ${year} ${holder}\n\nPermission is hereby granted, free of charge, to any person obtaining a copy\nof this software and associated documentation files (the "Software"), to deal\nin the Software without restriction, including without limitation the rights\nto use, copy, modify, merge, publish, distribute, sublicense, and/or sell\ncopies of the Software, and to permit persons to whom the Software is\nfurnished to do so, subject to the following conditions:\n\nThe above copyright notice and this permission notice shall be included in all\ncopies or substantial portions of the Software.\n\nTHE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR\nIMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY,\nFITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE\nAUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER\nLIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING FROM,\nOUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN THE\nSOFTWARE.\n`,
  'Apache-2.0': `Copyright ${year} ${holder}\n\nLicensed under the Apache License, Version 2.0 (the "License");\nyou may not use this file except in compliance with the License.\nYou may obtain a copy of the License at\n\n    http://www.apache.org/licenses/LICENSE-2.0\n\nUnless required by applicable law or agreed to in writing, software\ndistributed under the License is distributed on an "AS IS" BASIS,\nWITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.\nSee the License for the specific language governing permissions and\nlimitations under the License.\n`,
  propietaria: `Copyright (c) ${year} ${holder}. Todos los derechos reservados.\n\nNo se permite copiar, modificar ni distribuir este software sin autorización escrita del titular.\n`,
};
if (!texts[id]) {
  console.error(`Licencia no soportada: ${id}. Opciones: ${Object.keys(texts).join(', ')}`);
  process.exit(1);
}
const root = new URL('..', import.meta.url).pathname;
writeFileSync(join(root, 'LICENSE'), texts[id]);
const spdx = id === 'propietaria' ? 'UNLICENSED' : id;
const pkgs = ['package.json', 'app/package.json', 'server/package.json', ...readdirSync(join(root, 'packages')).map((p) => join('packages', p, 'package.json'))];
for (const p of pkgs) {
  const f = join(root, p);
  if (!existsSync(f)) continue;
  const j = JSON.parse(readFileSync(f, 'utf8'));
  j.license = spdx;
  writeFileSync(f, JSON.stringify(j, null, 2) + '\n');
}
console.log(`Licencia del código: ${id}. Recuerda revisar docs/LICENCIAS.md.`);
