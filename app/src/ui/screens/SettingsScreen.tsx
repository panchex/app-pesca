import { useEffect, useRef, useState } from 'react';
import { CONFIG } from '../../config/appConfig';
import { getSetting, setSetting } from '../../db/db';
import { t } from '../../i18n';
import { backupToBlob, exportAll, importAll, parseBackup } from '../../modules/backup';
import { shareFile } from '../../modules/share';
import { applyTheme, type Theme } from '../App';
import { Card, ErrorText, Screen } from '../components';

export function SettingsScreen() {
  const [theme, setTheme] = useState<Theme>(CONFIG.ui.defaultTheme);
  const [msg, setMsg] = useState<string | null>(null);
  const [err, setErr] = useState<string | null>(null);
  const [mode, setMode] = useState<'merge' | 'replace'>('merge');
  const file = useRef<HTMLInputElement>(null);
  useEffect(() => {
    getSetting<Theme>('theme', CONFIG.ui.defaultTheme).then(setTheme);
  }, []);

  async function toggleTheme() {
    const next: Theme = theme === 'dark' ? 'light' : 'dark';
    setTheme(next);
    applyTheme(next);
    await setSetting('theme', next);
  }
  async function doExport() {
    setErr(null);
    const b = await exportAll();
    const stamp = new Date().toISOString().slice(0, 10);
    await shareFile(backupToBlob(b), `app-pesca-respaldo-${stamp}.json`, t('ajustes.exportar'));
    setMsg(t('ajustes.exportado'));
  }
  async function doImport(f: File | undefined) {
    setErr(null);
    setMsg(null);
    if (!f) return;
    try {
      const b = parseBackup(await f.text());
      if (mode === 'replace' && !confirm(t('ajustes.confirmar-reemplazar'))) return;
      const counts = await importAll(b, mode);
      setMsg(t('ajustes.importado', { spots: counts.spots, capturas: counts.catches }));
    } catch (e) {
      setErr(t('ajustes.error-importar', { error: (e as Error).message }));
    }
  }

  return (
    <Screen title={t('ajustes.titulo')}>
      <Card title={t('ajustes.apariencia')}>
        <label className="check">
          <input type="checkbox" role="switch" checked={theme === 'dark'} onChange={toggleTheme} /> {t('ajustes.modo-oscuro')}
        </label>
      </Card>
      <Card title={t('ajustes.datos')}>
        <p className="hint">{t('ajustes.datos-ayuda')}</p>
        <button onClick={doExport}>{t('ajustes.exportar')}</button>
        <div className="row2">
          <select value={mode} onChange={(e) => setMode(e.target.value as 'merge' | 'replace')} aria-label={t('ajustes.modo-importar')}>
            <option value="merge">{t('ajustes.fusionar')}</option>
            <option value="replace">{t('ajustes.reemplazar')}</option>
          </select>
          <button onClick={() => file.current?.click()}>{t('ajustes.importar')}</button>
        </div>
        <input ref={file} type="file" accept="application/json,.json" hidden onChange={(e) => doImport(e.target.files?.[0])} />
        {msg && <p className="hint">{msg}</p>}
        <ErrorText msg={err} />
      </Card>
      <Card title={t('ajustes.plan')}>
        <p>{t('ajustes.plan-local')}</p>
        <p className="hint">
          {t('ajustes.plan-propuesta', {
            fotos: CONFIG.plans.freeBackedUpCatchesWithPhoto,
            gb: CONFIG.plans.storageQuotaGB,
            mensual: CONFIG.plans.pricesCLP.monthly,
            anual: CONFIG.plans.pricesCLP.annualTotal,
          })}
        </p>
      </Card>
    </Screen>
  );
}
