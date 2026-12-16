-- Caché del proxy de clima (Open-Meteo): una fila por celda/rango/fuente.
create table if not exists clima_cache (
  clave text primary key,
  cuerpo jsonb not null,
  obtenido_en timestamptz not null default now()
);
create index if not exists clima_cache_obtenido_en on clima_cache (obtenido_en);
