import { createContext, useContext } from 'react';

export type Route =
  | { name: 'mapa' }
  | { name: 'spots' }
  | { name: 'spot'; id: string }
  | { name: 'spot-form'; id?: string; lat?: number; lon?: number }
  | { name: 'capturas' }
  | { name: 'captura-form'; spotId?: string }
  | { name: 'captura'; id: string }
  | { name: 'viajes' }
  | { name: 'viaje-form'; id?: string; spotId?: string }
  | { name: 'mas' }
  | { name: 'perfil' }
  | { name: 'equipo' }
  | { name: 'especies' }
  | { name: 'mapas-offline' }
  | { name: 'ajustes' }
  | { name: 'atribuciones' }
  | { name: 'avisos' }
  | { name: 'alerta-form'; spotId: string };

export interface Nav {
  route: Route;
  go: (r: Route) => void;
  back: () => void;
}

export const NavContext = createContext<Nav>({ route: { name: 'mapa' }, go: () => {}, back: () => {} });
export const useNav = () => useContext(NavContext);
