import { useEffect, useState } from 'react';
import { db } from '../../db/db';
import type { Companion, Spot, Trip } from '../../db/types';
import { t } from '../../i18n';
import { getProfile } from '../../modules/catches';
import { tripLicenseReminder } from '../../modules/license';
import { getNotifier } from '../../modules/notifications';
import { addExpense, deleteTrip, makeCompanion, saveTrip, suggestShift, totalExpenses } from '../../modules/trips';
import { fmtDateTime, fromLocalInput, toLocalInput, zonedParts } from '../../modules/time';
import { Card, Empty, ErrorText, Field, Screen } from '../components';
import { useLive } from '../hooks';
import { useNav } from '../nav';

const clp = (n: number) => new Intl.NumberFormat('es-CL', { style: 'currency', currency: 'CLP', maximumFractionDigits: 0 }).format(n);

export function TripsScreen() {
  const nav = useNav();
  const trips = useLive(() => db().trips.orderBy('departure').reverse().toArray(), [], [] as Trip[]);
  const spots = useLive(() => db().spots.toArray(), [], [] as Spot[]);
  const name = (id: string) => spots.find((s) => s.id === id)?.name ?? '–';
  return (
    <Screen title={t('viajes.titulo')} back={false} actions={<button onClick={() => nav.go({ name: 'viaje-form' })}>{t('viajes.nuevo')}</button>}>
      {trips.length === 0 && <Empty text={t('viajes.vacio')} />}
      <ul className="list">
        {trips.map((tr) => (
          <li key={tr.id}>
            <button className="row" onClick={() => nav.go({ name: 'viaje-form', id: tr.id })}>
              <strong>{name(tr.spotId)}</strong>
              <small>
                {fmtDateTime(tr.departure)} · {t(`viajes.turno.${tr.shift ?? 'dia'}`)} · {clp(totalExpenses(tr))}
              </small>
            </button>
          </li>
        ))}
      </ul>
      <p className="hint">{t('viajes.notif-aviso')}</p>
    </Screen>
  );
}

