import { useT } from '../i18n'
import type { ButtonHTMLAttributes, InputHTMLAttributes, ReactNode, TextareaHTMLAttributes } from 'react'
import type { ListingStatus, ListingType, LostFoundKind } from '../types'
import { initials } from '../format'

type Variant = 'primary' | 'accent' | 'outline' | 'ghost' | 'danger'

const variants: Record<Variant, string> = {
  primary: 'bg-brand text-white hover:bg-brand/90',
  accent: 'bg-accent text-ink hover:bg-accent/90',
  outline: 'border border-line bg-card text-ink hover:bg-paper',
  ghost: 'text-brand hover:bg-brand-soft',
  danger: 'border border-lost/30 bg-card text-lost hover:bg-lost-soft',
}

export function Button({ variant = 'primary', loading, className = '', children, disabled, ...rest }:
  ButtonHTMLAttributes<HTMLButtonElement> & { variant?: Variant; loading?: boolean }) {
  return (
    <button
      {...rest}
      disabled={disabled || loading}
      className={`inline-flex h-11 items-center justify-center gap-2 rounded-xl px-4 text-[15px] font-semibold transition
        disabled:cursor-not-allowed disabled:opacity-55 ${variants[variant]} ${className}`}
    >
      {loading && <Spinner small />}
      {children}
    </button>
  )
}

export function Field({ label, error, hint, children }: { label: string; error?: string; hint?: string; children: ReactNode }) {
  return (
    <label className="block">
      <span className="mb-1.5 block text-sm font-medium text-ink">{label}</span>
      {children}
      {error ? <span className="mt-1 block text-sm text-lost">{error}</span>
        : hint ? <span className="mt-1 block text-xs text-muted">{hint}</span> : null}
    </label>
  )
}

const inputClass = 'w-full rounded-xl border border-line bg-card px-3.5 text-[15px] outline-none transition placeholder:text-muted/70 focus:border-brand focus:ring-2 focus:ring-brand/15'

export function Input(props: InputHTMLAttributes<HTMLInputElement>) {
  return <input {...props} className={`${inputClass} h-11 ${props.className ?? ''}`} />
}

export function TextArea(props: TextareaHTMLAttributes<HTMLTextAreaElement>) {
  return <textarea {...props} className={`${inputClass} py-2.5 ${props.className ?? ''}`} />
}

export function Spinner({ small }: { small?: boolean }) {
  return (
    <span
      className={`inline-block animate-spin rounded-full border-2 border-current border-t-transparent ${small ? 'h-4 w-4' : 'h-6 w-6 text-brand'}`}
      aria-label="Loading"
    />
  )
}

export function PageSpinner() {
  return <div className="flex justify-center py-16"><Spinner /></div>
}

export function EmptyState({ title, text, action }: { title: string; text?: string; action?: ReactNode }) {
  return (
    <div className="mx-auto max-w-xs py-14 text-center">
      <div className="mx-auto mb-4 flex h-14 w-14 items-center justify-center rounded-2xl bg-brand-soft text-2xl">✦</div>
      <p className="font-semibold">{title}</p>
      {text && <p className="mt-1 text-sm text-muted">{text}</p>}
      {action && <div className="mt-5">{action}</div>}
    </div>
  )
}

export function ErrorBox({ error }: { error: unknown }) {
  if (!error) return null
  const message = error instanceof Error ? error.message : 'Something went wrong'
  return <div className="rounded-xl border border-lost/25 bg-lost-soft px-3.5 py-2.5 text-sm text-lost">{message}</div>
}

export function Avatar({ name, size = 40 }: { name: string | null | undefined; size?: number }) {
  return (
    <span
      className="inline-flex shrink-0 items-center justify-center rounded-full bg-brand-soft font-semibold text-brand"
      style={{ width: size, height: size, fontSize: size * 0.38 }}
    >
      {initials(name)}
    </span>
  )
}

export function TypeBadge({ type, kind }: { type: ListingType; kind?: LostFoundKind | null }) {
  const t = useT()
  if (type === 'SALE') return <span className="rounded-full bg-accent-soft px-2 py-0.5 text-xs font-semibold text-[#8a5a00]">{t('For sale')}</span>
  if (kind === 'LOST') return <span className="rounded-full bg-lost-soft px-2 py-0.5 text-xs font-semibold text-lost">{t('Lost')}</span>
  if (kind === 'FOUND') return <span className="rounded-full bg-ok-soft px-2 py-0.5 text-xs font-semibold text-ok">{t('Found')}</span>
  return <span className="rounded-full bg-lost-soft px-2 py-0.5 text-xs font-semibold text-lost">{t('Lost & found')}</span>
}

const statusStyle: Record<ListingStatus, [string, string]> = {
  OPEN: ['Available', 'bg-ok-soft text-ok'],
  RESERVED: ['Reserved', 'bg-accent-soft text-[#8a5a00]'],
  CLAIMED: ['Claimed', 'bg-brand-soft text-brand'],
  CLOSED: ['Closed', 'bg-line text-muted'],
}

export function StatusBadge({ status }: { status: ListingStatus }) {
  const t = useT()
  const [label, cls] = statusStyle[status]
  return <span className={`rounded-full px-2 py-0.5 text-xs font-semibold ${cls}`}>{t(label)}</span>
}
