import { createContext, useContext, useEffect, useState } from 'react'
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

const ICONS = {
  mic: '<rect x="9" y="2.5" width="6" height="11.5" rx="3"/><path d="M5 11a7 7 0 0 0 14 0M12 18v3.5"/>',
  history: '<circle cx="12" cy="12" r="9"/><path d="M12 7v5l3.2 2"/>',
  settings:
    '<circle cx="12" cy="12" r="8.6" stroke-width="2.6" stroke-dasharray="3.38 3.38"/><circle cx="12" cy="12" r="6.4"/><circle cx="12" cy="12" r="2.4"/>',
  sliders:
    '<path d="M4 6h9M19 6h1M4 12h3M13 12h7M4 18h10"/><circle cx="16" cy="6" r="2.4"/><circle cx="10" cy="12" r="2.4"/><circle cx="17" cy="18" r="2.4"/>',
  send: '<path d="M21 3 10.5 13.5M21 3l-6.5 18-4-7.5L3 9.5z"/>',
  sun: '<circle cx="12" cy="12" r="4"/><path d="M12 2v2.5M12 19.5V22M2 12h2.5M19.5 12H22M4.9 4.9l1.8 1.8M17.3 17.3l1.8 1.8M4.9 19.1l1.8-1.8M17.3 6.7l1.8-1.8"/>',
  moon: '<path d="M20.5 14.2A8.5 8.5 0 0 1 9.8 3.5a8.5 8.5 0 1 0 10.7 10.7z"/>',
  compass: '<circle cx="12" cy="12" r="9"/><path d="m15.6 8.4-2.1 5.1-5.1 2.1 2.1-5.1z"/>',
  flag: '<path d="M5 21.5V4M5 4.5h12.5l-2.4 4 2.4 4H5"/>',
  play: '<path d="M7.5 4.5v15l12-7.5z"/>',
  refresh: '<path d="M20 11a8 8 0 0 0-14.3-4.5L4 8.5M4 4v4.5h4.5M4 13a8 8 0 0 0 14.3 4.5l1.7-2M20 20v-4.5h-4.5"/>',
  skip: '<path d="M5 5v14l10-7zM19 5v14"/>',
  ear: '<path d="M7 9a5 5 0 0 1 10 0c0 3-2.5 3.6-3.2 5.6-.6 1.8-1 3.9-3.3 3.9A2.5 2.5 0 0 1 8 16M10 9.5a2 2 0 0 1 4 0"/>',
  chat: '<path d="M4 5h16v11H11l-5 4v-4H4z"/>',
  chart: '<path d="M4 20V10M10 20V4M16 20v-7M21 20H3"/>',
  star: '<path d="m12 3.5 2.6 5.3 5.9.9-4.3 4.1 1 5.8L12 16.9l-5.2 2.7 1-5.8-4.3-4.1 5.9-.9z" fill="currentColor"/>',
} as const

export type IconName = keyof typeof ICONS

/** A line icon drawn in the current text colour. Decorative: the control it sits in carries the label. */
export function Icon({ name, size = 18 }: { name: IconName; size?: number }) {
  return (
    <svg
      className="icon"
      width={size}
      height={size}
      viewBox="0 0 24 24"
      fill="none"
      stroke="currentColor"
      strokeWidth="2"
      strokeLinecap="round"
      strokeLinejoin="round"
      aria-hidden="true"
      dangerouslySetInnerHTML={{ __html: ICONS[name] }}
    />
  )
}

export type Theme = 'light' | 'dark'

const THEME_KEY = 'boloEnglishTheme'
const THEME_COLOURS: Record<Theme, string> = { light: '#ffffff', dark: '#101b20' }

/** The theme the learner chose on this device, or the one the device itself prefers. */
export function initialTheme(): Theme {
  let saved: string | null = null
  try {
    saved = localStorage.getItem(THEME_KEY)
  } catch {
    // private mode: follow the device
  }
  if (saved === 'light' || saved === 'dark') return saved
  return window.matchMedia?.('(prefers-color-scheme: dark)').matches ? 'dark' : 'light'
}

export function applyTheme(theme: Theme) {
  document.documentElement.dataset.theme = theme
  document.querySelector('meta[name="theme-color"]')?.setAttribute('content', THEME_COLOURS[theme])
}

/** The current theme and a switch for it; the choice is remembered on this device. */
export function useTheme(): [Theme, () => void] {
  const [theme, setTheme] = useState<Theme>(() => (document.documentElement.dataset.theme === 'dark' ? 'dark' : 'light'))
  const toggle = () => {
    const next: Theme = theme === 'dark' ? 'light' : 'dark'
    applyTheme(next)
    try {
      localStorage.setItem(THEME_KEY, next)
    } catch {
      // private mode: the choice lasts until the page is closed
    }
    setTheme(next)
  }
  return [theme, toggle]
}
