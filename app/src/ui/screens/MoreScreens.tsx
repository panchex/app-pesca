import { t } from '../../i18n';
import { Card, Notice, Screen } from '../components';
import { useNav, type Route } from '../nav';

const ITEMS: { name: Route['name']; key: string }[] = [
  { name: 'perfil', key: 'mas.perfil' },
  { name: 'equipo', key: 'mas.equipo' },
  { name: 'especies', key: 'mas.especies' },
  { name: 'mapas-offline', key: 'mas.mapas' },
  { name: 'ajustes', key: 'mas.ajustes' },
  { name: 'avisos', key: 'mas.avisos' },
  { name: 'atribuciones', key: 'mas.atribuciones' },
];

export function MoreScreen() {
  const nav = useNav();
  return (
    <Screen title={t('mas.titulo')} back={false}>
      <ul className="list">
        {ITEMS.map((i) => (
          <li key={i.name}>
            <button className="row" onClick={() => nav.go({ name: i.name } as Route)}>
              {t(i.key)}
            </button>
          </li>
        ))}
      </ul>
      <p className="hint">{t('mas.privacidad')}</p>
    </Screen>
  );
}

/** Pantalla de atribuciones (fuentes externas y licencias de datos). */
export function AttributionsScreen() {
  const items = ['open-meteo', 'uhslc', 'osm', 'sernapesca', 'utide', 'maplibre', 'suncalc'];
  return (
    <Screen title={t('atrib.titulo')}>
      {items.map((k) => (
        <Card key={k} title={t(`atrib.${k}.nombre`)}>
          <p>{t(`atrib.${k}.texto`)}</p>
        </Card>
      ))}
      <p className="hint">{t('atrib.licencia-codigo')}</p>
    </Screen>
  );
}

export function NoticesScreen() {
  return (
    <Screen title={t('avisos.titulo')}>
      <Notice k="no-rescate" />
      <Notice k="marea-prediccion" />
      <Notice k="norma-vigente" />
      <Notice k="viento-tendencia" />
      <p className="notice">{t('avisos.datos-ejemplo')}</p>
      <p className="notice">{t('avisos.privacidad')}</p>
    </Screen>
  );
}
