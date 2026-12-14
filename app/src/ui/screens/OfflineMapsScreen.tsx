import { useEffect, useState } from 'react';
import { t } from '../../i18n';
import { deletePack, downloadPack, isPackStored, mapsBaseUrl, PACKS_FILE, type MapPack } from '../../modules/maps';
import { Card, ErrorText, NotRealBanner, Screen } from '../components';

/** Descarga de mapas por provincia para usar sin señal (RF-10). */
export function OfflineMapsScreen() {
  const base = mapsBaseUrl();
  const [stored, setStored] = useState<Record<string, boolean>>({});
  const [progress, setProgress] = useState<Record<string, number>>({});
  const [err, setErr] = useState<string | null>(null);

  async function refresh() {
    const r: Record<string, boolean> = {};
    for (const p of PACKS_FILE.packs) r[p.id] = await isPackStored(p, base);
    setStored(r);
  }
  useEffect(() => {
    refresh();
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, []);

  async function dl(p: MapPack) {
    setErr(null);
    try {
      await downloadPack(p, base, (f) => setProgress((x) => ({ ...x, [p.id]: f })));
    } catch (e) {
      setErr((e as Error).message);
    }
    await refresh();
  }

  return (
    <Screen title={t('mapas.titulo')}>
      {PACKS_FILE.label && <NotRealBanner label={PACKS_FILE.label} />}
      {!base && <p className="banner">{t('mapas.sin-servidor')}</p>}
      {PACKS_FILE.packs.map((p) => (
        <Card key={p.id} title={p.name}>
          <p className="hint">{p.sizeMB ? `${p.sizeMB} MB` : t('mapas.tamano-desconocido')}</p>
          {stored[p.id] ? (
            <button onClick={() => deletePack(p, base).then(refresh)}>{t('mapas.borrar')}</button>
          ) : (
            <button disabled={!base} onClick={() => dl(p)}>
              {progress[p.id] !== undefined && progress[p.id] < 1 ? `${Math.round(progress[p.id] * 100)}%` : t('mapas.descargar')}
            </button>
          )}
        </Card>
      ))}
      <ErrorText msg={err} />
      <p className="hint">{PACKS_FILE.attribution}</p>
    </Screen>
  );
}
