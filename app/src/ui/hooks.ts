import { liveQuery } from 'dexie';
import { useEffect, useState } from 'react';

/** Consulta reactiva a la base local: se actualiza sola cuando cambian los datos. */
export function useLive<T>(query: () => Promise<T>, deps: unknown[], initial: T): T {
  const [v, setV] = useState<T>(initial);
  useEffect(() => {
    const sub = liveQuery(query).subscribe({ next: setV, error: (e) => console.error(e) });
    return () => sub.unsubscribe();
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, deps);
  return v;
}

/** Re-render cada N segundos (para la marea "ahora"). */
export function useNow(seconds = 60): Date {
  const [now, setNow] = useState(() => new Date());
  useEffect(() => {
    const id = setInterval(() => setNow(new Date()), seconds * 1000);
    return () => clearInterval(id);
  }, [seconds]);
  return now;
}