export function TripFormScreen({ id, spotId: initialSpot }: { id?: string; spotId?: string }) {
  const nav = useNav();
  const spots = useLive(() => db().spots.orderBy('name').toArray(), [], [] as Spot[]);
  const [spotId, setSpotId] = useState(initialSpot ?? '');
  const [dep, setDep] = useState(toLocalInput(new Date(Date.now() + 2 * 86_400_000)));
  const [shift, setShift] = useState<Trip['shift']>(undefined);
  const [companions, setCompanions] = useState<Companion[]>([]);
  const [trip, setTrip] = useState<Trip | null>(null);
  const [nick, setNick] = useState('');
  const [rel, setRel] = useState<Companion['relation']>('adulto');
  const [amount, setAmount] = useState('');
  const [note, setNote] = useState('');
  const [licenseMsg, setLicenseMsg] = useState<string | null>(null);
  const [err, setErr] = useState<string | null>(null);

  useEffect(() => {
    if (!id) return;
    db().trips.get(id).then((tr) => {
      if (!tr) return;
      setTrip(tr);
      setSpotId(tr.spotId);
      setDep(toLocalInput(new Date(tr.departure)));
      setShift(tr.shift);
      setCompanions(tr.companions);
    });
  }, [id]);

  const spot = spots.find((s) => s.id === spotId);
  useEffect(() => {
    if (!spot) return setLicenseMsg(null);
    const d = zonedParts(fromLocalInput(dep));
    const ymd = `${d.y}-${String(d.mo).padStart(2, '0')}-${String(d.d).padStart(2, '0')}`;
    getProfile().then((p) => {
      const r = tripLicenseReminder(p, spot.waterType, ymd);
      setLicenseMsg(r === 'ninguno' ? null : t(`licencia.viaje.${r}`));
    });
  }, [spot, dep]);

  async function save() {
    setErr(null);
    if (!spot) return setErr(t('viajes.error.spot'));
    try {
      await (await getNotifier()).requestPermission();
      const departure = fromLocalInput(dep);
      const saved = await saveTrip({ spotId, departure, shift: shift ?? suggestShift(departure), companions }, spot.name, id ?? trip?.id);
      setTrip(saved);
      if (!id) nav.back();
    } catch (e) {
      setErr(e instanceof Error ? e.message : String(e));
    }
  }
  function addCompanion() {
    try {
      setCompanions((c) => [...c, makeCompanion(nick, rel)]);
      setNick('');
    } catch (e) {
      setErr((e as Error).message);
    }
  }
  async function addExp() {
    if (!trip) return;
    try {
      const next = addExpense(trip, parseFloat(amount.replace(/\./g, '').replace(',', '.')), note);
      await db().trips.put(next);
      setTrip(next);
      setAmount('');
      setNote('');
    } catch (e) {
      setErr((e as Error).message);
    }
  }
  async function remove() {
    if (!trip || !confirm(t('viajes.confirmar-borrar'))) return;
    await deleteTrip(trip.id);
    nav.back();
  }

  return (
    <Screen title={id ? t('viajes.editar') : t('viajes.nuevo')}>
      <Field label={t('viajes.spot')}>
        <select value={spotId} onChange={(e) => setSpotId(e.target.value)}>
          <option value="">–</option>
          {spots.map((s) => (
            <option key={s.id} value={s.id}>
              {s.name}
            </option>
          ))}
        </select>
      </Field>
      <Field label={t('viajes.salida')}>
        <input type="datetime-local" value={dep} onChange={(e) => setDep(e.target.value)} />
      </Field>
      <Field label={t('viajes.turno')}>
        <select value={shift ?? ''} onChange={(e) => setShift((e.target.value || undefined) as Trip['shift'])}>
          <option value="">{t('viajes.turno-auto')}</option>
          <option value="dia">{t('viajes.turno.dia')}</option>
          <option value="tarde">{t('viajes.turno.tarde')}</option>
          <option value="noche">{t('viajes.turno.noche')}</option>
        </select>
      </Field>
      {licenseMsg && <p className="banner">{licenseMsg}</p>}
      <Card title={t('viajes.acompanantes')}>
        <p className="hint">{t('viajes.acompanantes-ayuda')}</p>
        <ul className="list">
          {companions.map((c) => (
            <li key={c.id} className="row">
              <span>
                {c.nickname} · {t(`viajes.rel.${c.relation}`)}
              </span>
              <button className="link" onClick={() => setCompanions((x) => x.filter((y) => y.id !== c.id))}>
                {t('comun.borrar')}
              </button>
            </li>
          ))}
        </ul>
        <div className="row2">
          <input placeholder={t('viajes.apodo')} value={nick} onChange={(e) => setNick(e.target.value)} />
          <select value={rel} onChange={(e) => setRel(e.target.value as Companion['relation'])}>
            <option value="adulto">{t('viajes.rel.adulto')}</option>
            <option value="menor">{t('viajes.rel.menor')}</option>
          </select>
        </div>
        <button onClick={addCompanion}>{t('viajes.agregar')}</button>
      </Card>
      <ErrorText msg={err} />
      <button className="primary" onClick={save}>
        {t('comun.guardar')}
      </button>
      {trip && (
        <Card title={t('viajes.gastos')}>
          <ul className="list">
            {trip.expenses.map((x) => (
              <li key={x.id} className="row">
                <span>{x.note || '–'}</span>
                <span>{clp(x.amountCLP)}</span>
              </li>
            ))}
          </ul>
          <p>
            <strong>{t('viajes.total')}</strong> {clp(totalExpenses(trip))}
          </p>
          <div className="row2">
            <input inputMode="numeric" placeholder={t('viajes.monto')} value={amount} onChange={(e) => setAmount(e.target.value)} />
            <input placeholder={t('viajes.detalle')} value={note} onChange={(e) => setNote(e.target.value)} />
          </div>
          <button onClick={addExp}>{t('viajes.agregar-gasto')}</button>
          <button className="danger" onClick={remove}>
            {t('comun.borrar')}
          </button>
        </Card>
      )}
    </Screen>
  );
}
