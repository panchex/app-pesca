-- Cuentas con Google, roles, solicitudes de ficha de especie y capturas subidas con foto.
-- No reemplaza a 001 (usuarios, fotos, publicaciones), que nunca se usaron: son tablas aparte.
-- Las capturas NO llevan coordenadas: el punto real de un spot nunca sale del teléfono.

CREATE TABLE cuentas (
  id          uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  google_sub  text UNIQUE NOT NULL,
  email       text,
  nombre      text,
  rol         text NOT NULL DEFAULT 'user' CHECK (rol IN ('admin', 'mod', 'user')),
  creada_en   timestamptz NOT NULL DEFAULT now(),
  ultimo_ingreso timestamptz NOT NULL DEFAULT now()
);

-- Se guarda solo el hash del token de sesión (sha256 de 32 bytes aleatorios).
CREATE TABLE sesiones (
  token_hash  text PRIMARY KEY,
  cuenta_id   uuid NOT NULL REFERENCES cuentas(id) ON DELETE CASCADE,
  dispositivo text,
  creada_en   timestamptz NOT NULL DEFAULT now(),
  expira_en   timestamptz NOT NULL
);
CREATE INDEX sesiones_cuenta_idx ON sesiones (cuenta_id);

CREATE TABLE solicitudes_ficha (
  id          uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  cuenta_id   uuid NOT NULL REFERENCES cuentas(id) ON DELETE CASCADE,
  especie     text NOT NULL,
  nota        text,
  estado      text NOT NULL DEFAULT 'pendiente' CHECK (estado IN ('pendiente', 'hecha', 'descartada')),
  creada_en   timestamptz NOT NULL DEFAULT now(),
  resuelta_en timestamptz,
  resuelta_por uuid REFERENCES cuentas(id) ON DELETE SET NULL
);
CREATE INDEX solicitudes_ficha_estado_idx ON solicitudes_ficha (estado, creada_en);

-- La foto vive en disco privado (FOTOS_DIR), nunca en la carpeta pública de archivos.
CREATE TABLE capturas_subidas (
  id          uuid PRIMARY KEY,           -- lo genera la app: reintentos idempotentes
  cuenta_id   uuid NOT NULL REFERENCES cuentas(id) ON DELETE CASCADE,
  especie     text,
  largo_cm    numeric(6,1),
  peso_g      integer,
  fecha       timestamptz NOT NULL,
  nota        text,
  foto_bytes  integer,
  foto_sha256 text,
  creada_en   timestamptz NOT NULL DEFAULT now()
);
CREATE INDEX capturas_subidas_cuenta_idx ON capturas_subidas (cuenta_id, creada_en DESC);
