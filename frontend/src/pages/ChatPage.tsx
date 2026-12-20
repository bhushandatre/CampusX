import { useEffect, useRef, useState, type FormEvent } from 'react'
import { Link, useNavigate, useParams } from 'react-router'
import { useInfiniteQuery, useQuery, useQueryClient } from '@tanstack/react-query'
import { api, parseConversationId } from '../api'
import { useMe } from '../auth'
import { clockTime } from '../format'
import { PageHeader } from '../components/Layout'
import { Avatar, Button, ErrorBox, PageSpinner } from '../components/ui'
import { BackIcon, SendIcon } from '../components/icons'
import { useT } from '../i18n'

/** One conversation. New messages arrive by polling every 3 s (simple and enough for a campus). */
export function ChatPage() {
  const t = useT()
  const conversationId = decodeURIComponent(useParams().id!)
  const { listingId, a, b } = parseConversationId(conversationId)
  const me = useMe()
  const otherId = a === me.id ? b : a
  const navigate = useNavigate()
  const queryClient = useQueryClient()
  const [text, setText] = useState('')
  const [sending, setSending] = useState(false)
  const [error, setError] = useState<unknown>(null)
  const bottom = useRef<HTMLDivElement>(null)

  const listing = useQuery({ queryKey: ['listing', listingId], queryFn: () => api.listing(listingId) })
  const convos = useQuery({ queryKey: ['conversations'], queryFn: api.conversations })
  const otherName = listing.data?.ownerId === otherId
    ? listing.data.ownerName
    : convos.data?.find((c) => c.conversationId === conversationId)?.otherUserName ?? 'Student'

  const messages = useInfiniteQuery({
    queryKey: ['messages', conversationId],
    queryFn: ({ pageParam }) => api.messages(conversationId, pageParam),
    initialPageParam: null as string | null,
    getNextPageParam: (last) => last.nextCursor,
    refetchInterval: 20_000,   // fallback only: new messages arrive over the WebSocket (useRealtime)
  })
  // API pages are newest-first; show oldest at the top.
  const items = (messages.data?.pages.flatMap((p) => p.items) ?? []).slice().reverse()
  const newest = items[items.length - 1]?.sentAt

  useEffect(() => {
    bottom.current?.scrollIntoView({ block: 'end' })
  }, [newest])

  async function send(e: FormEvent) {
    e.preventDefault()
    const body = text.trim()
    if (!body) return
    setSending(true)
    setError(null)
    try {
      const isOwner = listing.data?.ownerId === me.id
      await api.sendMessage(listingId, body, isOwner ? otherId : undefined)
      setText('')
      await queryClient.invalidateQueries({ queryKey: ['messages', conversationId] })
      queryClient.invalidateQueries({ queryKey: ['conversations'] })
    } catch (err) {
      setError(err)
    } finally {
      setSending(false)
    }
  }

  const back = <button onClick={() => navigate(-1)} className="-ml-2 rounded-lg p-2 hover:bg-line/50" aria-label={t('Back')}><BackIcon /></button>
  return (
    <div className="flex h-dvh flex-col md:h-screen">
      <PageHeader left={back} title={
        <span className="flex items-center gap-2.5">
          <Avatar name={otherName} size={34} />
          <span className="min-w-0">
            <span className="block truncate text-base leading-tight">{otherName}</span>
            <Link to={`/listings/${listingId}`} className="block truncate text-xs font-medium text-brand">{listing.data?.title ?? 'Listing'}</Link>
          </span>
        </span>
      } />

      <div className="flex-1 overflow-y-auto px-4 py-4">
        {messages.hasNextPage && (
          <div className="mb-3 flex justify-center">
            <Button variant="ghost" loading={messages.isFetchingNextPage} onClick={() => messages.fetchNextPage()}>{t('Load older messages')}</Button>
          </div>
        )}
        {messages.isPending ? <PageSpinner /> : items.length === 0 ? (
          <p className="mt-10 text-center text-sm text-muted">{t('Say hi 👋 Ask about the item or agree a place to meet.')}</p>
        ) : (
          <div className="space-y-1.5">
            {items.map((m) => {
              const mine = m.senderId === me.id
              return (
                <div key={m.sentAt} className={`flex ${mine ? 'justify-end' : 'justify-start'}`}>
                  <div className={`max-w-[78%] rounded-2xl px-3.5 py-2 ${mine ? 'rounded-br-md bg-brand text-white' : 'rounded-bl-md border border-line bg-card'}`}>
                    <p className="whitespace-pre-line text-[15px] leading-snug">{m.body}</p>
                    <p className={`mt-0.5 text-right text-[11px] ${mine ? 'text-white/60' : 'text-muted'}`}>{clockTime(m.sentAt)}</p>
                  </div>
                </div>
              )
            })}
          </div>
        )}
        <div ref={bottom} />
      </div>

      <form onSubmit={send} className="pb-safe border-t border-line bg-card px-3 pt-2.5">
        {error ? <div className="mb-2"><ErrorBox error={error} /></div> : null}
        <div className="flex items-end gap-2">
          <textarea value={text} onChange={(e) => setText(e.target.value)} rows={1} maxLength={2000}
            onKeyDown={(e) => { if (e.key === 'Enter' && !e.shiftKey) { e.preventDefault(); e.currentTarget.form?.requestSubmit() } }}
            placeholder={t('Write a message…')}
            className="max-h-32 min-h-11 flex-1 resize-none rounded-2xl border border-line bg-paper px-3.5 py-2.5 text-[15px] outline-none focus:border-brand" />
          <Button type="submit" loading={sending} disabled={!text.trim()} className="h-11 w-11 shrink-0 !px-0" aria-label={t('Send')}>
            {!sending && <SendIcon width={19} height={19} />}
          </Button>
        </div>
      </form>
    </div>
  )
}
