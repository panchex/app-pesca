-- Cuentas únicas para la app y la web (PROPUESTA, ver docs/server-cuentas.md §2).
-- Una cuenta puede tener varias identidades: correo+contraseña y/o Google.
create extension if not exists pgcrypto;

create table if not exists cuentas (
  id uuid primary key default gen_random_uuid(),
  correo text unique,                      -- en minúsculas
  correo_verificado boolean not null default false,
  nombre text,
  creada_en timestamptz not null default now(),
  borrada_en timestamptz
);

create table if not exists identidades (
  cuenta_id uuid not null references cuentas(id) on delete cascade,
  proveedor text not null check (proveedor in ('correo', 'google')),
  sujeto text not null,                    -- correo para 'correo'; sub de Google para 'google'
  clave_hash text,                         -- solo 'correo': scrypt$N$r$p$sal$hash
  creada_en timestamptz not null default now(),
  primary key (proveedor, sujeto)
);
create unique index if not exists identidades_cuenta_proveedor on identidades (cuenta_id, proveedor);

create table if not exists sesiones (
  id uuid primary key default gen_random_uuid(),
  cuenta_id uuid not null references cuentas(id) on delete cascade,
  acceso_hash text unique not null,
  acceso_expira_en timestamptz not null,
  refresco_hash text unique not null,
  expira_en timestamptz not null,
  dispositivo text,                        -- 'android' | 'web'
  creada_en timestamptz not null default now(),
  revocada_en timestamptz
);
create index if not exists sesiones_cuenta on sesiones (cuenta_id);

-- Códigos de un solo uso: verificar correo, restablecer contraseña y vincular Google.
create table if not exists verificaciones (
  id uuid primary key default gen_random_uuid(),
  cuenta_id uuid not null references cuentas(id) on delete cascade,
  motivo text not null check (motivo in ('verificar', 'restablecer', 'vincular')),
  codigo_hash text not null,
  intentos int not null default 0,
  expira_en timestamptz not null,
  usada_en timestamptz,
  creada_en timestamptz not null default now()
);
create index if not exists verificaciones_cuenta on verificaciones (cuenta_id, motivo);
