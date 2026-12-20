import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import { Link, Navigate } from 'react-router'
import { api } from '../api'
import { useMe } from '../auth'
import { timeAgo } from '../format'
import { PageHeader } from '../components/Layout'
import { Button, EmptyState, ErrorBox, PageSpinner, StatusBadge } from '../components/ui'
import type { ModerationAction } from '../types'

const reasonLabel = { SCAM: 'Scam', FAKE: 'Fake post', OFFENSIVE: 'Offensive', PROHIBITED: 'Not allowed', OTHER: 'Other' }

/** Moderation queue: reported posts, oldest first. Only for ADMIN accounts. */
export function AdminPage() {
  const me = useMe()
  const queryClient = useQueryClient()
  const cases = useQuery({ queryKey: ['admin-reports'], queryFn: api.adminReports, enabled: me.role === 'ADMIN' })
  const act = useMutation({
    mutationFn: ({ id, action }: { id: number; action: ModerationAction }) => api.moderate(id, action),
    onSuccess: () => queryClient.invalidateQueries({ queryKey: ['admin-reports'] }),
  })
  if (me.role !== 'ADMIN') return <Navigate to="/" replace />

  return (
    <div>
      <PageHeader title="Moderation" />
      <div className="space-y-3 px-4 py-4">
        <ErrorBox error={act.error} />
        {cases.isPending ? <PageSpinner /> : cases.isError ? <ErrorBox error={cases.error} /> : cases.data.length === 0 ? (
          <EmptyState title="No open reports" text="Reported posts show up here. Posts with 3 reports are hidden until you decide." />
        ) : cases.data.map((c) => (
          <div key={c.listingId} className="rounded-2xl border border-line bg-card p-3.5">
            <div className="flex items-start justify-between gap-2">
              <div className="min-w-0">
                <Link to={`/listings/${c.listingId}`} className="font-semibold hover:underline">{c.title}</Link>
                <p className="text-xs text-muted">by {c.ownerName}{c.ownerBanned ? ' (banned)' : ''}</p>
              </div>
              <div className="flex shrink-0 gap-1.5">
                {c.hidden && <span className="rounded-full bg-lost-soft px-2 py-0.5 text-xs font-semibold text-lost">Hidden</span>}
                <StatusBadge status={c.listingStatus} />
              </div>
            </div>
            <p className="mt-2 line-clamp-2 text-sm text-ink/80">{c.description}</p>
            <ul className="mt-3 space-y-1.5">
              {c.reports.map((r) => (
                <li key={r.reportId} className="rounded-lg bg-paper px-3 py-2 text-sm">
                  <span className="font-semibold">{reasonLabel[r.reason]}</span>
                  <span className="text-muted"> · {r.reporterName} · {timeAgo(r.createdAt)}</span>
                  {r.details && <p className="text-ink/80">{r.details}</p>}
                </li>
              ))}
            </ul>
            <div className="mt-3 grid grid-cols-3 gap-2">
              <Button variant="outline" disabled={act.isPending} onClick={() => act.mutate({ id: c.listingId, action: 'DISMISS' })}>Keep</Button>
              <Button variant="danger" disabled={act.isPending} onClick={() => act.mutate({ id: c.listingId, action: 'REMOVE' })}>Remove</Button>
              <Button variant="danger" disabled={act.isPending || c.ownerBanned} onClick={() => act.mutate({ id: c.listingId, action: 'BAN_OWNER' })}>Ban user</Button>
            </div>
          </div>
        ))}
      </div>
    </div>
  )
}
