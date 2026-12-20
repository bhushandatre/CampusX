import { useState, type FormEvent } from 'react'
import { Link, Navigate, useLocation, useNavigate } from 'react-router'
import { CheckInbox } from './AccountPages'
import { api, ApiRequestError } from '../api'
import { useAuth } from '../auth'
import { Button, ErrorBox, Field, Input } from '../components/ui'
import { LifebuoyIcon, TagIcon } from '../components/icons'
import { LanguageSwitch, useT } from '../i18n'

export function AuthPage({ mode }: { mode: 'login' | 'register' }) {
  const t = useT()
  const { user, login } = useAuth()
  const navigate = useNavigate()
  const location = useLocation()
  const [name, setName] = useState('')
  const [email, setEmail] = useState('')
  const [password, setPassword] = useState('')
  const [error, setError] = useState<unknown>(null)
  const [fieldErrors, setFieldErrors] = useState<Record<string, string>>({})
  const [busy, setBusy] = useState(false)
  const [inboxFor, setInboxFor] = useState<string | null>(null)

  if (user) return <Navigate to={(location.state as { from?: string })?.from ?? '/'} replace />

  async function submit(e: FormEvent) {
    e.preventDefault()
    setBusy(true)
    setError(null)
    setFieldErrors({})
    try {
      if (mode === 'register') {
        await api.register(email, password, name)
        setInboxFor(email)   // new accounts verify their email first
        return
      }
      await login(email, password)
    } catch (err) {
      if (err instanceof ApiRequestError && err.code === 'EMAIL_NOT_VERIFIED') {
        setInboxFor(email)
        return
      }
      setError(err)
      if (err instanceof ApiRequestError && err.fieldErrors) setFieldErrors(err.fieldErrors)
    } finally {
      setBusy(false)
    }
  }

  const isLogin = mode === 'login'
  return (
    <div className="min-h-screen md:grid md:grid-cols-2">
      <section className="relative overflow-hidden bg-brand px-6 pb-14 pt-12 text-white md:flex md:flex-col md:justify-center md:px-12">
        <div className="absolute -right-16 -top-16 h-56 w-56 rounded-full bg-accent/20" />
        <div className="absolute -bottom-20 -left-10 h-48 w-48 rounded-full bg-white/5" />
        <div className="relative">
          <div className="flex items-center gap-2">
            <img src="/icon.svg" alt="" className="h-9 w-9 rounded-xl ring-1 ring-white/20" />
            <span className="text-xl font-extrabold tracking-tight">CampusX</span>
            <LanguageSwitch className="ml-auto bg-white/15 [&_button]:text-white/80 [&_[aria-pressed=true]]:text-brand" />
          </div>
          <h1 className="mt-8 text-[32px] font-extrabold leading-tight md:text-5xl">
            {t('Lost it? Found it?')}<br /><span className="text-accent">{t('Selling it?')}</span>
          </h1>
          <p className="mt-3 max-w-sm text-white/75">
            {t('One place for your campus, instead of another spammy mass email. Only verified students can join.')}
          </p>
          <div className="mt-7 flex flex-wrap gap-2 text-sm">
            <span className="inline-flex items-center gap-1.5 rounded-full bg-white/10 px-3 py-1.5"><LifebuoyIcon width={16} height={16} />{t('Lost & found')}</span>
            <span className="inline-flex items-center gap-1.5 rounded-full bg-white/10 px-3 py-1.5"><TagIcon width={16} height={16} />{t('Buy & sell')}</span>
          </div>
        </div>
      </section>

      <section className="-mt-6 rounded-t-3xl bg-paper px-6 pb-10 pt-8 md:mt-0 md:flex md:flex-col md:justify-center md:rounded-none md:px-12">
        <div className="mx-auto w-full max-w-sm">
          <h2 className="text-2xl font-bold">{isLogin ? t('Welcome back') : t('Create your account')}</h2>
          <p className="mt-1 text-sm text-muted">
            {isLogin ? t('Sign in with your campus email.') : t('Use your campus email address to sign up.')}
          </p>
          {inboxFor ? <div className="mt-6"><CheckInbox email={inboxFor} /></div> : (
          <form onSubmit={submit} className="mt-6 space-y-4">
            {!isLogin && (
              <Field label={t('Full name')} error={fieldErrors.name}>
                <Input value={name} onChange={(e) => setName(e.target.value)} autoComplete="name" required placeholder="Riya Sharma" />
              </Field>
            )}
            <Field label={t('Campus email')} error={fieldErrors.email}>
              <Input type="email" value={email} onChange={(e) => setEmail(e.target.value)} autoComplete="email" required placeholder="you@campus.edu" />
            </Field>
            <Field label={t('Password')} error={fieldErrors.password} hint={isLogin ? undefined : t('At least 8 characters')}>
              <Input type="password" value={password} onChange={(e) => setPassword(e.target.value)}
                autoComplete={isLogin ? 'current-password' : 'new-password'} required minLength={isLogin ? undefined : 8} />
            </Field>
            {!Object.keys(fieldErrors).length && <ErrorBox error={error} />}
            {isLogin && <Link to="/forgot-password" className="block text-right text-sm font-semibold text-brand">{t('Forgot password?')}</Link>}
            <Button type="submit" loading={busy} className="w-full">{isLogin ? t('Sign in') : t('Create account')}</Button>
          </form>
          )}
          <p className="mt-6 text-center text-sm text-muted">
            {isLogin ? t('New here?') + ' ' : t('Already have an account?') + ' '}
            <button type="button" className="font-semibold text-brand" onClick={() => { setInboxFor(null); navigate(isLogin ? '/register' : '/login') }}>
              {isLogin ? t('Create an account') : t('Sign in')}
            </button>
          </p>
        </div>
      </section>
    </div>
  )
}
