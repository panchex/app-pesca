import { useEffect, useMemo, useState } from 'react';
import { db } from '../../db/db';
import type { Spot } from '../../db/types';
import { t } from '../../i18n';
import { astroAt } from '../../modules/astro';
import { googleMapsUrl, wazeUrl } from '../../modules/navigation';
import { loadMirror } from '../../modules/regulationsData';
import { queryRules } from '../../modules/regulations';
import { deleteSpot, updateSpot } from '../../modules/spots';
import { isTideView, tideView } from '../../modules/tides';
import { fmtDate, fmtDateTime, fmtTime, fromLocalInput, toLocalInput } from '../../modules/time';
import { compassPoint, nearestHour, windTrend } from '../../modules/weather/service';
import type { WeatherResult } from '../../modules/weather/types';
import { Card, Field, Notice, NotRealBanner, Screen } from '../components';
import { useLive, useNow } from '../hooks';
import { useNav } from '../nav';
import { weatherService } from '../weather';
import { TideChart } from './TideChart';

const MIRROR = loadMirror();

export function SpotDetailScreen({ id }: { id: string }) {
  const nav = useNav();
  const spot = useLive(() => db().spots.get(id), [id], undefined as Spot | undefined);
  const alerts = useLive(() => db().alerts.where('spotId').equals(id).toArray(), [id], []);
  const now = useNow(60);
  const [custom, setCustom] = useState<string>('');
  const at = useMemo(() => (custom ? fromLocalInput(custom) : now), [custom, now]);

  if (!spot) return <Screen title="…">{null}</Screen>;

  async function remove() {
    if (!confirm(t('spots.confirmar-borrar'))) return;
    await deleteSpot(id);
    nav.back();
  }

  return (
    <Screen title={spot.name} actions={<button onClick={() => nav.go({ name: 'spot-form', id })}>{t('comun.editar')}</button>}>
      <p className="hint">
        {t(`agua.${spot.waterType}`)}
        {spot.waterBodyName ? ` · ${spot.waterBodyName}` : ''} · {t('spots.privado')}
      </p>
      <Field label={t('spot.momento')}>
        <div className="row2">
          <input type="datetime-local" value={custom || toLocalInput(now)} onChange={(e) => setCustom(e.target.value)} />
          {custom && <button onClick={() => setCustom('')}>{t('spot.ahora')}</button>}
        </div>
      </Field>
      <TidePanel spot={spot} at={at} />
      <WeatherPanel spot={spot} at={at} />
      <AstroPanel spot={spot} at={at} />
      <RulesPanel spot={spot} at={at} />
      <Card title={t('alertas.titulo')}>
        {alerts.length === 0 && <p className="hint">{t('alertas.vacio')}</p>}
        <ul className="list">
          {alerts.map((a) => (
            <li key={a.id} className="row">
              <span>
                {a.maxWindKmh !== undefined ? `${t('alertas.viento-max')} ${a.maxWindKmh} km/h · ` : ''}
                {a.tidePhases.map((p) => t(`marea.fase.${p}`)).join(', ')} · {a.hourFrom}–{a.hourTo} h
              </span>
              <button className="link" onClick={() => db().alerts.delete(a.id)}>
                {t('comun.borrar')}
              </button>
            </li>
          ))}
        </ul>
        <button onClick={() => nav.go({ name: 'alerta-form', spotId: id })}>{t('alertas.nueva')}</button>
      </Card>
      <Card title={t('spot.acciones')}>
        <div className="buttons">
          <button onClick={() => nav.go({ name: 'captura-form', spotId: id })}>{t('capturas.nueva')}</button>
          <button onClick={() => nav.go({ name: 'viaje-form', spotId: id })}>{t('viajes.nuevo')}</button>
          <a className="button" href={wazeUrl(spot.lat, spot.lon)} target="_blank" rel="noreferrer">
            {t('spot.ir-waze')}
          </a>
          <a className="button" href={googleMapsUrl(spot.lat, spot.lon)} target="_blank" rel="noreferrer">
            {t('spot.ir-google')}
          </a>
          <button className="danger" onClick={remove}>
            {t('comun.borrar')}
          </button>
        </div>
        <p className="hint">{t('spot.navegacion-aviso')}</p>
      </Card>
      <Notice k="no-rescate" />
    </Screen>
  );
}

