import { fireEvent, render, screen, waitFor } from '@testing-library/react';
import { beforeEach, describe, expect, it, vi } from 'vitest';
import { freshDb } from '../test/db';
import { MemoryNotifier, setNotifier } from '../modules/notifications';

// MapLibre necesita WebGL: en pruebas se reemplaza por un doble mínimo.
vi.mock('maplibre-gl', () => {
  class Map {
    addControl() {}
    on() {}
    remove() {}
    fitBounds() {}
  }
  class Marker {
    setLngLat() { return this; }
    addTo() { return this; }
    remove() {}
  }
  class LngLatBounds { extend() {} }
  class NavigationControl {}
  return { default: { Map, Marker, LngLatBounds, NavigationControl, addProtocol: () => {} } };
});

import { App } from './App';

beforeEach(() => {
  freshDb();
  setNotifier(new MemoryNotifier());
  vi.stubGlobal('fetch', vi.fn(async () => { throw new Error('sin red en pruebas'); }));
  document.documentElement.dataset.theme = '';
});

describe('interfaz', () => {
  it('arranca en modo oscuro y muestra la barra de navegación', async () => {
    render(<App />);
    await waitFor(() => expect(document.documentElement.dataset.theme).toBe('dark'));
    expect(screen.getByRole('navigation')).toBeInTheDocument();
    expect(screen.getByText('Mapa', { selector: 'h1' })).toBeInTheDocument();
  });

  it('crea un spot de mar y muestra marea sintética con su aviso', async () => {
    render(<App />);
    fireEvent.click(screen.getByText('Spots', { selector: 'small' }));
    fireEvent.click(await screen.findByText('Nuevo spot'));
    fireEvent.change(screen.getByLabelText('Nombre'), { target: { value: 'Muelle prueba' } });
    fireEvent.change(screen.getByLabelText('Latitud'), { target: { value: '-41,48' } });
    fireEvent.change(screen.getByLabelText('Longitud'), { target: { value: '-72.95' } });
    fireEvent.click(screen.getByText('Guardar'));
    expect(await screen.findByText('Muelle prueba', { selector: 'h1' })).toBeInTheDocument();
    expect(await screen.findByText(/SINTÉTICO, NO REAL/)).toBeInTheDocument();
    expect(screen.getByText('Rango del ciclo')).toBeInTheDocument();
    expect(screen.getByText('Velocidad de cambio')).toBeInTheDocument();
    expect(screen.getAllByText(/no es un servicio de rescate/).length).toBeGreaterThan(0);
    expect(screen.getAllByText(/EJEMPLO, NO REAL/).length).toBeGreaterThan(0); // normativa de ejemplo
    expect(await screen.findByText(/Sin conexión y sin datos guardados/)).toBeInTheDocument();
  });

  it('valida el formulario de spot', async () => {
    render(<App />);
    fireEvent.click(screen.getByText('Spots', { selector: 'small' }));
    fireEvent.click(await screen.findByText('Nuevo spot'));
    fireEvent.click(screen.getByText('Guardar'));
    expect(await screen.findByText('Ponle un nombre al spot.')).toBeInTheDocument();
  });

  it('el interruptor cambia a modo claro y lo recuerda', async () => {
    render(<App />);
    fireEvent.click(screen.getByText('Más', { selector: 'small' }));
    fireEvent.click(await screen.findByText('Ajustes y respaldo'));
    const sw = await screen.findByRole('switch');
    await waitFor(() => expect(sw).toBeChecked());
    fireEvent.click(sw);
    await waitFor(() => expect(document.documentElement.dataset.theme).toBe('light'));
  });

  it('pantalla de atribuciones con las cuatro fuentes', async () => {
    render(<App />);
    fireEvent.click(screen.getByText('Más', { selector: 'small' }));
    fireEvent.click(await screen.findByText('Atribuciones y fuentes'));
    for (const n of ['Open-Meteo', 'UHSLC', 'OpenStreetMap', 'Sernapesca']) expect(screen.getByText(n)).toBeInTheDocument();
  });
});
