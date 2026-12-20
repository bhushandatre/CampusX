import { useEffect, useState } from 'react'
import { useMutation, useQuery } from '@tanstack/react-query'
import { Link } from 'react-router'
import { api } from '../api'
import { useAuth, useMe } from '../auth'
import { PageHeader } from '../components/Layout'
import { ListingCard } from '../components/ListingCard'
import { TrustBadge } from '../components/Deals'
import { Avatar, Button, EmptyState, ErrorBox, PageSpinner } from '../components/ui'
import { LanguageSwitch, useT } from '../i18n'
import { currentSubscription, disablePush, enablePush, pushSupported } from '../push'

export function ProfilePage() {
  const t = useT()
  const me = useMe()
  const { logout, setUser } = useAuth()
  const alerts = useMutation({ mutationFn: (on: boolean) => api.updatePreferences(on), onSuccess: setUser })
  const mine = useQuery({
    queryKey: ['listings', { ownerId: me.id }],
    queryFn: () => api.searchListings({ ownerId: me.id, size: 50 }),
  })
  const items = mine.data?.content ?? []
  const active = items.filter((l) => l.status !== 'CLOSED').length

  return (
    <div>
      <PageHeader title={t('Profile')} right={<Button variant="ghost" onClick={logout}>{t('Sign out')}</Button>} />
      <div className="px-4 py-5">
        <div className="flex items-center gap-4 rounded-2xl border border-line bg-card p-4">
          <Avatar name={me.name} size={60} />
          <div className="min-w-0">
            <p className="flex items-center gap-2 truncate text-lg font-bold">{me.name} <TrustBadge average={me.ratingAverage} count={me.ratingCount} /></p>
            <p className="truncate text-sm text-muted">{me.email}</p>
            <p className="mt-1 text-xs text-muted">{t('Member since {date}', { date: new Date(me.createdAt).toLocaleDateString('en-IN', { month: 'long', year: 'numeric' }) })}</p>
          </div>
        </div>
        <div className="mt-3 grid grid-cols-3 gap-3">
          <Stat value={items.length} label={t('Listings posted')} />
          <Stat value={active} label={t('Still active')} />
          <Stat value={me.ratingCount} label={t('Ratings received')} />
        </div>

        <div className="mt-3 divide-y divide-line rounded-2xl border border-line bg-card">
          <div className="flex items-center justify-between gap-3 p-3.5">
            <span className="font-semibold">🌐 {t('Language')}</span>
            <LanguageSwitch />
          </div>
          <PushToggle />
          <label className="flex items-center gap-3 p-3.5">
            <span className="min-w-0 flex-1">
              <span className="block font-semibold">{t('Email me strong matches')}</span>
              <span className="block text-xs text-muted">{t('Only for 95%+ lost-and-found matches and reminders you set. Everything else stays in Alerts.')}</span>
            </span>
            <input type="checkbox" className="h-5 w-5 accent-[#0f3d3e]" checked={me.emailAlerts} disabled={alerts.isPending}
              onChange={(e) => alerts.mutate(e.target.checked)} />
          </label>
          <MenuLink to="/saved" label={`♥ ${t('Saved items')}`} />
          <MenuLink to="/searches" label={`🔔 ${t('Saved searches')}`} />
          <MenuLink to="/offers" label={`🤝 ${t('My offers')}`} />
          <MenuLink to={`/users/${me.id}`} label={`⭐ ${t('My ratings')}`} />
          <MenuLink to="/compare" label={`💸 ${t('Compare prices online')}`} />
          {me.role === 'ADMIN' && <MenuLink to="/admin" label={`🛡️ ${t('Moderation queue')}`} />}
        </div>

        <h2 className="mb-3 mt-7 text-lg font-bold">{t('My listings')}</h2>
        {mine.isPending ? <PageSpinner /> : items.length === 0 ? (
          <EmptyState title={t('Nothing posted yet')} text={t('Your listings will show up here.')} />
        ) : (
          <div className="grid grid-cols-2 gap-3 sm:grid-cols-3">
            {items.map((l) => <ListingCard key={l.id} listing={l} />)}
          </div>
        )}
      </div>
    </div>
  )
}

function MenuLink({ to, label }: { to: string; label: string }) {
  return <Link to={to} className="flex items-center justify-between p-3.5 font-semibold hover:bg-paper">{label} <span className="text-muted">›</span></Link>
}

/** Phone notifications on this device (Web Push). */
function PushToggle() {
  const t = useT()
  const [on, setOn] = useState<boolean | null>(null)
  const [busy, setBusy] = useState(false)
  const [error, setError] = useState<unknown>(null)
  useEffect(() => {
    currentSubscription().then((s) => setOn(!!s)).catch(() => setOn(false))
  }, [])
  if (!pushSupported()) return null
  async function toggle(next: boolean) {
    setBusy(true)
    setError(null)
    try {
      if (next) await enablePush()
      else await disablePush()
      setOn(next)
    } catch (e) {
      setError(e)
    } finally {
      setBusy(false)
    }
  }
  return (
    <div className="p-3.5">
      <label className="flex items-center gap-3">
        <span className="min-w-0 flex-1">
          <span className="block font-semibold">🔔 {t('Notifications on this device')}</span>
          <span className="block text-xs text-muted">{t('Matches, offers and messages pop up on your phone, even when the app is closed.')}</span>
        </span>
        <input type="checkbox" className="h-5 w-5 accent-[#0f3d3e]" checked={!!on} disabled={busy || on === null}
          onChange={(e) => toggle(e.target.checked)} />
      </label>
      <ErrorBox error={error} />
    </div>
  )
}

function Stat({ value, label }: { value: number; label: string }) {
  return (
    <div className="rounded-2xl border border-line bg-card p-3.5">
      <p className="text-2xl font-extrabold text-brand">{value}</p>
      <p className="text-xs text-muted">{label}</p>
    </div>
  )
}
