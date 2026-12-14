import { useState } from 'react';
import { db, newId, nowIso } from '../../db/db';
import type { Alert, Spot, TidePhaseFilter } from '../../db/types';
import { t } from '../../i18n';
import { evaluateAlert, planAlertNotices } from '../../modules/alerts';
import { getNotifier } from '../../modules/notifications';
import { spotTide } from '../../modules/tides';
import { fmtTime } from '../../modules/time';
import { ErrorText, Field, Screen } from '../components';
import { useNav } from '../nav';
import { weatherService } from '../weather';

const PHASES: TidePhaseFilter[] = ['subiendo', 'bajando', 'cerca-pleamar', 'cerca-bajamar'];

/** Revisa el pronóstico de las próximas 48 h y programa avisos locales. Se llama al guardar y al abrir la app. */
export async function refreshAlert(alert: Alert, spot: Spot, now = new Date()): Promise<number[]> {
  const n = await getNotifier();
  await n.cancel(alert.notificationIds);
  if (!alert.enabled) return [];
  const w = alert.maxWindKmh !== undefined ? await weatherService().get({ lat: spot.lat, lon: spot.lon, from: now, to: new Date(now.getTime() + 48 * 3_600_000), marine: false }) : null;
  const hourly = w?.hourly ?? Array.from({ length: 48 }, (_, i) => ({ time: new Date(Math.ceil(now.getTime() / 3_600_000) * 3_600_000 + i * 3_600_000), windKmh: null, gustKmh: null, windDirDeg: null }));
  const tr = spotTide(spot);
  const windows = evaluateAlert(alert, hourly, tr.kind === 'ok' ? tr.curve : null);
  const notices = planAlertNotices(alert.id, spot.name, windows, now, t('alertas.notif.titulo'), (x) => t('alertas.notif.cuerpo', { desde: fmtTime(x.start), hasta: fmtTime(x.end) }));
  await n.schedule(notices);
  return notices.map((x) => x.id);
}

export function AlertFormScreen({ spotId }: { spotId: string }) {
  const nav = useNav();
  const [wind, setWind] = useState('20');
  const [useWind, setUseWind] = useState(true);
  const [phases, setPhases] = useState<TidePhaseFilter[]>([]);
  const [from, setFrom] = useState('6');
  const [to, setTo] = useState('20');
  const [err, setErr] = useState<string | null>(null);

  async function save() {
    setErr(null);
    const spot = await db().spots.get(spotId);
    if (!spot) return;
    const a: Alert = {
      id: newId(),
      spotId,
      enabled: true,
      maxWindKmh: useWind ? Number(wind) : undefined,
      tidePhases: phases,
      hourFrom: Math.max(0, Math.min(23, Number(from))),
      hourTo: Math.max(1, Math.min(24, Number(to))),
      notificationIds: [],
      createdAt: nowIso(),
    };
    try {
      await (await getNotifier()).requestPermission();
      a.notificationIds = await refreshAlert(a, spot).catch(() => []);
      await db().alerts.put(a);
      nav.back();
    } catch (e) {
      setErr(String(e));
    }
  }

  return (
    <Screen title={t('alertas.nueva')}>
      <label className="check">
        <input type="checkbox" checked={useWind} onChange={(e) => setUseWind(e.target.checked)} /> {t('alertas.viento-max')}
      </label>
      {useWind && <input inputMode="numeric" value={wind} onChange={(e) => setWind(e.target.value)} aria-label={t('alertas.viento-max')} />}
      <Field label={t('alertas.marea')}>
        <div className="chips">
          {PHASES.map((p) => (
            <label key={p} className="check">
              <input type="checkbox" checked={phases.includes(p)} onChange={(e) => setPhases((x) => (e.target.checked ? [...x, p] : x.filter((y) => y !== p)))} /> {t(`marea.fase.${p}`)}
            </label>
          ))}
        </div>
      </Field>
      <div className="row2">
        <Field label={t('alertas.desde')}>
          <input inputMode="numeric" value={from} onChange={(e) => setFrom(e.target.value)} />
        </Field>
        <Field label={t('alertas.hasta')}>
          <input inputMode="numeric" value={to} onChange={(e) => setTo(e.target.value)} />
        </Field>
      </div>
      <p className="hint">{t('alertas.ayuda')}</p>
      <ErrorText msg={err} />
      <button className="primary" onClick={save}>
        {t('comun.guardar')}
      </button>
    </Screen>
  );
}