function TidePanel({ spot, at }: { spot: Spot; at: Date }) {
  const v = useMemo(() => tideView(spot, at), [spot, at]);
  const [showOffset, setShowOffset] = useState(false);
  if (!isTideView(v)) {
    return (
      <Card title={t('marea.titulo')} muted>
        <p>{v.kind === 'sin-marea' ? t('marea.sin-marea') : t('marea.sin-estacion')}</p>
      </Card>
    );
  }
  const s = v.state;
  return (
    <Card title={t('marea.titulo')}>
      {!v.isRealData && <NotRealBanner label={v.station.label ?? t('marea.no-real')} />}
      <div className="big">
        {v.heightShownM.toFixed(2)} m <span className={`trend ${s.trend}`}>{s.trend === 'subiendo' ? '↑' : '↓'} {t(`marea.fase.${s.trend}`)}</span>
      </div>
      <dl className="grid">
        <dt>{t('marea.fuerza-rango')}</dt>
        <dd>{s.cycleRangeM.toFixed(2)} m</dd>
        <dt>{t('marea.fuerza-velocidad')}</dt>
        <dd>
          {Math.abs(Math.round(s.rateCmPerHour))} cm/h ({t('marea.media-ciclo')} {Math.round(s.meanCycleRateCmPerHour)} cm/h)
        </dd>
        <dt>{t('marea.proximo-cambio')}</dt>
        <dd>
          {t(`marea.${s.next.type === 'high' ? 'pleamar' : 'bajamar'}`)} {fmtTime(s.next.time)} ({t('marea.en-min', { min: Math.round(s.minutesToNext) })})
        </dd>
      </dl>
      <TideChart points={v.nextHours} />
      <table className="extremes">
        <tbody>
          {v.nextExtremes.map((e) => (
            <tr key={e.time.toISOString()}>
              <td>{t(`marea.${e.type === 'high' ? 'pleamar' : 'bajamar'}`)}</td>
              <td>{fmtDateTime(e.time)}</td>
              <td>{e.heightShownM.toFixed(2)} m</td>
            </tr>
          ))}
        </tbody>
      </table>
      <p className={`precision p-${v.precision}`}>
        {t(`marea.precision.${v.precision}`)} · {v.station.name} · {t('marea.distancia', { km: Math.round(v.distanceKm) })}
      </p>
      <p className="hint">{v.station.datum.chartDatumOffsetM == null ? t('marea.datum-medio') : t('marea.datum-nrs')}</p>
      <button className="link" onClick={() => setShowOffset((x) => !x)}>
        {t('marea.ajustar')}
      </button>
      {showOffset && <OffsetForm spot={spot} />}
      <Notice k="marea-prediccion" />
    </Card>
  );
}

function OffsetForm({ spot }: { spot: Spot }) {
  const o = spot.tideManualOffset;
  const [min, setMin] = useState(String(o?.timeMinutes ?? 0));
  const [factor, setFactor] = useState(String(o?.heightFactor ?? 1));
  const [off, setOff] = useState(String(o?.heightOffsetM ?? 0));
  const num = (s: string) => parseFloat(s.replace(',', '.'));
  async function save(clear = false) {
    const v = { timeMinutes: num(min), heightFactor: num(factor), heightOffsetM: num(off) };
    if (!clear && (!Number.isFinite(v.timeMinutes) || !Number.isFinite(v.heightFactor) || v.heightFactor <= 0 || !Number.isFinite(v.heightOffsetM))) return;
    await updateSpot(spot.id, {}, { tideManualOffset: clear ? undefined : v });
  }
  return (
    <div className="subform">
      <p className="hint">{t('marea.ajustar-ayuda')}</p>
      <div className="row3">
        <Field label={t('marea.desfase-min')}>
          <input inputMode="numeric" value={min} onChange={(e) => setMin(e.target.value)} />
        </Field>
        <Field label={t('marea.factor')}>
          <input inputMode="decimal" value={factor} onChange={(e) => setFactor(e.target.value)} />
        </Field>
        <Field label={t('marea.desfase-m')}>
          <input inputMode="decimal" value={off} onChange={(e) => setOff(e.target.value)} />
        </Field>
      </div>
      <div className="buttons">
        <button onClick={() => save()}>{t('comun.guardar')}</button>
        <button onClick={() => save(true)}>{t('marea.quitar-ajuste')}</button>
      </div>
    </div>
  );
}

