import pg from 'pg';

// La conexión sale de DATABASE_URL (variable de entorno, nunca del repo).
export const pool = new pg.Pool({
  connectionString: process.env.DATABASE_URL,
  max: 10,
  connectionTimeoutMillis: 3000,
});
