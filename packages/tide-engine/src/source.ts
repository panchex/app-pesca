/**
 * Interfaz común de toda fuente de marea (armónicas propias, Stormglass, WorldTides...).
 * La interfaz de usuario solo conoce esta interfaz.
 */
export type ExtremeType = 'high' | 'low';

export interface TideExtreme {
  time: Date;
  /** altura en metros, en el datum de la fuente */
  height: number;
  type: ExtremeType;
}

export interface TideSourceInfo {
  id: string;
  name: string;
  /** texto de atribución a mostrar */
  attribution: string;
  /** real | sintetico | ejemplo */
  status: 'real' | 'sintetico' | 'ejemplo' | 'externo';
  /** Descripción del cero de alturas. */
  datumLabel: string;
}

export interface TideSource {
  readonly info: TideSourceInfo;
  heightAt(t: Date): Promise<number>;
  extremes(from: Date, to: Date): Promise<TideExtreme[]>;
}
