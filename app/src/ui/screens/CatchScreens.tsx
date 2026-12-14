import { useEffect, useMemo, useState } from 'react';
import { db } from '../../db/db';
import type { Catch, Spot } from '../../db/types';
import { t } from '../../i18n';
import { catchesPendingWeather, deleteCatch, getProfile, saveCatch, updateCatchEnvironment } from '../../modules/catches';
import { buildEnvironment } from '../../modules/environment';
import { getLocationProvider } from '../../modules/geo';
import { compressImage, readPhotoTime, writeCatchMetadata } from '../../modules/photos';
import { cardLines, renderCard, shareFile } from '../../modules/share';
import { getSpecies, OTHER_SPECIES_ID, searchSpecies, speciesForLatitude } from '../../modules/species';
import { fmtDateTime, fromLocalInput, toLocalInput } from '../../modules/time';
import { compassPoint } from '../../modules/weather/service';
import { Card, Empty, ErrorText, Field, Notice, Screen } from '../components';
import { useLive } from '../hooks';
import { useNav } from '../nav';
import { weatherService } from '../weather';

/** Completa el clima de capturas guardadas sin red (RF-4.1). */
async function fillPendingWeather(): Promise<void> {
  const pending = await catchesPendingWeather();
  for (const c of pending) {
    if (c.lat === undefined || c.lon === undefined) continue;
    const spot = c.spotId ? await db().spots.get(c.spotId) : undefined;
    const env = await buildEnvironment({ lat: c.lat, lon: c.lon, time: new Date(c.time), waterType: spot?.waterType ?? 'mar', tideManualOffset: spot?.tideManualOffset }, weatherService());
    if (!env.pending) await updateCatchEnvironment(c.id, env);
  }
}

export function CatchesScreen() {
  const nav = useNav();
  const catches = useLive(() => db().catches.orderBy('time').reverse().toArray(), [], []);
  useEffect(() => {
    const run = () => fillPendingWeather().catch(() => undefined);
    run();
    window.addEventListener('online', run);
    return () => window.removeEventListener('online', run);
  }, []);
  return (
    <Screen title={t('capturas.titulo')} back={false} actions={<button onClick={() => nav.go({ name: 'captura-form' })}>{t('capturas.nueva')}</button>}>
      {catches.length === 0 && <Empty text={t('capturas.vacio')} />}
      <ul className="list">
        {catches.map((c) => (
          <li key={c.id}>
            <button className="row" onClick={() => nav.go({ name: 'captura', id: c.id })}>
              <strong>{getSpecies(c.speciesId)?.commonName ?? c.speciesOtherText ?? t('capturas.sin-especie')}</strong>
              <small>
                {fmtDateTime(c.time)}
                {c.lengthCm ? ` · ${c.lengthCm} cm` : ''}
                {c.environment?.pending ? ` · ${t('capturas.clima-pendiente')}` : ''}
              </small>
            </button>
          </li>
        ))}
      </ul>
    </Screen>
  );
}

const num = (s: string) => (s.trim() === '' ? undefined : parseFloat(s.replace(',', '.')));

