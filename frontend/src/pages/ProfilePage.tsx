import { useMutation, useQuery } from '@tanstack/react-query'
import { Link } from 'react-router'
import { api } from '../api'
import { useAuth, useMe } from '../auth'
import { PageHeader } from '../components/Layout'
import { ListingCard } from '../components/ListingCard'
import { Avatar, Button, EmptyState, PageSpinner } from '../components/ui'

export function ProfilePage() {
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
      <PageHeader title="Profile" right={<Button variant="ghost" onClick={logout}>Sign out</Button>} />
      <div className="px-4 py-5">
        <div className="flex items-center gap-4 rounded-2xl border border-line bg-card p-4">
          <Avatar name={me.name} size={60} />
          <div className="min-w-0">
            <p className="truncate text-lg font-bold">{me.name}</p>
            <p className="truncate text-sm text-muted">{me.email}</p>
            <p className="mt-1 text-xs text-muted">Member since {new Date(me.createdAt).toLocaleDateString('en-IN', { month: 'long', year: 'numeric' })}</p>
          </div>
        </div>
        <div className="mt-3 grid grid-cols-2 gap-3">
          <Stat value={items.length} label="Listings posted" />
          <Stat value={active} label="Still active" />
        </div>

        <div className="mt-3 divide-y divide-line rounded-2xl border border-line bg-card">
          <label className="flex items-center gap-3 p-3.5">
            <span className="min-w-0 flex-1">
              <span className="block font-semibold">Email me strong matches</span>
              <span className="block text-xs text-muted">Only for 95%+ lost-and-found matches and reminders you set. Everything else stays in Alerts.</span>
            </span>
            <input type="checkbox" className="h-5 w-5 accent-[#0f3d3e]" checked={me.emailAlerts} disabled={alerts.isPending}
              onChange={(e) => alerts.mutate(e.target.checked)} />
          </label>
          <Link to="/compare" className="flex items-center justify-between p-3.5 font-semibold hover:bg-paper">💸 Compare prices online <span className="text-muted">›</span></Link>
          {me.role === 'ADMIN' && (
            <Link to="/admin" className="flex items-center justify-between p-3.5 font-semibold hover:bg-paper">🛡️ Moderation queue <span className="text-muted">›</span></Link>
          )}
        </div>

        <h2 className="mb-3 mt-7 text-lg font-bold">My listings</h2>
        {mine.isPending ? <PageSpinner /> : items.length === 0 ? (
          <EmptyState title="Nothing posted yet" text="Your listings will show up here." />
        ) : (
          <div className="grid grid-cols-2 gap-3 sm:grid-cols-3">
            {items.map((l) => <ListingCard key={l.id} listing={l} />)}
          </div>
        )}
      </div>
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
