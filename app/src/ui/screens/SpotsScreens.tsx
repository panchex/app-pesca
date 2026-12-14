import { useEffect, useMemo, useState } from 'react';
import { db } from '../../db/db';
import type { WaterType } from '../../db/types';
import { t } from '../../i18n';
import { getLocationProvider, loadWaterBodies, REGIONS, suggestWaterBodies } from '../../modules/geo';
import { createSpot, getSpot, updateSpot, ValidationError } from '../../modules/spots';
import { Card, Empty, ErrorText, Field, NotRealBanner, Screen } from '../components';
import { useLive } from '../hooks';
import { useNav } from '../nav';

export function SpotsScreen() {
  const nav = useNav();
  const spots = useLive(() => db().spots.orderBy('name').toArray(), [], []);
  return (
    <Screen title={t('spots.titulo')} back={false} actions={<button onClick={() => nav.go({ name: 'spot-form' })}>{t('spots.nuevo')}</button>}>
      <p className="hint">{t('spots.privados')}</p>
      {spots.length === 0 && <Empty text={t('spots.vacio')} />}
      <ul className="list">
        {spots.map((s) => (
          <li key={s.id}>
            <button className="row" onClick={() => nav.go({ name: 'spot', id: s.id })}>
              <strong>{s.name}</strong>
              <small>
                {t(`agua.${s.waterType}`)}
                {s.waterBodyName ? ` · ${s.waterBodyName}` : ''}
              </small>
            </button>
          </li>
        ))}
      </ul>
    </Screen>
  );
}

const WB = loadWaterBodies();

export function SpotFormScreen({ id, lat, lon }: { id?: string; lat?: number; lon?: number }) {
  const nav = useNav();
  const [name, setName] = useState('');
  const [latS, setLat] = useState(lat?.toFixed(6) ?? '');
  const [lonS, setLon] = useState(lon?.toFixed(6) ?? '');
  const [waterType, setWaterType] = useState<WaterType>('mar');
  const [region, setRegion] = useState('');
  const [body, setBody] = useState('');
  const [notes, setNotes] = useState('');
  const [err, setErr] = useState<string | null>(null);
  const [busy, setBusy] = useState(false);

  useEffect(() => {
    if (!id) return;
    getSpot(id).then((s) => {
      if (!s) return;
      setName(s.name);
      setLat(String(s.lat));
      setLon(String(s.lon));
      setWaterType(s.waterType);
      setRegion(s.region ?? '');
      setBody(s.waterBodyName ?? '');
      setNotes(s.notes ?? '');
    });
  }, [id]);

  const suggestions = useMemo(
    () => (waterType === 'mar' || body.length < 2 ? [] : suggestWaterBodies(body, waterType, region || null, WB.items)),
    [body, waterType, region],
  );

  async function useGps() {
    setErr(null);
    setBusy(true);
    try {
      const p = await (await getLocationProvider()).current();
      setLat(p.lat.toFixed(6));
      setLon(p.lon.toFixed(6));
    } catch {
      setErr(t('spots.error.gps'));
    } finally {
      setBusy(false);
    }
  }

  async function save() {
    setErr(null);
    const input = { name, lat: parseFloat(latS.replace(',', '.')), lon: parseFloat(lonS.replace(',', '.')), waterType, region: region || undefined, waterBodyName: body || undefined, notes };
    try {
      const s = id ? await updateSpot(id, input) : await createSpot(input);
      nav.back();
      if (!id) nav.go({ name: 'spot', id: s.id });
    } catch (e) {
      setErr(e instanceof ValidationError ? e.message : String(e));
    }
  }

  return (
    <Screen title={id ? t('spots.editar') : t('spots.nuevo')}>
      <Field label={t('spots.nombre')}>
        <input value={name} onChange={(e) => setName(e.target.value)} maxLength={80} />
      </Field>
      <div className="row2">
        <Field label={t('spots.lat')}>
          <input inputMode="decimal" value={latS} onChange={(e) => setLat(e.target.value)} />
        </Field>
        <Field label={t('spots.lon')}>
          <input inputMode="decimal" value={lonS} onChange={(e) => setLon(e.target.value)} />
        </Field>
      </div>
      <button onClick={useGps} disabled={busy}>
        {t('spots.usar-gps')}
      </button>
      <Field label={t('spots.tipo')}>
        <select value={waterType} onChange={(e) => setWaterType(e.target.value as WaterType)}>
          <option value="mar">{t('agua.mar')}</option>
          <option value="lago">{t('agua.lago')}</option>
          <option value="rio">{t('agua.rio')}</option>
        </select>
      </Field>
      <Field label={t('spots.region')}>
        <select value={region} onChange={(e) => setRegion(e.target.value)}>
          <option value="">{t('comun.sin-especificar')}</option>
          {REGIONS.map((r) => (
            <option key={r.code} value={r.code}>
              {r.name}
            </option>
          ))}
        </select>
      </Field>
      {waterType !== 'mar' && (
        <Card>
          {WB.isExample && <NotRealBanner label={t('spots.cuerpos-ejemplo')} />}
          <Field label={waterType === 'lago' ? t('spots.nombre-lago') : t('spots.nombre-rio')}>
            <input value={body} onChange={(e) => setBody(e.target.value)} list="wb-suggest" />
          </Field>
          <ul className="suggest">
            {suggestions.map((s) => (
              <li key={s.body.id}>
                <button className="link" onClick={() => setBody(s.body.name)}>
                  {s.label}
                </button>
              </li>
            ))}
          </ul>
        </Card>
      )}
      <Field label={t('spots.notas')}>
        <textarea value={notes} onChange={(e) => setNotes(e.target.value)} rows={3} />
      </Field>
      <ErrorText msg={err} />
      <button className="primary" onClick={save}>
        {t('comun.guardar')}
      </button>
    </Screen>
  );
}
