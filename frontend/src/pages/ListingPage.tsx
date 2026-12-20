import { useState } from 'react'
import { Link, useNavigate, useParams } from 'react-router'
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import { api, ApiRequestError, conversationIdFor } from '../api'
import { useMe } from '../auth'
import { formatPrice, timeAgo } from '../format'
import { PageHeader } from '../components/Layout'
import { Placeholder } from '../components/Placeholder'
import { Avatar, Button, ErrorBox, PageSpinner, StatusBadge, TextArea, TypeBadge } from '../components/ui'
import type { Claim, Listing, Match, ReportReason } from '../types'
import { PriceCompareResult } from '../components/PriceCompare'
import { BackIcon, ChatIcon, PinIcon } from '../components/icons'
import { PhotoUploader } from '../components/PhotoUploader'
import { BuyerOffer, RateOwner, SellerOffers, TrustBadge, WatchButton } from '../components/Deals'
import { useT } from '../i18n'

export function ListingPage() {
  const t = useT()
  const id = Number(useParams().id)
  const me = useMe()
  const navigate = useNavigate()
  const queryClient = useQueryClient()
  const [photo, setPhoto] = useState(0)
  const [confirmClose, setConfirmClose] = useState(false)
  const [asking, setAsking] = useState(false)
  const [answer, setAnswer] = useState('')
  const [comparing, setComparing] = useState(false)

  const listing = useQuery({ queryKey: ['listing', id], queryFn: () => api.listing(id) })
  const l = listing.data
  const isOwner = l?.ownerId === me.id
  const taken = l?.status === 'RESERVED' || l?.status === 'CLAIMED'

  // Owner: who took it (to arrange the hand-over). Anyone else: their own claim request and its status.
  const claim = useQuery({
    queryKey: ['claim', id],
    queryFn: () => api.getClaim(id),
    enabled: !!l && (taken || (!isOwner && l.kind === 'FOUND')),
    retry: false,
  })
  // Finder of a FOUND item: everyone who asked to claim it, with their answers.
  const requests = useQuery({
    queryKey: ['claims', id],
    queryFn: () => api.claimRequests(id),
    enabled: !!l && isOwner && l.kind === 'FOUND',
    refetchInterval: 20_000,
  })

  // Owner of a lost/found post sees posts of the opposite kind that probably describe the same item.
  const matches = useQuery({
    queryKey: ['matches', id],
    queryFn: () => api.matches(id),
    enabled: !!l && isOwner && l.type === 'LOST_FOUND',
    refetchInterval: 30_000,
  })

  const prices = useQuery({
    queryKey: ['prices', 'listing', id],
    queryFn: () => api.priceCompareListing(id),
    enabled: comparing,
    staleTime: 600_000,
  })
  const withdraw = useMutation({ mutationFn: () => api.withdrawClaim(id), onSuccess: () => claim.refetch() })

  const refresh = () => {
    queryClient.invalidateQueries({ queryKey: ['listing', id] })
    queryClient.invalidateQueries({ queryKey: ['listings'] })
  }
  const claimMutation = useMutation({
    mutationFn: () => api.claim(id, answer.trim() || undefined),
    onSuccess: () => { setAsking(false); refresh(); claim.refetch() },
  })
  const decide = useMutation({
    mutationFn: ({ claimId, approve }: { claimId: number; approve: boolean }) =>
      approve ? api.approveClaim(id, claimId) : api.rejectClaim(id, claimId),
    onSuccess: () => { refresh(); requests.refetch(); claim.refetch() },
  })
  const closeMutation = useMutation({ mutationFn: () => api.closeListing(id), onSuccess: () => { setConfirmClose(false); refresh() } })

  if (listing.isPending) return <PageSpinner />
  if (listing.isError || !l) return <div className="p-4"><ErrorBox error={listing.error} /></div>

  const back = <button onClick={() => navigate(-1)} className="-ml-2 rounded-lg p-2 hover:bg-line/50" aria-label="Back"><BackIcon /></button>
  const claimedByMe = claim.data?.claimantId === me.id && claim.data?.status === 'APPROVED'
  const myRequest = !isOwner && claim.data?.claimantId === me.id && claim.data.status !== 'CANCELLED' ? claim.data : undefined
  const otherForChat = isOwner ? claim.data?.claimantId : l.ownerId
  const chatTarget = otherForChat ? `/chat/${encodeURIComponent(conversationIdFor(l.id, me.id, otherForChat))}` : null
  const actionLabel = l.type === 'SALE' ? t('Reserve this item') : t('This is mine, claim it')

  return (
    <div className="pb-28 md:pb-8">
      <PageHeader title={l.title} left={back} right={!isOwner ? <WatchButton listingId={l.id} /> : undefined} />
      <div className="md:grid md:grid-cols-2 md:gap-6 md:p-4">
        <div>
          <div className="relative aspect-square bg-paper md:overflow-hidden md:rounded-2xl">
            {l.imageUrls.length
              ? <img src={l.imageUrls[photo]} alt={l.title} className="h-full w-full object-cover" />
              : <Placeholder listing={l} large />}
            {l.imageUrls.length > 1 && (
              <div className="absolute inset-x-0 bottom-3 flex justify-center gap-1.5">
                {l.imageUrls.map((_, i) => (
                  <button key={i} onClick={() => setPhoto(i)} aria-label={`Photo ${i + 1}`}
                    className={`h-2 rounded-full transition-all ${i === photo ? 'w-6 bg-white' : 'w-2 bg-white/60'}`} />
                ))}
              </div>
            )}
          </div>
          {isOwner && l.status !== 'CLOSED' && l.imageUrls.length < 3 && (
            <div className="px-4 pt-3 md:px-0">
              <PhotoUploader listingId={l.id} remaining={3 - l.imageUrls.length} onUploaded={refresh} />
            </div>
          )}
        </div>

        <div className="space-y-5 px-4 pt-4 md:px-0 md:pt-0">
          <div>
            <div className="flex flex-wrap items-center gap-2"><TypeBadge type={l.type} kind={l.kind} /><StatusBadge status={l.status} />
              <span className="text-xs text-muted">{t(l.categoryName)}</span></div>
            <h2 className="mt-2 text-2xl font-extrabold leading-tight">{l.title}</h2>
            {l.type === 'SALE' && <p className="mt-1 text-2xl font-bold text-brand">{formatPrice(l.price)}</p>}
            <div className="mt-2 flex flex-wrap items-center gap-x-3 gap-y-1 text-sm text-muted">
              {l.locationText && <span className="inline-flex items-center gap-1"><PinIcon width={15} height={15} />{l.locationText}</span>}
              <span>{t('Posted')} {timeAgo(l.createdAt)}</span>
            </div>
          </div>

          {l.hidden && (
            <div className="rounded-2xl border border-lost/30 bg-lost-soft p-3.5 text-sm text-lost">
              <p className="font-semibold">Hidden by moderation</p>
              <p className="mt-0.5 text-ink/75">Several people reported this post. Only you and moderators can see it until a moderator reviews it.</p>
            </div>
          )}

          <p className="whitespace-pre-line leading-relaxed text-ink/90">{l.description}</p>

          {l.type === 'SALE' && (
            <section className="rounded-2xl border border-line bg-card p-3.5">
              <div className="flex items-center justify-between gap-2">
                <div>
                  <h3 className="font-semibold">💸 {t('Compare online')}</h3>
                  <p className="text-sm text-muted">{t('Is {price} a good deal?', { price: formatPrice(l.price) })}</p>
                </div>
                {!comparing && <Button variant="outline" onClick={() => setComparing(true)}>{t('Check prices')}</Button>}
              </div>
              {comparing && (
                <div className="mt-3">
                  {prices.isPending ? <PageSpinner /> : prices.isError ? <ErrorBox error={prices.error} /> : <PriceCompareResult data={prices.data} />}
                </div>
              )}
            </section>
          )}

          <div className="flex items-center gap-3 rounded-2xl border border-line bg-card p-3">
            <Avatar name={l.ownerName} />
            <div className="min-w-0 flex-1">
              <p className="flex items-center gap-2 text-xs text-muted">{l.type === 'SALE' ? t('Seller') : t('Posted by')}
                <Link to={`/users/${l.ownerId}`} aria-label={t('Ratings')}><TrustBadge average={l.ownerRating} count={l.ownerRatingCount} /></Link></p>
              <p className="truncate font-semibold">{isOwner ? t('You') : l.ownerName}</p>
            </div>
            {!isOwner && chatTarget && (
              <Link to={chatTarget}><Button variant="outline"><ChatIcon width={18} height={18} />{t('Message')}</Button></Link>
            )}
          </div>

          {l.type === 'SALE' && !isOwner && (l.status === 'OPEN' || (l.status === 'RESERVED' && claimedByMe)) && <BuyerOffer listing={l} />}
          {l.type === 'SALE' && isOwner && <SellerOffers listing={l} />}
          {claimedByMe && <RateOwner listing={l} />}

          {taken && claim.data && (isOwner || claimedByMe) && (
            <div className="rounded-2xl border border-accent/40 bg-accent-soft p-3.5">
              <p className="font-semibold">
                {claimedByMe
                  ? (l.type === 'SALE' ? t('You reserved this item 🎉') : t('You claimed this item 🎉'))
                  : t(l.type === 'SALE' ? 'Reserved by {name}' : 'Claimed by {name}', { name: claim.data.claimantName ?? '' })}
              </p>
              <p className="mt-0.5 text-sm text-ink/70">
                {claimedByMe ? t('Message the owner to agree a time and place.') : t('Message them to arrange the hand-over, then close the listing.')}
              </p>
              {isOwner && chatTarget && (
                <Link to={chatTarget} className="mt-3 inline-block"><Button variant="primary"><ChatIcon width={18} height={18} />{t('Message')} {claim.data.claimantName?.split(' ')[0]}</Button></Link>
              )}
            </div>
          )}

          {isOwner && l.type === 'LOST_FOUND' && l.status !== 'CLOSED' && matches.data && (
            <PossibleMatches matches={matches.data} listing={l} onChanged={refresh} />
          )}

          {isOwner && l.kind === 'FOUND' && requests.data && (
            <ClaimRequests listing={l} requests={requests.data} meId={me.id} busy={decide.isPending}
              onDecide={(claimId, approve) => decide.mutate({ claimId, approve })} />
          )}
          <ErrorBox error={decide.error} />

          {myRequest?.status === 'PENDING' && (
            <div className="rounded-2xl border border-line bg-card p-3.5">
              <p className="font-semibold">⏳ Claim request sent</p>
              <p className="mt-0.5 text-sm text-ink/70">The finder will check your answer and approve it. We'll alert you.</p>
              {myRequest.answer && <p className="mt-2 rounded-xl bg-paper px-3 py-2 text-sm">Your answer: “{myRequest.answer}”</p>}
              <Button variant="ghost" className="mt-2 -ml-2" loading={withdraw.isPending} onClick={() => withdraw.mutate()}>Withdraw request</Button>
            </div>
          )}
          {myRequest?.status === 'REJECTED' && (
            <div className="rounded-2xl border border-line bg-card p-3.5">
              <p className="font-semibold">Your claim wasn't accepted</p>
              <p className="mt-0.5 text-sm text-ink/70">If you think this is a mistake, message the finder.</p>
            </div>
          )}

          {!isOwner && <ReportPost listingId={l.id} />}

          <ErrorBox error={claimMutation.error instanceof ApiRequestError && claimMutation.error.status === 409
            ? new Error('Someone else got there first. This item is no longer available.') : claimMutation.error} />
          <ErrorBox error={closeMutation.error} />

          {isOwner && l.status !== 'CLOSED' && (
            <div className="flex gap-2">
              {l.status === 'OPEN' && <Link to={`/listings/${l.id}/edit`} className="flex-1"><Button variant="outline" className="w-full">{t('Edit')}</Button></Link>}
              {confirmClose ? (
                <Button variant="danger" className="flex-1" loading={closeMutation.isPending} onClick={() => closeMutation.mutate()}>{t('Yes, close it')}</Button>
              ) : (
                <Button variant="danger" className="flex-1" onClick={() => setConfirmClose(true)}>{taken ? t('Mark as done') : t('Close listing')}</Button>
              )}
            </div>
          )}
        </div>
      </div>

      {!isOwner && l.status === 'OPEN' && !myRequest && (
        <div className="pb-safe fixed inset-x-0 bottom-0 z-20 border-t border-line bg-card/95 px-4 pt-3 backdrop-blur md:static md:mt-6 md:border-0 md:bg-transparent md:px-4">
          {asking ? (
            <form className="mx-auto max-w-md space-y-3 md:max-w-xl" onSubmit={(e) => { e.preventDefault(); claimMutation.mutate() }}>
              <p className="font-semibold">{t("Prove it's yours")}</p>
              {l.verificationQuestion
                ? <p className="text-sm text-ink/80">The finder asks: <span className="font-semibold">{l.verificationQuestion}</span></p>
                : <p className="text-sm text-ink/80">Describe something only the owner would know (a mark, what's inside, the lock screen…).</p>}
              <TextArea value={answer} onChange={(e) => setAnswer(e.target.value)} rows={2} maxLength={500} autoFocus
                required={!!l.verificationQuestion} placeholder="Your answer" />
              <div className="flex gap-2">
                <Button type="button" variant="outline" className="flex-1" onClick={() => setAsking(false)}>{t('Cancel')}</Button>
                <Button type="submit" variant="accent" className="flex-1" loading={claimMutation.isPending}>{t('Send request')}</Button>
              </div>
            </form>
          ) : (
            <div className="mx-auto flex max-w-md items-center gap-3 md:max-w-none md:justify-end">
              {l.type === 'SALE' && <span className="text-xl font-bold text-brand md:hidden">{formatPrice(l.price)}</span>}
              {l.kind === 'LOST' ? (
                chatTarget && <Link to={chatTarget} className="flex-1 md:flex-none"><Button variant="accent" className="w-full">{t('I found this, message them')}</Button></Link>
              ) : (
                <Button variant="accent" className="flex-1 md:flex-none" loading={claimMutation.isPending}
                  onClick={() => (l.type === 'SALE' ? claimMutation.mutate() : setAsking(true))}>
                  {actionLabel}
                </Button>
              )}
            </div>
          )}
        </div>
      )}
    </div>
  )
}

const reasons: [ReportReason, string][] = [
  ['SCAM', 'Scam or asking for money'], ['FAKE', 'Fake or misleading'], ['OFFENSIVE', 'Offensive'],
  ['PROHIBITED', 'Not allowed on campus'], ['OTHER', 'Something else'],
]

function ReportPost({ listingId }: { listingId: number }) {
  const [open, setOpen] = useState(false)
  const [reason, setReason] = useState<ReportReason>('SCAM')
  const [details, setDetails] = useState('')
  const report = useMutation({ mutationFn: () => api.report(listingId, reason, details.trim() || undefined) })
  const t = useT()

  if (report.isSuccess) return <p className="text-sm text-muted">Thanks. A moderator will review this post.</p>
  if (!open) {
    return <button className="text-sm text-muted underline-offset-2 hover:underline" onClick={() => setOpen(true)}>🚩 {t('Report this post')}</button>
  }
  return (
    <form className="space-y-2.5 rounded-2xl border border-line bg-card p-3.5" onSubmit={(e) => { e.preventDefault(); report.mutate() }}>
      <p className="font-semibold">What's wrong with this post?</p>
      <div className="space-y-1.5">
        {reasons.map(([value, label]) => (
          <label key={value} className="flex items-center gap-2 text-sm">
            <input type="radio" name="reason" checked={reason === value} onChange={() => setReason(value)} className="accent-[#0f3d3e]" />
            {label}
          </label>
        ))}
      </div>
      <TextArea value={details} onChange={(e) => setDetails(e.target.value)} rows={2} maxLength={500} placeholder="Details (optional)" />
      <ErrorBox error={report.error instanceof ApiRequestError && report.error.code === 'ALREADY_REPORTED'
        ? new Error('You already reported this post.') : report.error} />
      <div className="flex gap-2">
        <Button type="button" variant="outline" className="flex-1" onClick={() => setOpen(false)}>Cancel</Button>
        <Button type="submit" variant="danger" className="flex-1" loading={report.isPending}>Report</Button>
      </div>
    </form>
  )
}

function ReminderControl({ listing, onChanged }: { listing: Listing; onChanged: () => void }) {
  const set = useMutation({ mutationFn: (days: number | null) => api.setReminder(listing.id, days), onSuccess: onChanged })
  if (listing.status !== 'OPEN') return null
  return (
    <div className="mt-3 rounded-xl bg-paper p-3 text-sm">
      {listing.matchEmailAt ? (
        <div className="flex items-center justify-between gap-2">
          <span>📧 We'll email you a match update on <b>{new Date(listing.matchEmailAt).toLocaleDateString('en-IN', { day: 'numeric', month: 'short' })}</b>.</span>
          <Button variant="ghost" disabled={set.isPending} onClick={() => set.mutate(null)}>Cancel</Button>
        </div>
      ) : (
        <>
          <p className="font-medium">📧 Email me a match update in</p>
          <div className="mt-2 flex gap-2">
            {[1, 3, 7].map((d) => (
              <Button key={d} variant="outline" className="flex-1" disabled={set.isPending} onClick={() => set.mutate(d)}>
                {d} {d === 1 ? 'day' : 'days'}
              </Button>
            ))}
          </div>
        </>
      )}
      <ErrorBox error={set.error} />
    </div>
  )
}

function PossibleMatches({ matches, listing, onChanged }: { matches: Match[]; listing: Listing; onChanged: () => void }) {
  const t = useT()
  const mineIsLost = listing.kind === 'LOST'
  return (
    <section className="rounded-2xl border border-line bg-card p-3.5">
      <h3 className="font-semibold">🔎 {t('Possible matches')}</h3>
      {matches.length === 0 ? (
        <p className="mt-1 text-sm text-muted">
          {mineIsLost
            ? "Nothing yet. We'll alert you as soon as someone posts a found item that looks like yours."
            : "Nobody has posted a matching lost item yet. We'll alert you and them if one appears."}
        </p>
      ) : (
        <>
          <p className="mt-0.5 text-sm text-muted">
            {mineIsLost ? 'Someone may have found your item. Open it to check and claim it.' : 'These people may have lost this item. Message them to check.'}
          </p>
          <ul className="mt-3 space-y-2">
            {matches.map((m) => (
              <li key={m.listing.id}>
                <Link to={`/listings/${m.listing.id}`} className="flex items-center gap-3 rounded-xl border border-line p-2 hover:border-brand/40">
                  <div className="h-14 w-14 shrink-0 overflow-hidden rounded-lg bg-paper">
                    {m.listing.imageUrls[0]
                      ? <img src={m.listing.imageUrls[0]} alt="" className="h-full w-full object-cover" />
                      : <Placeholder listing={m.listing} />}
                  </div>
                  <div className="min-w-0 flex-1">
                    <p className="truncate text-[15px] font-semibold">{m.listing.title}</p>
                    <p className="line-clamp-2 text-xs text-muted">{m.reasons.join(' · ')}</p>
                    <p className="text-xs text-muted">{m.listing.ownerName} · {timeAgo(m.listing.createdAt)}</p>
                  </div>
                  <span className={`shrink-0 rounded-full px-2 py-0.5 text-xs font-bold ${m.score >= 75 ? 'bg-ok-soft text-ok' : 'bg-accent-soft text-[#8a5a00]'}`}>
                    {m.score >= 75 ? t('Strong') : t('Likely')}
                  </span>
                </Link>
              </li>
            ))}
          </ul>
        </>
      )}
      <ReminderControl listing={listing} onChanged={onChanged} />
    </section>
  )
}

function ClaimRequests({ listing, requests, meId, busy, onDecide }: {
  listing: Listing; requests: Claim[]; meId: number; busy: boolean; onDecide: (claimId: number, approve: boolean) => void
}) {
  const open = listing.status === 'OPEN'
  return (
    <section className="rounded-2xl border border-line bg-card p-3.5">
      <h3 className="font-semibold">🙋 Claim requests {requests.length > 0 && <span className="text-muted">({requests.length})</span>}</h3>
      <p className="mt-0.5 text-sm text-muted">
        {listing.verificationQuestion ? <>Your question: <span className="text-ink">{listing.verificationQuestion}</span></> : 'Approve the person whose answer convinces you.'}
      </p>
      {requests.length === 0 ? (
        <p className="mt-2 text-sm text-muted">Nobody has asked yet. We'll alert you when someone does.</p>
      ) : (
        <ul className="mt-3 space-y-2">
          {requests.map((r) => (
            <li key={r.claimId} className="rounded-xl border border-line p-3">
              <div className="flex items-center gap-2.5">
                <Avatar name={r.claimantName} size={32} />
                <div className="min-w-0 flex-1">
                  <p className="truncate font-semibold">{r.claimantName}</p>
                  <p className="text-xs text-muted">{timeAgo(r.createdAt)}</p>
                </div>
                {r.status !== 'PENDING' && (
                  <span className={`rounded-full px-2 py-0.5 text-xs font-semibold ${r.status === 'APPROVED' ? 'bg-ok-soft text-ok' : 'bg-line text-muted'}`}>
                    {r.status === 'APPROVED' ? 'Approved' : 'Not accepted'}
                  </span>
                )}
              </div>
              <p className="mt-2 rounded-lg bg-paper px-3 py-2 text-sm">{r.answer ? `“${r.answer}”` : <span className="text-muted">No answer given</span>}</p>
              {open && r.status === 'PENDING' && (
                <div className="mt-2.5 flex gap-2">
                  <Link to={`/chat/${encodeURIComponent(conversationIdFor(listing.id, meId, r.claimantId))}`}>
                    <Button variant="outline" aria-label={`Message ${r.claimantName}`}><ChatIcon width={18} height={18} /></Button>
                  </Link>
                  <Button variant="outline" className="flex-1" disabled={busy} onClick={() => onDecide(r.claimId, false)}>Reject</Button>
                  <Button variant="primary" className="flex-1" disabled={busy} onClick={() => onDecide(r.claimId, true)}>Approve</Button>
                </div>
              )}
            </li>
          ))}
        </ul>
      )}
    </section>
  )
}
