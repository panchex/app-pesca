import { useState } from 'react';
import { db } from '../../db/db';
import { t } from '../../i18n';
import { deleteLure, lureStats, saveLure, type LureStats } from '../../modules/catches';
import { CATALOG, searchSpecies, SPECIES } from '../../modules/species';
import { fmtDateTime } from '../../modules/time';
import { Card, Empty, ErrorText, Field, NotRealBanner, Screen } from '../components';
import { useLive } from '../hooks';

export function GearScreen() {
  const lures = useLive(() => db().lures.orderBy('name').toArray(), [], []);
  const [name, setName] = useState('');
  const [type, setType] = useState('');
  const [color, setColor] = useState('');
  const [weight, setWeight] = useState('');
  const [qty, setQty] = useState('');
  const [err, setErr] = useState<string | null>(null);
  const [stats, setStats] = useState<LureStats | null>(null);

  async function add() {
    setErr(null);
    try {
      await saveLure({ name, type, color, weightG: weight ? Number(weight.replace(',', '.')) : undefined, quantity: qty ? Number(qty) : undefined });
      setName('');
      setType('');
      setColor('');
      setWeight('');
      setQty('');
    } catch (e) {
      setErr((e as Error).message);
    }
  }

  return (
    <Screen title={t('equipo.titulo')}>
      {lures.length === 0 && <Empty text={t('equipo.vacio')} />}
      <ul className="list">
        {lures.map((l) => (
          <li key={l.id} className="row">
            <button className="link" onClick={async () => setStats((await lureStats(l.id)) ?? null)}>
              {l.name}
              {l.weightG ? ` · ${l.weightG} g` : ''}
              {l.color ? ` · ${l.color}` : ''}
              {l.quantity !== undefined ? ` · x${l.quantity}` : ''}
            </button>
            <button className="link" onClick={() => deleteLure(l.id)}>
              {t('comun.borrar')}
            </button>
          </li>
        ))}
      </ul>
      {stats && (
        <Card title={t('equipo.estadistica', { nombre: stats.lure.name })}>
          <p>{t('equipo.capturas', { n: stats.catches.length, spots: stats.spotIds.length })}</p>
          <ul className="list">
            {stats.catches.slice(0, 10).map((c) => (
              <li key={c.id}>
                {fmtDateTime(c.time)}
                {c.environment?.tide ? ` · ${t(`marea.fase.${c.environment.tide.trend}`)}` : ''}
                {c.environment?.moon ? ` · ${t(`moon.${c.environment.moon.phaseName}`)}` : ''}
              </li>
            ))}
          </ul>
        </Card>
      )}
      <Card title={t('equipo.nuevo')}>
        <Field label={t('equipo.nombre')}>
          <input value={name} onChange={(e) => setName(e.target.value)} />
        </Field>
        <div className="row2">
          <Field label={t('equipo.tipo')}>
            <input value={type} onChange={(e) => setType(e.target.value)} />
          </Field>
          <Field label={t('equipo.color')}>
            <input value={color} onChange={(e) => setColor(e.target.value)} />
          </Field>
        </div>
        <div className="row2">
          <Field label={t('equipo.peso')}>
            <input inputMode="decimal" value={weight} onChange={(e) => setWeight(e.target.value)} />
          </Field>
          <Field label={t('equipo.cantidad')}>
            <input inputMode="numeric" value={qty} onChange={(e) => setQty(e.target.value)} />
          </Field>
        </div>
        <ErrorText msg={err} />
        <button className="primary" onClick={add}>
          {t('comun.agregar')}
        </button>
      </Card>
    </Screen>
  );
}

export function SpeciesScreen() {
  const [q, setQ] = useState('');
  const list = q ? searchSpecies(q) : [...SPECIES].sort((a, b) => a.commonName.localeCompare(b.commonName, 'es'));
  return (
    <Screen title={t('especies.titulo')}>
      <NotRealBanner label={CATALOG.label ?? t('especies.por-validar')} />
      <input placeholder={t('capturas.buscar-especie')} value={q} onChange={(e) => setQ(e.target.value)} />
      <ul className="list">
        {list.map((s) => (
          <li key={s.id}>
            <strong>{s.commonName}</strong> <em>{s.scientificName}</em>
            <br />
            <small>
              {s.waters.map((w) => t(`agua.${w}`)).join(', ')}
              {s.aliases.length ? ` · ${s.aliases.join(', ')}` : ''}
            </small>
            {s.photo && (
              <small>
                <br />
                {t('especies.foto-licencia', { autor: s.photo.author, licencia: s.photo.license })}
              </small>
            )}
          </li>
        ))}
      </ul>
    </Screen>
  );
}
