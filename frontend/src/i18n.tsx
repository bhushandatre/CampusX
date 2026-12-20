import { createContext, useCallback, useContext, useEffect, useState, type ReactNode } from 'react'
import { hi } from './i18n.hi'

/**
 * English + Hindi UI. The English text itself is the key: t('Messages') returns 'संदेश' in Hindi and
 * 'Messages' in English, so screens stay readable in code and a missing translation falls back to English.
 * {name} placeholders are filled from vars: t('Hi {name}', { name }).
 * Text written by people (titles, chat) and server messages stay in the language they were written in.
 */
export type Lang = 'en' | 'hi'
const KEY = 'campusx.lang'

type Vars = Record<string, string | number>
type T = (text: string, vars?: Vars) => string

const LanguageContext = createContext<{ lang: Lang; setLang: (l: Lang) => void; t: T }>({
  lang: 'en',
  setLang: () => {},
  t: (s, v) => fill(s, v),
})

function fill(text: string, vars?: Vars) {
  return vars ? text.replace(/\{(\w+)\}/g, (m, k) => (k in vars ? String(vars[k]) : m)) : text
}

function initialLang(): Lang {
  const saved = localStorage.getItem(KEY)
  const lang: Lang = saved === 'hi' || saved === 'en' ? saved : navigator.language?.toLowerCase().startsWith('hi') ? 'hi' : 'en'
  document.documentElement.lang = lang   // read by timeAgo() during the very first render
  return lang
}

export function LanguageProvider({ children }: { children: ReactNode }) {
  const [lang, setLangState] = useState<Lang>(initialLang)
  useEffect(() => {
    document.documentElement.lang = lang
  }, [lang])
  const setLang = useCallback((l: Lang) => {
    localStorage.setItem(KEY, l)
    document.documentElement.lang = l
    setLangState(l)
  }, [])
  const t = useCallback<T>((text, vars) => fill(lang === 'hi' ? hi[text] ?? text : text, vars), [lang])
  return <LanguageContext.Provider value={{ lang, setLang, t }}>{children}</LanguageContext.Provider>
}

export function useT() {
  return useContext(LanguageContext).t
}

export function useLanguage() {
  return useContext(LanguageContext)
}

/** Two-button switch, used on the profile and sign-in screens. */
export function LanguageSwitch({ className = '' }: { className?: string }) {
  const { lang, setLang } = useLanguage()
  return (
    <div className={`inline-flex rounded-xl bg-line/60 p-1 text-sm font-semibold ${className}`} role="group" aria-label="Language">
      {(['en', 'hi'] as const).map((l) => (
        <button key={l} type="button" onClick={() => setLang(l)} aria-pressed={lang === l}
          className={`rounded-lg px-3 py-1 ${lang === l ? 'bg-card text-brand shadow-sm' : 'text-muted'}`}>
          {l === 'en' ? 'English' : 'हिंदी'}
        </button>
      ))}
    </div>
  )
}
