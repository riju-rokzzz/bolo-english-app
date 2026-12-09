import { createContext, useContext, useEffect } from 'react'
import type { ReactNode } from 'react'
import type { Tutor } from './types'

export const cap = (t: string) => t.charAt(0).toUpperCase() + t.slice(1)

/** hi / mid / lo colour class for a 1-10 grade. */
export const gradeClass = (v: number | null | undefined) => (v == null || isNaN(v) ? '' : v >= 8 ? 'hi' : v >= 5 ? 'mid' : 'lo')

/** The tutor's drawn portrait. Every value comes from the app's own catalog. */
export function avatarSvg(t: Tutor): string {
  const hairBack: Record<Tutor['style'], string> = {
    long: `<path d="M18 40c0-16 8-26 22-26s22 10 22 26v18H18z" fill="${t.hair}"/>`,
    bob: `<path d="M19 42c0-15 8-25 21-25s21 10 21 25v10H19z" fill="${t.hair}"/>`,
    curly: `<g fill="${t.hair}"><circle cx="22" cy="34" r="9"/><circle cx="30" cy="22" r="9"/><circle cx="40" cy="17" r="9"/><circle cx="50" cy="22" r="9"/><circle cx="58" cy="34" r="9"/><circle cx="20" cy="46" r="8"/><circle cx="60" cy="46" r="8"/></g>`,
    short: '',
    turban: '',
  }
  const hairFront: Record<Tutor['style'], string> = {
    long: `<path d="M20 38c2-14 9-20 20-20s18 6 20 20c-4-6-9-9-20-9s-16 3-20 9z" fill="${t.hair}"/>`,
    bob: `<path d="M20 38c1-13 9-19 20-19s19 6 20 19c-5-7-10-9-20-9s-15 2-20 9z" fill="${t.hair}"/>`,
    curly: '',
    short: `<path d="M21 37c1-12 8-19 19-19s18 7 19 19c-4-6-9-8-19-8s-15 2-19 8z" fill="${t.hair}"/>`,
    turban: `<path d="M17 38c0-14 9-24 23-24s23 10 23 24c-6-7-13-9-23-9s-17 2-23 9z" fill="#e11d48"/><path d="M28 18l12-4 12 4-12 6z" fill="#be123c"/>`,
  }
  const extra: Record<Tutor['extra'], string> = {
    bindi: `<circle cx="40" cy="31" r="1.8" fill="#dc2626"/>`,
    glasses: `<g fill="none" stroke="#111827" stroke-width="2"><circle cx="32" cy="40" r="6"/><circle cx="48" cy="40" r="6"/><path d="M38 40h4"/></g>`,
    earrings: `<circle cx="22" cy="48" r="2.2" fill="#f59e0b"/><circle cx="58" cy="48" r="2.2" fill="#f59e0b"/>`,
    beard: `<path d="M24 46c2 10 8 15 16 15s14-5 16-15c-3 5-8 7-16 7s-13-2-16-7z" fill="${t.hair}"/>`,
  }
  const mouth =
    t.extra === 'beard'
      ? `<path d="M34 51c3 2 9 2 12 0" stroke="#7f1d1d" stroke-width="2" stroke-linecap="round" fill="none"/>`
      : `<path d="M33 50c3 4 11 4 14 0" stroke="#7f1d1d" stroke-width="2.2" stroke-linecap="round" fill="none"/>`
  return `<svg viewBox="0 0 80 80" xmlns="http://www.w3.org/2000/svg" aria-hidden="true"><circle cx="40" cy="40" r="40" fill="${t.bg}"/>
    <path d="M14 80c2-14 12-20 26-20s24 6 26 20z" fill="${t.gender === 'f' ? '#7c3aed' : '#0f766e'}"/>
    ${hairBack[t.style]}<rect x="34" y="52" width="12" height="10" rx="4" fill="${t.skin}"/>
    <ellipse cx="40" cy="40" rx="18" ry="21" fill="${t.skin}"/>${hairFront[t.style]}
    <circle cx="33" cy="40" r="2.2" fill="#111827"/><circle cx="47" cy="40" r="2.2" fill="#111827"/>
    <path d="M29 35c2-2 5-2 7 0M44 35c2-2 5-2 7 0" stroke="${t.hair}" stroke-width="1.8" stroke-linecap="round" fill="none"/>
    <circle cx="29" cy="46" r="3" fill="#f87171" opacity=".35"/><circle cx="51" cy="46" r="3" fill="#f87171" opacity=".35"/>
    ${mouth}${extra[t.extra] ?? ''}</svg>`
}

export function Avatar({ tutor, className }: { tutor: Tutor; className?: string }) {
  return <span className={className} title={tutor.name} dangerouslySetInnerHTML={{ __html: avatarSvg(tutor) }} />
}

/** Speaks a piece of text in the tutor's voice, or in the voice of the tutor with the given id; provided by the tutor screen. */
export const SpeakContext = createContext<(text: string, slow?: boolean, as?: string) => void>(() => {})

/** The "🔊 hear it" link next to a correction or a word. */
export function Say({ text, slow = true, label = '🔊 hear it', as }: { text: string; slow?: boolean; label?: string; as?: string }) {
  const speak = useContext(SpeakContext)
  return (
    <button type="button" className="say" onClick={() => speak(text, slow, as)}>
      {label}
    </button>
  )
}

export function Modal({ children, onClose, label }: { children: ReactNode; onClose?: () => void; label: string }) {
  useEffect(() => {
    const onKey = (e: KeyboardEvent) => {
      if (e.key === 'Escape') onClose?.()
    }
    document.addEventListener('keydown', onKey)
    return () => document.removeEventListener('keydown', onKey)
  }, [onClose])
  return (
    <div className="backdrop" onMouseDown={(e) => e.target === e.currentTarget && onClose?.()}>
      <div className="modal" role="dialog" aria-modal="true" aria-label={label}>
        {children}
      </div>
    </div>
  )
}

export function Bar({ label, value }: { label: string; value: number | null | undefined }) {
  const shown = value == null || isNaN(value) ? null : value
  return (
    <div className="bar">
      <span>{label}</span>
      <div className="track">
        <div className={`fill ${gradeClass(shown)}`} style={{ width: shown ? `${shown * 10}%` : '0%' }} />
      </div>
      <span className="n">{shown ?? '–'}</span>
    </div>
  )
}