function WeatherPanel({ spot, at }: { spot: Spot; at: Date }) {
  const [w, setW] = useState<WeatherResult | null>(null);
  const [err, setErr] = useState(false);
  const hourKey = Math.floor(at.getTime() / 3_600_000);
  useEffect(() => {
    let alive = true;
    setErr(false);
    const from = new Date(hourKey * 3_600_000 - 3_600_000);
    const to = new Date(hourKey * 3_600_000 + 6 * 3_600_000);
    weatherService()
      .get({ lat: spot.lat, lon: spot.lon, from, to, marine: spot.waterType === 'mar' })
      .then((r) => alive && setW(r))
      .catch(() => alive && setErr(true));
    return () => {
      alive = false;
    };
  }, [spot.lat, spot.lon, spot.waterType, hourKey]);
  const h = w ? nearestHour(w.hourly, at) : undefined;
  return (
    <Card title={t('clima.titulo')}>
      {err && <p className="hint">{t('clima.sin-red')}</p>}
      {w && !h && <p className="hint">{t('clima.sin-datos')}</p>}
      {w && h && (
        <>
          <dl className="grid">
            <dt>{t('clima.viento')}</dt>
            <dd>
              {h.windKmh ?? '–'} km/h {compassPoint(h.windDirDeg)}
            </dd>
            <dt>{t('clima.rafagas')}</dt>
            <dd>{h.gustKmh ?? '–'} km/h</dd>
            <dt>{t('clima.tendencia')}</dt>
            <dd>{t(`clima.tendencia.${windTrend(w.hourly, at, 4)}`)}</dd>
            {spot.waterType === 'mar' && (
              <>
                <dt>{t('clima.oleaje')}</dt>
                <dd>{w.marineUnavailable || h.waveM == null ? t('clima.sin-oleaje') : `${h.waveM} m · ${h.wavePeriodS ?? '–'} s · ${compassPoint(h.waveDirDeg)}`}</dd>
              </>
            )}
          </dl>
          <p className="hint">
            {w.attribution} · {t(`clima.${w.kind}`)} · {t('clima.consultado', { fecha: fmtDateTime(w.fetchedAt) })}
            {w.stale ? ` · ${t('clima.viejo')}` : ''}
          </p>
        </>
      )}
      <Notice k="viento-tendencia" />
    </Card>
  );
}

function AstroPanel({ spot, at }: { spot: Spot; at: Date }) {
  const a = useMemo(() => astroAt(spot.lat, spot.lon, at), [spot.lat, spot.lon, at]);
  return (
    <Card title={t('astro.titulo')}>
      <dl className="grid">
        <dt>{t('astro.luna')}</dt>
        <dd>
          {t(`moon.${a.moon.phaseName}`)} ({Math.round(a.moon.illuminationPct)}%)
        </dd>
        <dt>{t('astro.sale-luna')}</dt>
        <dd>{a.moon.rise ? fmtTime(a.moon.rise) : '–'}</dd>
        <dt>{t('astro.pone-luna')}</dt>
        <dd>{a.moon.set ? fmtTime(a.moon.set) : '–'}</dd>
        <dt>{t('astro.amanecer')}</dt>
        <dd>{a.sun.sunrise ? fmtTime(a.sun.sunrise) : '–'}</dd>
        <dt>{t('astro.atardecer')}</dt>
        <dd>{a.sun.sunset ? fmtTime(a.sun.sunset) : '–'}</dd>
      </dl>
    </Card>
  );
}

function RulesPanel({ spot, at }: { spot: Spot; at: Date }) {
  const a = queryRules({ waterType: spot.waterType, bodyName: spot.waterBodyName, regionCode: spot.region, date: at }, MIRROR);
  return (
    <Card title={t('norma.titulo')} muted={a.stale}>
      {a.isExample && <NotRealBanner label={MIRROR.label ?? t('norma.ejemplo')} />}
      {a.stale && <p className="banner">{t('norma.desactualizada', { dias: a.daysSinceSource })}</p>}
      {a.usedGeneral && <p className="hint">{t('norma.usa-general')}</p>}
      {a.needsSectionConfirmation && <p className="hint">{t('norma.confirmar-tramo')}</p>}
      {a.rules.length === 0 && <p>{t('norma.sin-reglas')}</p>}
      <ul className="list">
        {a.rules.map((r) => (
          <li key={r.id}>
            <strong>{t(`norma.tipo.${r.kind}`)}</strong>: {r.text}
            {r.minSizeCm ? ` · ${r.minSizeCm} cm` : ''}
            {r.dailyQuota ? ` · ${r.dailyQuota}/día` : ''}
            <br />
            <small>{r.citation}</small>
          </li>
        ))}
      </ul>
      <p className="hint">{t('norma.fuente', { fuente: MIRROR.source.name, fecha: fmtDate(`${MIRROR.source.sourceDate}T12:00:00Z`) })}</p>
      <Notice k="norma-vigente" />
    </Card>
  );
}
