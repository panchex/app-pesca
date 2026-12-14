# Fase 2: esqueleto opcional (no probado)

Node + Fastify + PostgreSQL/PostGIS. Solo estructura de partida: un endpoint de salud y la primera migración. No se instaló ni se ejecutó en el entorno de desarrollo, y no hay nada desplegado.

```bash
cp ../.env.example ../.env   # completa POSTGRES_PASSWORD, DATABASE_URL y SESSION_SECRET
docker compose -f docker-compose.dev.yml --env-file ../.env up -d
npm install
psql "$DATABASE_URL" -f migrations/001_init.sql
npm start   # GET http://localhost:8080/salud
```

Reglas que la Fase 2 debe respetar: el punto real de un spot nunca sube al servidor (solo una zona aproximada si el usuario publica algo), las fotos suben sin EXIF, todo es privado por defecto. Secretos solo en `.env`, fuera de git.
