import type { ReactNode } from 'react';
import { t } from '../i18n';
import { useNav } from './nav';

export function Screen({ title, children, back = true, actions }: { title: string; children: ReactNode; back?: boolean; actions?: ReactNode }) {
  const nav = useNav();
  return (
    <section className="screen">
      <header className="topbar">
        {back && (
          <button className="icon" aria-label={t('comun.volver')} onClick={nav.back}>
            ←
          </button>
        )}
        <h1>{title}</h1>
        <div className="actions">{actions}</div>
      </header>
      <div className="content">{children}</div>
    </section>
  );
}

/** Banda visible cuando el dato no es real (sintético o de ejemplo). */
export function NotRealBanner({ label }: { label: string }) {
  return (
    <div className="banner warn" role="note">
      {label}
    </div>
  );
}

export function Notice({ k }: { k: 'no-rescate' | 'marea-prediccion' | 'norma-vigente' | 'viento-tendencia' }) {
  return <p className="notice">{t(`avisos.${k}`)}</p>;
}

export function Field({ label, children }: { label: string; children: ReactNode }) {
  return (
    <label className="field">
      <span>{label}</span>
      {children}
    </label>
  );
}

export function Card({ title, children, muted }: { title?: string; children: ReactNode; muted?: boolean }) {
  return (
    <div className={`card${muted ? ' muted' : ''}`}>
      {title && <h2>{title}</h2>}
      {children}
    </div>
  );
}

export function Empty({ text }: { text: string }) {
  return <p className="empty">{text}</p>;
}

export function ErrorText({ msg }: { msg: string | null }) {
  return msg ? <p className="error">{msg.includes('.') && !msg.includes(' ') ? t(msg) : msg}</p> : null;
}
