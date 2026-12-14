import { readFileSync } from 'node:fs';
import { resolve } from 'node:path';
import { beforeEach, describe, expect, it } from 'vitest';
import { freshDb } from '../test/db';
import { backupToBlob, exportAll, importAll, parseBackup, BackupFormatError } from './backup';
import { createSpot, deleteSpot, listSpots, updateSpot, validateSpot, ValidationError } from './spots';
import { deleteCatch, getProfile, listCatches, lureStats, saveCatch, saveLure } from './catches';
import { loadWaterBodies, suggestWaterBodies } from './geo';
import { readCatchMetadata, stripExif, writeCatchMetadata, exifDateToUtc } from './photos';
import { db } from '../db/db';

beforeEach(() => {
  freshDb();
});

describe('spots (RF-1)', () => {
  it('valida nombre, coordenadas y tipo', () => {
    expect(() => validateSpot({ name: ' ', lat: -41, lon: -73, waterType: 'mar' })).toThrow(ValidationError);
    expect(() => validateSpot({ name: 'x', lat: -91, lon: -73, waterType: 'mar' })).toThrow(ValidationError);
    expect(() => validateSpot({ name: 'x', lat: -41, lon: -73, waterType: 'pozo' as never })).toThrow(ValidationError);
  });
  it('en mar no guarda cuerpo de agua', () => {
    const v = validateSpot({ name: ' Muelle ', lat: -41, lon: -73, waterType: 'mar', waterBodyName: 'Lago X' });
    expect(v.name).toBe('Muelle');
    expect(v.waterBodyName).toBeUndefined();
  });
  it('crea, edita y borra; al borrar las capturas quedan sin spot', async () => {
    const s = await createSpot({ name: 'Puntilla', lat: -41.47, lon: -72.94, waterType: 'mar' });
    expect(s.origin).toBe('propio');
    await updateSpot(s.id, { name: 'Puntilla 2' });
    expect((await listSpots())[0].name).toBe('Puntilla 2');
    const c = await saveCatch({ spotId: s.id, time: new Date(), timeSource: 'ahora' });
    await deleteSpot(s.id);
    expect(await listSpots()).toHaveLength(0);
    expect((await db().catches.get(c.id))?.spotId).toBeUndefined();
  });
});

describe('autocompletar de cuerpos de agua (RF-1.2)', () => {
  const { items, isExample } = loadWaterBodies();
  it('sin archivo real usa el ejemplo y lo marca', () => {
    expect(isExample).toBe(true);
  });
  it('ignora tildes y muestra la comuna cuando el nombre se repite', () => {
    const r = suggestWaterBodies('lago ejem', 'lago', 'CL-LL', items);
    expect(r.length).toBeGreaterThanOrEqual(2);
    expect(r.every((x) => x.label.includes('('))).toBe(true);
    const rio = suggestWaterBodies('rio', 'rio', null, items);
    expect(rio.length).toBeGreaterThan(0);
    expect(rio.every((x) => x.body.type === 'rio')).toBe(true);
  });
});

describe('capturas y equipo (RF-4, RF-5)', () => {
  it('guarda foto, recuerda lo último usado y calcula estadística por señuelo', async () => {
    const lure = await saveLure({ name: 'Cuchara 10 g' });
    await saveCatch({ time: new Date('2026-01-10T12:00:00Z'), timeSource: 'manual', speciesId: 'robalo', lureId: lure.id, lengthCm: 40, photo: { data: new Uint8Array([1, 2, 3]).buffer, mime: 'image/jpeg' } });
    await saveCatch({ time: new Date('2026-01-11T12:00:00Z'), timeSource: 'manual', speciesId: 'robalo', lureId: lure.id, lengthCm: -3 });
    const p = await getProfile();
    expect(p.lastUsed?.lureId).toBe(lure.id);
    const all = await listCatches();
    expect(all).toHaveLength(2);
    expect(all.find((c) => c.lengthCm === undefined)).toBeTruthy(); // talla negativa se descarta
    const st = await lureStats(lure.id);
    expect(st?.catches).toHaveLength(2);
    const withPhoto = all.find((c) => c.photoId)!;
    expect((await db().photos.get(withPhoto.photoId!))?.shared).toBe(false);
    await deleteCatch(withPhoto.id);
    expect(await db().photos.count()).toBe(0);
  });
  it('"otro" guarda el texto libre; otra especie no', async () => {
    const a = await saveCatch({ time: new Date(), timeSource: 'ahora', speciesId: 'otro', speciesOtherText: ' pejerrey grande ' });
    const b = await saveCatch({ time: new Date(), timeSource: 'ahora', speciesId: 'robalo', speciesOtherText: 'x' });
    expect(a.speciesOtherText).toBe('pejerrey grande');
    expect(b.speciesOtherText).toBeUndefined();
  });
});

