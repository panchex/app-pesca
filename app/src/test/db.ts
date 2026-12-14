import { PescaDB, setDb } from '../db/db';

/** Base nueva y vacía para cada prueba. */
export function freshDb(): PescaDB {
  const d = new PescaDB(`test-${crypto.randomUUID()}`);
  setDb(d);
  return d;
}
