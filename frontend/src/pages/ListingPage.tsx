import { useState } from 'react'
import { Link, useNavigate, useParams } from 'react-router'
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import { api, ApiRequestError, conversationIdFor } from '../api'
import { useMe } from '../auth'
import { formatPrice, timeAgo } from '../format'
import { PageHeader } from '../components/Layout'
import { Placeholder } from '../components/Placeholder'
import { Avatar, Button, ErrorBox, PageSpinner, StatusBadge, TextArea, TypeBadge } from '../components/ui'
import type { Claim, Listing, Match } from '../types'
import { BackIcon, ChatIcon, PinIcon } from '../components/icons'
import { PhotoUploader } from '../components/PhotoUploader'

export function ListingPage() {
  const id = Number(useParams().id)
  const me = useMe()
  const navigate = useNavigate()
  const queryClient = useQueryClient()
  const [photo, setPhoto] = useState(0)
  const [confirmClose, setConfirmClose] = useState(false)
  const [asking, setAsking] = useState(false)
  const [answer, setAnswer] = useState('')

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
  const myRequest = !isOwner && claim.data?.claimantId === me.id ? claim.data : undefined
  const otherForChat = isOwner ? claim.data?.claimantId : l.ownerId
  const chatTarget = otherForChat ? `/chat/${encodeURIComponent(conversationIdFor(l.id, me.id, otherForChat))}` : null
  const actionLabel = l.type === 'SALE' ? 'Reserve this item' : 'This is mine, claim it'

  return (
    <div className="pb-28 md:pb-8">
      <PageHeader title={l.title} left={back} />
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
              <span className="text-xs text-muted">{l.categoryName}</span></div>
            <h2 className="mt-2 text-2xl font-extrabold leading-tight">{l.title}</h2>
            {l.type === 'SALE' && <p className="mt-1 text-2xl font-bold text-brand">{formatPrice(l.price)}</p>}
            <div className="mt-2 flex flex-wrap items-center gap-x-3 gap-y-1 text-sm text-muted">
              {l.locationText && <span className="inline-flex items-center gap-1"><PinIcon width={15} height={15} />{l.locationText}</span>}
              <span>Posted {timeAgo(l.createdAt)}</span>
            </div>
          </div>

          <p className="whitespace-pre-line leading-relaxed text-ink/90">{l.description}</p>

          <div className="flex items-center gap-3 rounded-2xl border border-line bg-card p-3">
            <Avatar name={l.ownerName} />
            <div className="min-w-0 flex-1">
              <p className="text-xs text-muted">{l.type === 'SALE' ? 'Seller' : 'Posted by'}</p>
              <p className="truncate font-semibold">{isOwner ? 'You' : l.ownerName}</p>
            </div>
            {!isOwner && chatTarget && (
              <Link to={chatTarget}><Button variant="outline"><ChatIcon width={18} height={18} />Message</Button></Link>
            )}
          </div>

          {taken && claim.data && (isOwner || claimedByMe) && (
            <div className="rounded-2xl border border-accent/40 bg-accent-soft p-3.5">
              <p className="font-semibold">
                {claimedByMe
                  ? (l.type === 'SALE' ? 'You reserved this item 🎉' : 'You claimed this item 🎉')
                  : `${l.type === 'SALE' ? 'Reserved' : 'Claimed'} by ${claim.data.claimantName}`}
              </p>
              <p className="mt-0.5 text-sm text-ink/70">
                {claimedByMe ? 'Message the owner to agree a time and place.' : 'Message them to arrange the hand-over, then close the listing.'}
              </p>
              {isOwner && chatTarget && (
                <Link to={chatTarget} className="mt-3 inline-block"><Button variant="primary"><ChatIcon width={18} height={18} />Message {claim.data.claimantName?.split(' ')[0]}</Button></Link>
              )}
            </div>
          )}

          {isOwner && l.type === 'LOST_FOUND' && l.status !== 'CLOSED' && matches.data && (
            <PossibleMatches matches={matches.data} mineIsLost={l.kind === 'LOST'} />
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
            </div>
          )}
          {myRequest?.status === 'REJECTED' && (
            <div className="rounded-2xl border border-line bg-card p-3.5">
              <p className="font-semibold">Your claim wasn't accepted</p>
              <p className="mt-0.5 text-sm text-ink/70">If you think this is a mistake, message the finder.</p>
            </div>
          )}

          <ErrorBox error={claimMutation.error instanceof ApiRequestError && claimMutation.error.status === 409
            ? new Error('Someone else got there first. This item is no longer available.') : claimMutation.error} />
          <ErrorBox error={closeMutation.error} />

          {isOwner && l.status !== 'CLOSED' && (
            <div className="flex gap-2">
              {l.status === 'OPEN' && <Link to={`/listings/${l.id}/edit`} className="flex-1"><Button variant="outline" className="w-full">Edit</Button></Link>}
              {confirmClose ? (
                <Button variant="danger" className="flex-1" loading={closeMutation.isPending} onClick={() => closeMutation.mutate()}>Yes, close it</Button>
              ) : (
                <Button variant="danger" className="flex-1" onClick={() => setConfirmClose(true)}>{taken ? 'Mark as done' : 'Close listing'}</Button>
              )}
            </div>
          )}
        </div>
      </div>

      {!isOwner && l.status === 'OPEN' && !myRequest && (
        <div className="pb-safe fixed inset-x-0 bottom-0 z-20 border-t border-line bg-card/95 px-4 pt-3 backdrop-blur md:static md:mt-6 md:border-0 md:bg-transparent md:px-4">
          {asking ? (
            <form className="mx-auto max-w-md space-y-3 md:max-w-xl" onSubmit={(e) => { e.preventDefault(); claimMutation.mutate() }}>
              <p className="font-semibold">Prove it's yours</p>
              {l.verificationQuestion
                ? <p className="text-sm text-ink/80">The finder asks: <span className="font-semibold">{l.verificationQuestion}</span></p>
                : <p className="text-sm text-ink/80">Describe something only the owner would know (a mark, what's inside, the lock screen…).</p>}
              <TextArea value={answer} onChange={(e) => setAnswer(e.target.value)} rows={2} maxLength={500} autoFocus
                required={!!l.verificationQuestion} placeholder="Your answer" />
              <div className="flex gap-2">
                <Button type="button" variant="outline" className="flex-1" onClick={() => setAsking(false)}>Cancel</Button>
                <Button type="submit" variant="accent" className="flex-1" loading={claimMutation.isPending}>Send request</Button>
              </div>
            </form>
          ) : (
            <div className="mx-auto flex max-w-md items-center gap-3 md:max-w-none md:justify-end">
              {l.type === 'SALE' && <span className="text-xl font-bold text-brand md:hidden">{formatPrice(l.price)}</span>}
              {l.kind === 'LOST' ? (
                chatTarget && <Link to={chatTarget} className="flex-1 md:flex-none"><Button variant="accent" className="w-full">I found this, message them</Button></Link>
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

function PossibleMatches({ matches, mineIsLost }: { matches: Match[]; mineIsLost: boolean }) {
  return (
    <section className="rounded-2xl border border-line bg-card p-3.5">
      <h3 className="font-semibold">🔎 Possible matches</h3>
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
                    {m.score >= 75 ? 'Strong' : 'Likely'}
                  </span>
                </Link>
              </li>
            ))}
          </ul>
        </>
      )}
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