describe('exportar e importar (RF-11.1)', () => {
  it('ida y vuelta con fotos binarias', async () => {
    const s = await createSpot({ name: 'A', lat: -41, lon: -73, waterType: 'lago', waterBodyName: 'Lago X' });
    await saveCatch({ spotId: s.id, time: new Date('2026-02-01T10:00:00Z'), timeSource: 'manual', photo: { data: new Uint8Array([9, 8, 7, 255]).buffer, mime: 'image/jpeg' } });
    const b = await exportAll();
    const blob = backupToBlob(b);
    expect(blob.type).toBe('application/json');
    const text = JSON.stringify(b);
    freshDb();
    const counts = await importAll(parseBackup(text), 'replace');
    expect(counts.spots).toBe(1);
    const photo = (await db().photos.toArray())[0];
    expect(Array.from(new Uint8Array(photo.data))).toEqual([9, 8, 7, 255]);
    // la caché no se exporta
    expect(Object.keys(b.tables)).not.toContain('cache');
  });
  it('fusionar no duplica', async () => {
    await createSpot({ name: 'A', lat: -41, lon: -73, waterType: 'mar' });
    const text = JSON.stringify(await exportAll());
    await importAll(parseBackup(text), 'merge');
    expect(await db().spots.count()).toBe(1);
  });
  it('rechaza archivos ajenos', () => {
    expect(() => parseBackup('{"hola":1}')).toThrow(BackupFormatError);
    expect(() => parseBackup('no es json')).toThrow(BackupFormatError);
  });
});

describe('fotos sin GPS (sección 11)', () => {
  const jpg = readFileSync(resolve(__dirname, '../test/fixtures/gps.jpg'));
  const buf = jpg.buffer.slice(jpg.byteOffset, jpg.byteOffset + jpg.byteLength) as ArrayBuffer;
  it('la foto de prueba trae GPS', () => {
    expect(readCatchMetadata(buf).hasGps).toBe(true);
  });
  it('los metadatos de la captura se escriben sin GPS', () => {
    const out = writeCatchMetadata(buf, { especie: 'Róbalo', tallaCm: 40 });
    const r = readCatchMetadata(out);
    expect(r.hasGps).toBe(false);
    expect(r.meta).toEqual({ especie: 'Róbalo', tallaCm: 40 });
  });
  it('stripExif quita todo', () => {
    const r = readCatchMetadata(stripExif(buf));
    expect(r.hasGps).toBe(false);
    expect(r.meta).toBeNull();
  });
  it('fecha EXIF sin zona se interpreta en hora de Chile', () => {
    // 15-ene-2026 07:30 en Chile (verano, UTC-3) = 10:30Z
    expect(exifDateToUtc('2026:01:15 07:30:00')?.toISOString()).toBe('2026-01-15T10:30:00.000Z');
    expect(exifDateToUtc('2026:01:15 07:30:00', '+00:00')?.toISOString()).toBe('2026-01-15T07:30:00.000Z');
    expect(exifDateToUtc(undefined)).toBeNull();
  });
});
