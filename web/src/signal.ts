// Estado observable mínimo (sin dependencias) y su hook para Preact.
import { useEffect, useState } from 'preact/hooks';

export interface Signal<T> {
  get(): T;
  set(v: T): void;
  subscribe(fn: (v: T) => void): () => void;
}

export function signal<T>(inicial: T): Signal<T> {
  let v = inicial;
  const subs = new Set<(v: T) => void>();
  return {
    get: () => v,
    set(n) {
      v = n;
      subs.forEach((f) => f(v));
    },
    subscribe(fn) {
      subs.add(fn);
      return () => subs.delete(fn);
    },
  };
}

export function useSignal<T>(s: Signal<T>): T {
  const [v, setV] = useState(s.get());
  useEffect(() => s.subscribe(setV), [s]);
  return v;
}
