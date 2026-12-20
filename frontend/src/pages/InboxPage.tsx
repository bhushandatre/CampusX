import { Link } from 'react-router'
import { useQuery } from '@tanstack/react-query'
import { api } from '../api'
import { timeAgo } from '../format'
import { PageHeader } from '../components/Layout'
import { Avatar, EmptyState, ErrorBox, PageSpinner } from '../components/ui'
import { useT } from '../i18n'

export function InboxPage() {
  const t = useT()
  const convos = useQuery({ queryKey: ['conversations'], queryFn: api.conversations, refetchInterval: 15_000 })
  return (
    <div>
      <PageHeader title={t('Messages')} />
      {convos.isPending ? <PageSpinner /> : convos.isError ? <div className="p-4"><ErrorBox error={convos.error} /></div>
        : convos.data.length === 0 ? (
          <EmptyState title={t('No messages yet')} text={t('Open a listing and tap Message to start a chat with its owner.')} />
        ) : (
          <ul className="divide-y divide-line">
            {convos.data.map((c) => (
              <li key={c.conversationId}>
                <Link to={`/chat/${encodeURIComponent(c.conversationId)}`} className="flex items-center gap-3 px-4 py-3 hover:bg-card">
                  <Avatar name={c.otherUserName} size={46} />
                  <div className="min-w-0 flex-1">
                    <div className="flex items-baseline justify-between gap-2">
                      <p className="truncate font-semibold">{c.otherUserName ?? 'Student'}</p>
                      <span className="shrink-0 text-xs text-muted">{timeAgo(c.lastMessageAt)}</span>
                    </div>
                    <p className="truncate text-xs font-medium text-brand">{c.listingTitle ?? 'Listing'}</p>
                    <p className="truncate text-sm text-muted">{c.lastMessagePreview}</p>
                  </div>
                </Link>
              </li>
            ))}
          </ul>
        )}
    </div>
  )
}