export function CatchFormScreen({ spotId: initialSpot }: { spotId?: string }) {
  const nav = useNav();
  const spots = useLive(() => db().spots.orderBy('name').toArray(), [], [] as Spot[]);
  const lures = useLive(() => db().lures.orderBy('name').toArray(), [], []);
  const [spotId, setSpotId] = useState(initialSpot ?? '');
  const [timeMode, setTimeMode] = useState<Catch['timeSource']>('ahora');
  const [manual, setManual] = useState(toLocalInput(new Date()));
  const [exifTime, setExifTime] = useState<Date | null>(null);
  const [photo, setPhoto] = useState<File | null>(null);
  const [speciesQ, setSpeciesQ] = useState('');
  const [speciesId, setSpeciesId] = useState('');
  const [other, setOther] = useState('');
  const [length, setLength] = useState('');
  const [weight, setWeight] = useState('');
  const [lureId, setLureId] = useState('');
  const [rod, setRod] = useState('');
  const [reel, setReel] = useState('');
  const [notes, setNotes] = useState('');
  const [err, setErr] = useState<string | null>(null);
  const [busy, setBusy] = useState(false);

  useEffect(() => {
    getProfile().then((p) => {
      setLureId((x) => x || p.lastUsed?.lureId || '');
      setRod((x) => x || p.lastUsed?.rod || '');
      setReel((x) => x || p.lastUsed?.reel || '');
      setSpeciesId((x) => x || p.lastUsed?.speciesId || '');
    });
  }, []);

  const spot = spots.find((s) => s.id === spotId);
  const speciesList = useMemo(() => {
    if (speciesQ) return { probable: searchSpecies(speciesQ), others: [] };
    return speciesForLatitude(spot?.lat ?? null, spot?.waterType);
  }, [speciesQ, spot]);

  async function onPhoto(f: File | null) {
    setPhoto(f);
    setExifTime(null);
    if (!f) return;
    const d = await readPhotoTime(f);
    setExifTime(d);
    if (d) setTimeMode('exif');
  }

  async function save() {
    setErr(null);
    setBusy(true);
    try {
      const time = timeMode === 'exif' && exifTime ? exifTime : timeMode === 'manual' ? fromLocalInput(manual) : new Date();
      let lat = spot?.lat;
      let lon = spot?.lon;
      if (lat === undefined) {
        try {
          const p = await (await getLocationProvider()).current();
          lat = p.lat;
          lon = p.lon;
        } catch {
          /* sin GPS: la captura queda sin entorno de marea */
        }
      }
      const environment =
        lat !== undefined && lon !== undefined
          ? await buildEnvironment({ lat, lon, time, waterType: spot?.waterType ?? 'mar', tideManualOffset: spot?.tideManualOffset }, navigator.onLine ? weatherService() : null)
          : undefined;
      const data = photo ? await compressImage(photo) : undefined;
      const c = await saveCatch({
        spotId: spotId || undefined,
        time,
        timeSource: timeMode === 'exif' && !exifTime ? 'ahora' : timeMode,
        lat,
        lon,
        environment,
        speciesId: speciesId || undefined,
        speciesOtherText: other,
        lengthCm: num(length),
        weightKg: num(weight),
        lureId: lureId || undefined,
        rod,
        reel,
        notes,
        photo: data ? { data, mime: 'image/jpeg', takenAt: exifTime?.toISOString() } : undefined,
      });
      nav.back();
      nav.go({ name: 'captura', id: c.id });
    } catch (e) {
      setErr(e instanceof Error ? e.message : String(e));
    } finally {
      setBusy(false);
    }
  }

  return (
    <Screen title={t('capturas.nueva')}>
      <Field label={t('capturas.foto')}>
        <input type="file" accept="image/*" capture="environment" onChange={(e) => onPhoto(e.target.files?.[0] ?? null)} />
      </Field>
      <Field label={t('capturas.spot')}>
        <select value={spotId} onChange={(e) => setSpotId(e.target.value)}>
          <option value="">{t('capturas.spot-gps')}</option>
          {spots.map((s) => (
            <option key={s.id} value={s.id}>
              {s.name}
            </option>
          ))}
        </select>
      </Field>
      <Field label={t('capturas.hora')}>
        <select value={timeMode} onChange={(e) => setTimeMode(e.target.value as Catch['timeSource'])}>
          <option value="ahora">{t('capturas.hora-ahora')}</option>
          <option value="exif" disabled={!exifTime}>
            {exifTime ? t('capturas.hora-foto', { hora: fmtDateTime(exifTime) }) : t('capturas.hora-foto-sin')}
          </option>
          <option value="manual">{t('capturas.hora-manual')}</option>
        </select>
      </Field>
      {timeMode === 'manual' && <input type="datetime-local" value={manual} onChange={(e) => setManual(e.target.value)} />}
      <Card title={t('capturas.especie')}>
        <input placeholder={t('capturas.buscar-especie')} value={speciesQ} onChange={(e) => setSpeciesQ(e.target.value)} />
        <select value={speciesId} onChange={(e) => setSpeciesId(e.target.value)} size={6} className="speciesselect">
          <option value="">{t('comun.sin-especificar')}</option>
          {speciesList.probable.map((s) => (
            <option key={s.id} value={s.id}>
              {s.commonName} ({s.scientificName})
            </option>
          ))}
          {speciesList.others.map((s) => (
            <option key={s.id} value={s.id}>
              {s.commonName}
            </option>
          ))}
          <option value={OTHER_SPECIES_ID}>{t('capturas.otra-especie')}</option>
        </select>
        {speciesId === OTHER_SPECIES_ID && <input placeholder={t('capturas.otra-texto')} value={other} onChange={(e) => setOther(e.target.value)} />}
        <p className="hint">{t('especies.por-validar')}</p>
      </Card>
      <div className="row2">
        <Field label={t('capturas.talla')}>
          <input inputMode="decimal" value={length} onChange={(e) => setLength(e.target.value)} />
        </Field>
        <Field label={t('capturas.peso')}>
          <input inputMode="decimal" value={weight} onChange={(e) => setWeight(e.target.value)} />
        </Field>
      </div>
      <Field label={t('capturas.senuelo')}>
        <select value={lureId} onChange={(e) => setLureId(e.target.value)}>
          <option value="">{t('comun.sin-especificar')}</option>
          {lures.map((l) => (
            <option key={l.id} value={l.id}>
              {l.name}
            </option>
          ))}
        </select>
      </Field>
      <div className="row2">
        <Field label={t('capturas.cana')}>
          <input value={rod} onChange={(e) => setRod(e.target.value)} />
        </Field>
        <Field label={t('capturas.carrete')}>
          <input value={reel} onChange={(e) => setReel(e.target.value)} />
        </Field>
      </div>
      <Field label={t('capturas.notas')}>
        <textarea rows={3} value={notes} onChange={(e) => setNotes(e.target.value)} />
      </Field>
      <p className="hint">{t('capturas.entorno-auto')}</p>
      <ErrorText msg={err} />
      <button className="primary" onClick={save} disabled={busy}>
        {busy ? t('comun.guardando') : t('comun.guardar')}
      </button>
    </Screen>
  );
}

