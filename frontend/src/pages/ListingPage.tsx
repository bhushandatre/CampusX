import { useState } from 'react'
import { Link, useNavigate, useParams } from 'react-router'
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import { api, ApiRequestError, conversationIdFor } from '../api'
import { useMe } from '../auth'
import { formatPrice, timeAgo } from '../format'
import { PageHeader } from '../components/Layout'
import { Placeholder } from '../components/Placeholder'
import { Avatar, Button, ErrorBox, PageSpinner, StatusBadge, TypeBadge } from '../components/ui'
import { BackIcon, ChatIcon, PinIcon } from '../components/icons'
import { PhotoUploader } from '../components/PhotoUploader'

export function ListingPage() {
  const id = Number(useParams().id)
  const me = useMe()
  const navigate = useNavigate()
  const queryClient = useQueryClient()
  const [photo, setPhoto] = useState(0)
  const [confirmClose, setConfirmClose] = useState(false)

  const listing = useQuery({ queryKey: ['listing', id], queryFn: () => api.listing(id) })
  const l = listing.data
  const isOwner = l?.ownerId === me.id
  const taken = l?.status === 'RESERVED' || l?.status === 'CLAIMED'

  // Owner (or the person who claimed) can see who took it, to arrange the hand-over.
  const claim = useQuery({
    queryKey: ['claim', id],
    queryFn: () => api.getClaim(id),
    enabled: !!l && taken,
    retry: false,
  })

  const refresh = () => {
    queryClient.invalidateQueries({ queryKey: ['listing', id] })
    queryClient.invalidateQueries({ queryKey: ['listings'] })
  }
  const claimMutation = useMutation({ mutationFn: () => api.claim(id), onSuccess: () => { refresh(); claim.refetch() } })
  const closeMutation = useMutation({ mutationFn: () => api.closeListing(id), onSuccess: () => { setConfirmClose(false); refresh() } })

  if (listing.isPending) return <PageSpinner />
  if (listing.isError || !l) return <div className="p-4"><ErrorBox error={listing.error} /></div>

  const back = <button onClick={() => navigate(-1)} className="-ml-2 rounded-lg p-2 hover:bg-line/50" aria-label="Back"><BackIcon /></button>
  const claimedByMe = claim.data?.claimantId === me.id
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
            <div className="flex flex-wrap items-center gap-2"><TypeBadge type={l.type} /><StatusBadge status={l.status} />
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

      {!isOwner && l.status === 'OPEN' && (
        <div className="pb-safe fixed inset-x-0 bottom-0 z-20 border-t border-line bg-card/95 px-4 pt-3 backdrop-blur md:static md:mt-6 md:border-0 md:bg-transparent md:px-4">
          <div className="mx-auto flex max-w-md items-center gap-3 md:max-w-none md:justify-end">
            {l.type === 'SALE' && <span className="text-xl font-bold text-brand md:hidden">{formatPrice(l.price)}</span>}
            <Button variant="accent" className="flex-1 md:flex-none" loading={claimMutation.isPending} onClick={() => claimMutation.mutate()}>
              {actionLabel}
            </Button>
          </div>
        </div>
      )}
    </div>
  )
}
