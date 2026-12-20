import { useNavigate } from 'react-router'
import { useQuery, useQueryClient } from '@tanstack/react-query'
import { api, ApiRequestError } from '../api'
import type { Notification } from '../types'
import { timeAgo } from '../format'
import { PageHeader } from '../components/Layout'
import { EmptyState, ErrorBox, PageSpinner } from '../components/ui'
import { useT } from '../i18n'

const icon: Record<Notification['type'], string> = { LISTING_CLAIMED: '🙌', LISTING_RESERVED: '🤝', NEW_MESSAGE: '💬', POSSIBLE_MATCH: '🔎',
  CLAIM_REQUESTED: '🙋', CLAIM_APPROVED: '✅', CLAIM_REJECTED: '✖️', LISTING_EXPIRED: '⏰', IMAGE_REJECTED: '🖼️',
  SAVED_SEARCH_HIT: '🔔', PRICE_DROP: '📉', OFFER_RECEIVED: '💰', OFFER_COUNTERED: '↩️', OFFER_ACCEPTED: '🤝',
  OFFER_REJECTED: '✖️', NEW_RATING: '⭐' }

export function AlertsPage() {
  const t = useT()
  const navigate = useNavigate()
  const queryClient = useQueryClient()
  const alerts = useQuery({ queryKey: ['notifications'], queryFn: api.notifications, refetchInterval: 15_000 })

  async function open(n: Notification) {
    if (!n.read) {
      await api.markRead(n.createdAt).catch((e) => { if (!(e instanceof ApiRequestError)) throw e })
      queryClient.invalidateQueries({ queryKey: ['notifications'] })
    }
    navigate(n.type === 'NEW_MESSAGE' ? '/inbox' : `/listings/${n.listingId}`)
  }

  return (
    <div>
      <PageHeader title={t('Alerts')} />
      {alerts.isPending ? <PageSpinner /> : alerts.isError ? <div className="p-4"><ErrorBox error={alerts.error} /></div>
        : alerts.data.items.length === 0 ? (
          <EmptyState title={t("You're all caught up")} text={t("We'll tell you when someone claims, reserves or messages you, or posts something that looks like your lost item.")} />
        ) : (
          <ul className="divide-y divide-line">
            {alerts.data.items.map((n) => (
              <li key={n.createdAt}>
                <button onClick={() => open(n)} className={`flex w-full items-start gap-3 px-4 py-3.5 text-left hover:bg-card ${n.read ? '' : 'bg-brand-soft/50'}`}>
                  <span className="flex h-10 w-10 shrink-0 items-center justify-center rounded-full bg-card text-lg shadow-sm">{icon[n.type]}</span>
                  <span className="min-w-0 flex-1">
                    <span className={`block text-[15px] leading-snug ${n.read ? 'text-ink/80' : 'font-semibold'}`}>{n.text}</span>
                    <span className="mt-0.5 block text-xs text-muted">{timeAgo(n.createdAt)}</span>
                  </span>
                  {!n.read && <span className="mt-2 h-2.5 w-2.5 shrink-0 rounded-full bg-lost" aria-label="Unread" />}
                </button>
              </li>
            ))}
          </ul>
        )}
    </div>
  )
}
