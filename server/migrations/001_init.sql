-- Fase 2, primera migración (esqueleto, no probada).
-- El punto real de un spot NO se guarda aquí: solo una zona aproximada si el usuario la publica.
CREATE EXTENSION IF NOT EXISTS postgis;

CREATE TABLE usuarios (
  id          uuid PRIMARY KEY,
  correo      text UNIQUE NOT NULL,
  creado_en   timestamptz NOT NULL DEFAULT now()
);

-- Respaldo en la nube: el mismo JSON de BackupData que exporta la app, cifrado o no según se decida.
CREATE TABLE respaldos (
  id          uuid PRIMARY KEY,
  usuario_id  uuid NOT NULL REFERENCES usuarios(id) ON DELETE CASCADE,
  formato     int  NOT NULL,
  datos       jsonb NOT NULL,
  creado_en   timestamptz NOT NULL DEFAULT now()
);

CREATE TABLE fotos (
  id          uuid PRIMARY KEY,
  usuario_id  uuid NOT NULL REFERENCES usuarios(id) ON DELETE CASCADE,
  archivo     text NOT NULL,          -- JPEG sin EXIF
  bytes       bigint NOT NULL,
  creado_en   timestamptz NOT NULL DEFAULT now()
);

-- Publicaciones voluntarias: solo zona aproximada (por ejemplo, celda de varios km), nunca el punto.
CREATE TABLE publicaciones (
  id          uuid PRIMARY KEY,
  usuario_id  uuid NOT NULL REFERENCES usuarios(id) ON DELETE CASCADE,
  zona        geometry(Polygon, 4326) NOT NULL,
  especie_id  text,
  creado_en   timestamptz NOT NULL DEFAULT now()
);
CREATE INDEX publicaciones_zona_idx ON publicaciones USING gist (zona);
