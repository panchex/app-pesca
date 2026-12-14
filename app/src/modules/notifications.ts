/**
 * Notificaciones locales programadas, sin servidor (RF-3.3, RF-8.2).
 * En el APK: @capacitor/local-notifications (sobreviven al cierre de la app).
 * En web: solo mientras la app está abierta (limitación conocida de una PWA).
 */
export interface LocalNotice {
  id: number;
  at: Date;
  title: string;
  body: string;
  extra?: Record<string, string>;
}

export interface Notifier {
  readonly kind: 'nativo' | 'web' | 'memoria';
  requestPermission(): Promise<boolean>;
  schedule(n: LocalNotice[]): Promise<void>;
  cancel(ids: number[]): Promise<void>;
}

/** Id numérico estable a partir de un texto (las notificaciones nativas piden enteros de 32 bits). */
export function noticeId(key: string): number {
  let h = 2166136261;
  for (let i = 0; i < key.length; i++) {
    h ^= key.charCodeAt(i);
    h = Math.imul(h, 16777619);
  }
  return (h >>> 1) || 1;
}

export class MemoryNotifier implements Notifier {
  readonly kind = 'memoria' as const;
  scheduled = new Map<number, LocalNotice>();
  async requestPermission() {
    return true;
  }
  async schedule(n: LocalNotice[]) {
    for (const x of n) this.scheduled.set(x.id, x);
  }
  async cancel(ids: number[]) {
    for (const id of ids) this.scheduled.delete(id);
  }
}

class WebNotifier implements Notifier {
  readonly kind = 'web' as const;
  private timers = new Map<number, ReturnType<typeof setTimeout>>();
  async requestPermission() {
    if (!('Notification' in globalThis)) return false;
    return (await Notification.requestPermission()) === 'granted';
  }
  async schedule(n: LocalNotice[]) {
    for (const x of n) {
      const ms = x.at.getTime() - Date.now();
      if (ms < 0 || ms > 2 ** 31 - 1) continue;
      this.timers.set(x.id, setTimeout(() => new Notification(x.title, { body: x.body }), ms));
    }
  }
  async cancel(ids: number[]) {
    for (const id of ids) {
      clearTimeout(this.timers.get(id));
      this.timers.delete(id);
    }
  }
}

class CapacitorNotifier implements Notifier {
  readonly kind = 'nativo' as const;
  async requestPermission() {
    const { LocalNotifications } = await import('@capacitor/local-notifications');
    const r = await LocalNotifications.requestPermissions();
    return r.display === 'granted';
  }
  async schedule(n: LocalNotice[]) {
    const { LocalNotifications } = await import('@capacitor/local-notifications');
    const future = n.filter((x) => x.at.getTime() > Date.now());
    if (future.length === 0) return;
    await LocalNotifications.schedule({
      notifications: future.map((x) => ({ id: x.id, title: x.title, body: x.body, schedule: { at: x.at, allowWhileIdle: true }, extra: x.extra })),
    });
  }
  async cancel(ids: number[]) {
    if (ids.length === 0) return;
    const { LocalNotifications } = await import('@capacitor/local-notifications');
    await LocalNotifications.cancel({ notifications: ids.map((id) => ({ id })) });
  }
}

let notifier: Notifier | null = null;
export async function getNotifier(): Promise<Notifier> {
  if (notifier) return notifier;
  const { Capacitor } = await import('@capacitor/core');
  notifier = Capacitor.isNativePlatform() ? new CapacitorNotifier() : new WebNotifier();
  return notifier;
}
export function setNotifier(n: Notifier): void {
  notifier = n;
}
