import { useEffect, useRef, useState, type FormEvent, type ReactNode } from 'react'
import { Link, useNavigate, useSearchParams } from 'react-router'
import { api } from '../api'
import { useAuth } from '../auth'
import { Button, ErrorBox, Field, Input, PageSpinner } from '../components/ui'

function Shell({ title, children }: { title: string; children: ReactNode }) {
  return (
    <div className="flex min-h-screen items-start justify-center bg-paper px-5 pt-16 md:items-center md:pt-0">
      <div className="w-full max-w-sm">
        <Link to="/login" className="mb-8 flex items-center gap-2">
          <img src="/icon.svg" alt="" className="h-9 w-9 rounded-xl" />
          <span className="text-xl font-extrabold tracking-tight text-brand">CampusX</span>
        </Link>
        <h1 className="text-2xl font-bold">{title}</h1>
        <div className="mt-4">{children}</div>
      </div>
    </div>
  )
}

/** Shown after sign-up, and when an unverified user tries to sign in. */
export function CheckInbox({ email }: { email: string }) {
  const [sent, setSent] = useState(false)
  const [busy, setBusy] = useState(false)
  async function resend() {
    setBusy(true)
    await api.resendVerification(email).catch(() => {})
    setBusy(false)
    setSent(true)
  }
  return (
    <div className="rounded-2xl border border-line bg-card p-4">
      <p className="text-3xl">📬</p>
      <p className="mt-2 font-semibold">Check your inbox</p>
      <p className="mt-1 text-sm text-ink/75">
        We sent a link to <span className="font-semibold">{email}</span>. Open it to verify your email and sign in.
        The link works for 24 hours.
      </p>
      <Button variant="outline" className="mt-4 w-full" loading={busy} disabled={sent} onClick={resend}>
        {sent ? 'Sent again. Check spam too.' : 'Resend the link'}
      </Button>
    </div>
  )
}

export function VerifyEmailPage() {
  const [params] = useSearchParams()
  const { loginWithTokens } = useAuth()
  const navigate = useNavigate()
  const [error, setError] = useState<unknown>(null)
  const started = useRef(false)

  useEffect(() => {
    const token = params.get('token')
    if (started.current || !token) return
    started.current = true   // links are single-use: never call twice (React StrictMode runs effects twice)
    api.verifyEmail(token)
      .then(loginWithTokens)
      .then(() => navigate('/', { replace: true }))
      .catch(setError)
  }, [params, loginWithTokens, navigate])

  return (
    <Shell title="Verifying your email">
      {error ? (
        <>
          <ErrorBox error={error} />
          <Link to="/login" className="mt-4 inline-block font-semibold text-brand">Back to sign in</Link>
        </>
      ) : <PageSpinner />}
    </Shell>
  )
}

export function ForgotPasswordPage() {
  const [email, setEmail] = useState('')
  const [busy, setBusy] = useState(false)
  const [done, setDone] = useState(false)
  const [error, setError] = useState<unknown>(null)

  async function submit(e: FormEvent) {
    e.preventDefault()
    setBusy(true)
    setError(null)
    try {
      await api.forgotPassword(email)
      setDone(true)
    } catch (err) {
      setError(err)
    } finally {
      setBusy(false)
    }
  }

  return (
    <Shell title="Forgot your password?">
      {done ? (
        <div className="rounded-2xl border border-line bg-card p-4">
          <p className="text-3xl">📬</p>
          <p className="mt-2 text-sm text-ink/75">
            If an account exists for <span className="font-semibold">{email}</span>, we've emailed a reset link.
            It works for 30 minutes.
          </p>
          <Link to="/login" className="mt-4 inline-block font-semibold text-brand">Back to sign in</Link>
        </div>
      ) : (
        <form onSubmit={submit} className="space-y-4">
          <p className="text-sm text-muted">Enter your campus email and we'll send you a link to choose a new password.</p>
          <Field label="Campus email">
            <Input type="email" value={email} onChange={(e) => setEmail(e.target.value)} required autoComplete="email"
              placeholder="you@campus.edu" />
          </Field>
          <ErrorBox error={error} />
          <Button type="submit" className="w-full" loading={busy}>Send reset link</Button>
          <Link to="/login" className="block text-center text-sm font-semibold text-brand">Back to sign in</Link>
        </form>
      )}
    </Shell>
  )
}

export function ResetPasswordPage() {
  const [params] = useSearchParams()
  const [password, setPassword] = useState('')
  const [busy, setBusy] = useState(false)
  const [done, setDone] = useState(false)
  const [error, setError] = useState<unknown>(null)

  async function submit(e: FormEvent) {
    e.preventDefault()
    setBusy(true)
    setError(null)
    try {
      await api.resetPassword(params.get('token') ?? '', password)
      setDone(true)
    } catch (err) {
      setError(err)
    } finally {
      setBusy(false)
    }
  }

  return (
    <Shell title="Choose a new password">
      {done ? (
        <div className="rounded-2xl border border-line bg-card p-4">
          <p className="text-3xl">✅</p>
          <p className="mt-2 text-sm text-ink/75">Password changed. For safety we signed you out on every device.</p>
          <Link to="/login"><Button className="mt-4 w-full">Sign in</Button></Link>
        </div>
      ) : (
        <form onSubmit={submit} className="space-y-4">
          <Field label="New password" hint="At least 8 characters">
            <Input type="password" value={password} onChange={(e) => setPassword(e.target.value)} required minLength={8}
              autoComplete="new-password" />
          </Field>
          <ErrorBox error={error} />
          <Button type="submit" className="w-full" loading={busy}>Save password</Button>
        </form>
      )}
    </Shell>
  )
}
