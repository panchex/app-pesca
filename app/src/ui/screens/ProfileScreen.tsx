import { useEffect, useState } from 'react';
import { CONFIG } from '../../config/appConfig';
import { db } from '../../db/db';
import type { Profile } from '../../db/types';
import { t } from '../../i18n';
import { defaultProfile, getProfile } from '../../modules/catches';
import { computeExpiry, licenseStatus } from '../../modules/license';
import { getNotifier, noticeId } from '../../modules/notifications';
import { fmtDate, zonedParts, zonedToUtc } from '../../modules/time';
import { Card, Field, Screen } from '../components';

function todayYmd(): string {
  const p = zonedParts(new Date());
  return `${p.y}-${String(p.mo).padStart(2, '0')}-${String(p.d).padStart(2, '0')}`;
}

/** Perfil local con la licencia de pesca recreativa (RF-7.4). Sin edad ni datos de salud. */
export function ProfileScreen() {
  const [p, setP] = useState<Profile>(defaultProfile());
  const [saved, setSaved] = useState(false);
  useEffect(() => {
    getProfile().then((x) => setP({ ...x, remindDaysBefore: x.remindDaysBefore ?? CONFIG.license.defaultRemindDaysBefore }));
  }, []);

  async function save() {
    const next: Profile = { ...p };
    if (next.exempt) {
      next.licenseType = undefined;
      next.licenseDuration = undefined;
      next.purchaseDate = undefined;
      next.expiresOn = undefined;
    } else if (next.purchaseDate && next.licenseDuration) {
      next.expiresOn = computeExpiry(next.purchaseDate, next.licenseDuration);
    }
    await db().profile.put(next);
    // recordatorio local antes del vencimiento
    const n = await getNotifier();
    const id = noticeId('license');
    await n.cancel([id]);
    if (next.expiresOn && !next.exempt) {
      const [y, m, d] = next.expiresOn.split('-').map(Number);
      const at = new Date(zonedToUtc(y, m, d, 10, 0).getTime() - next.remindDaysBefore * 86_400_000);
      await n.schedule([{ id, at, title: t('licencia.notif.titulo'), body: t('licencia.notif.cuerpo', { fecha: fmtDate(zonedToUtc(y, m, d, 12)) }) }]);
    }
    setP(next);
    setSaved(true);
  }

  const st = licenseStatus(p, todayYmd());
  return (
    <Screen title={t('perfil.titulo')}>
      <Card title={t('licencia.titulo')}>
        <p className={`status s-${st}`}>{t(`licencia.estado.${st}`)}</p>
        <label className="check">
          <input type="checkbox" checked={p.exempt} onChange={(e) => setP({ ...p, exempt: e.target.checked })} /> {t('licencia.exento')}
        </label>
        <p className="hint">{t('licencia.exento-ayuda')}</p>
        {!p.exempt && (
          <>
            <Field label={t('licencia.tipo')}>
              <select value={p.licenseType ?? ''} onChange={(e) => setP({ ...p, licenseType: (e.target.value || undefined) as Profile['licenseType'] })}>
                <option value="">–</option>
                <option value="continental">{t('licencia.continental')}</option>
                <option value="maritima">{t('licencia.maritima')}</option>
                <option value="ambas">{t('licencia.ambas')}</option>
              </select>
            </Field>
            <Field label={t('licencia.duracion')}>
              <select value={p.licenseDuration ?? ''} onChange={(e) => setP({ ...p, licenseDuration: (e.target.value || undefined) as Profile['licenseDuration'] })}>
                <option value="">–</option>
                <option value="anual">{t('licencia.anual')}</option>
                <option value="mensual">{t('licencia.mensual')}</option>
                <option value="semanal">{t('licencia.semanal')}</option>
              </select>
            </Field>
            <Field label={t('licencia.compra')}>
              <input type="date" value={p.purchaseDate ?? ''} onChange={(e) => setP({ ...p, purchaseDate: e.target.value || undefined })} />
            </Field>
            {p.expiresOn && <p>{t('licencia.vence', { fecha: p.expiresOn })}</p>}
            <p className="hint">{t('licencia.vence-supuesto')}</p>
            <Field label={t('licencia.avisar-dias')}>
              <input inputMode="numeric" value={p.remindDaysBefore} onChange={(e) => setP({ ...p, remindDaysBefore: Math.max(0, Number(e.target.value) || 0) })} />
            </Field>
          </>
        )}
        <button className="primary" onClick={save}>
          {t('comun.guardar')}
        </button>
        {saved && <p className="hint">{t('comun.guardado')}</p>}
      </Card>
    </Screen>
  );
}
