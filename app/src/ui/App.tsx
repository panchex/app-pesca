import { useCallback, useEffect, useState } from 'react';
import { getSetting } from '../db/db';
import { t } from '../i18n';
import { NavContext, type Route } from './nav';
import { MapScreen } from './screens/MapScreen';
import { SpotsScreen, SpotFormScreen } from './screens/SpotsScreens';
import { SpotDetailScreen } from './screens/SpotDetailScreen';
import { CatchesScreen, CatchFormScreen, CatchDetailScreen } from './screens/CatchScreens';
import { TripsScreen, TripFormScreen } from './screens/TripScreens';
import { MoreScreen, AttributionsScreen, NoticesScreen } from './screens/MoreScreens';
import { ProfileScreen } from './screens/ProfileScreen';
import { GearScreen, SpeciesScreen } from './screens/GearScreens';
import { SettingsScreen } from './screens/SettingsScreen';
import { OfflineMapsScreen } from './screens/OfflineMapsScreen';
import { AlertFormScreen } from './screens/AlertFormScreen';
import { CONFIG } from '../config/appConfig';

export type Theme = 'dark' | 'light';
export function applyTheme(theme: Theme): void {
  if (typeof document !== 'undefined') document.documentElement.dataset.theme = theme;
}

const TABS: { name: Route['name']; key: string; icon: string }[] = [
  { name: 'mapa', key: 'nav.mapa', icon: '🗺' },
  { name: 'spots', key: 'nav.spots', icon: '📍' },
  { name: 'capturas', key: 'nav.capturas', icon: '🐟' },
  { name: 'viajes', key: 'nav.viajes', icon: '🚗' },
  { name: 'mas', key: 'nav.mas', icon: '☰' },
];

function render(r: Route) {
  switch (r.name) {
    case 'mapa': return <MapScreen />;
    case 'spots': return <SpotsScreen />;
    case 'spot': return <SpotDetailScreen id={r.id} />;
    case 'spot-form': return <SpotFormScreen id={r.id} lat={r.lat} lon={r.lon} />;
    case 'capturas': return <CatchesScreen />;
    case 'captura-form': return <CatchFormScreen spotId={r.spotId} />;
    case 'captura': return <CatchDetailScreen id={r.id} />;
    case 'viajes': return <TripsScreen />;
    case 'viaje-form': return <TripFormScreen id={r.id} spotId={r.spotId} />;
    case 'mas': return <MoreScreen />;
    case 'perfil': return <ProfileScreen />;
    case 'equipo': return <GearScreen />;
    case 'especies': return <SpeciesScreen />;
    case 'mapas-offline': return <OfflineMapsScreen />;
    case 'ajustes': return <SettingsScreen />;
    case 'atribuciones': return <AttributionsScreen />;
    case 'avisos': return <NoticesScreen />;
    case 'alerta-form': return <AlertFormScreen spotId={r.spotId} />;
  }
}

export function App() {
  const [stack, setStack] = useState<Route[]>([{ name: 'mapa' }]);
  const route = stack[stack.length - 1];
  const go = useCallback((r: Route) => setStack((s) => (TABS.some((x) => x.name === r.name) ? [r] : [...s, r])), []);
  const back = useCallback(() => setStack((s) => (s.length > 1 ? s.slice(0, -1) : s)), []);

  useEffect(() => {
    let alive = true;
    getSetting<Theme>('theme', CONFIG.ui.defaultTheme as Theme)
      .then((th) => alive && applyTheme(th))
      .catch(() => alive && applyTheme('dark'));
    return () => {
      alive = false;
    };
  }, []);

  return (
    <NavContext.Provider value={{ route, go, back }}>
      <main className="app">{render(route)}</main>
      <nav className="tabbar" aria-label={t('nav.titulo')}>
        {TABS.map((tab) => (
          <button key={tab.name} className={stack[0].name === tab.name ? 'active' : ''} onClick={() => go({ name: tab.name } as Route)}>
            <span aria-hidden>{tab.icon}</span>
            <small>{t(tab.key)}</small>
          </button>
        ))}
      </nav>
    </NavContext.Provider>
  );
}