export function CatchDetailScreen({ id }: { id: string }) {
  const nav = useNav();
  const c = useLive(() => db().catches.get(id), [id], undefined as Catch | undefined);
  const photo = useLive(async () => (c?.photoId ? db().photos.get(c.photoId) : undefined), [c?.photoId], undefined);
  const lure = useLive(async () => (c?.lureId ? db().lures.get(c.lureId) : undefined), [c?.lureId], undefined);
  const [withData, setWithData] = useState(true);
  const [msg, setMsg] = useState<string | null>(null);
  const url = useMemo(() => (photo ? URL.createObjectURL(new Blob([photo.data], { type: photo.mime })) : null), [photo]);
  useEffect(() => () => void (url && URL.revokeObjectURL(url)), [url]);
  if (!c) return <Screen title="…">{null}</Screen>;
  const e = c.environment;
  const name = getSpecies(c.speciesId)?.commonName ?? c.speciesOtherText ?? t('capturas.sin-especie');

  async function share() {
    setMsg(null);
    const blob = await renderCard(photo ? new Blob([photo.data], { type: photo.mime }) : null, cardLines(c!, lure), withData);
    const r = await shareFile(blob, 'captura.png', name);
    if (r === 'descargado') setMsg(t('compartir.descargado'));
  }
  async function exportPhoto() {
    if (!photo) return;
    const meta = { especie: name, hora: c!.time, tallaCm: c!.lengthCm, pesoKg: c!.weightKg, marea: e?.tide?.trend, luna: e?.moon.phaseName };
    const out = writeCatchMetadata(photo.data, meta);
    await shareFile(new Blob([out], { type: 'image/jpeg' }), 'captura.jpg', name);
  }
  async function remove() {
    if (!confirm(t('capturas.confirmar-borrar'))) return;
    await deleteCatch(id);
    nav.back();
  }

  return (
    <Screen title={name}>
      {url && <img className="photo" src={url} alt={name} />}
      <dl className="grid">
        <dt>{t('capturas.hora')}</dt>
        <dd>
          {fmtDateTime(c.time)} ({t(`capturas.fuente.${c.timeSource}`)})
        </dd>
        {c.lengthCm && (
          <>
            <dt>{t('capturas.talla')}</dt>
            <dd>{c.lengthCm} cm</dd>
          </>
        )}
        {c.weightKg && (
          <>
            <dt>{t('capturas.peso')}</dt>
            <dd>{c.weightKg} kg</dd>
          </>
        )}
        {lure && (
          <>
            <dt>{t('capturas.senuelo')}</dt>
            <dd>{lure.name}</dd>
          </>
        )}
        {e?.tide && (
          <>
            <dt>{t('marea.titulo')}</dt>
            <dd>
              {e.tide.heightM.toFixed(2)} m · {t(`marea.fase.${e.tide.trend}`)} · {e.tide.cycleRangeM} m · {e.tide.rateCmPerHour} cm/h
              {e.tide.stamp.status !== 'real' ? ` · ${t('marea.no-real-corto')}` : ''}
            </dd>
          </>
        )}
        {e?.wind && (
          <>
            <dt>{t('clima.viento')}</dt>
            <dd>
              {e.wind.speedKmh} km/h {compassPoint(e.wind.directionDeg)} · {t('clima.rafagas')} {e.wind.gustKmh} km/h
            </dd>
          </>
        )}
        {e?.wave && (
          <>
            <dt>{t('clima.oleaje')}</dt>
            <dd>{e.wave.heightM} m</dd>
          </>
        )}
        {e?.moon && (
          <>
            <dt>{t('astro.luna')}</dt>
            <dd>
              {t(`moon.${e.moon.phaseName}`)} ({Math.round(e.moon.illuminationPct)}%)
            </dd>
          </>
        )}
      </dl>
      {e?.pending && <p className="hint">{t('capturas.clima-pendiente-largo')}</p>}
      {c.notes && <p>{c.notes}</p>}
      <Card title={t('compartir.titulo')}>
        <label className="check">
          <input type="checkbox" checked={withData} onChange={(ev) => setWithData(ev.target.checked)} /> {t('compartir.con-datos')}
        </label>
        <p className="hint">{t('compartir.sin-ubicacion')}</p>
        <div className="buttons">
          <button onClick={share}>{t('compartir.tarjeta')}</button>
          {photo && <button onClick={exportPhoto}>{t('compartir.foto-metadatos')}</button>}
        </div>
        {msg && <p className="hint">{msg}</p>}
      </Card>
      <button className="danger" onClick={remove}>
        {t('comun.borrar')}
      </button>
      <Notice k="no-rescate" />
    </Screen>
  );
}
