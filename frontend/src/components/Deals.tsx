import { useState } from 'react'
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import { api, ApiRequestError } from '../api'
import { formatPrice, timeAgo } from '../format'
import { useT } from '../i18n'
import type { DealOffer, Listing } from '../types'
import { Avatar, Button, ErrorBox, Input, TextArea } from './ui'

/** "4.6 ★ (12)" or "New" for someone without ratings yet. */
export function TrustBadge({ average, count }: { average: number | null; count: number }) {
  const t = useT()
  if (!count || average == null) return <span className="whitespace-nowrap rounded-full bg-line/70 px-2 py-0.5 text-xs font-semibold text-muted">{t('New')}</span>
  return (
    <span className="inline-flex items-center gap-1 whitespace-nowrap rounded-full bg-accent-soft px-2 py-0.5 text-xs font-bold text-[#8a5a00]"
      title={t(count === 1 ? '1 rating' : '{count} ratings', { count })}>
      ★ {average.toFixed(1)} <span className="font-medium">({count})</span>
    </span>
  )
}

export function Stars({ value, onPick, size = 28 }: { value: number; onPick?: (n: number) => void; size?: number }) {
  const t = useT()
  return (
    <div className="flex gap-1" role={onPick ? 'radiogroup' : undefined}>
      {[1, 2, 3, 4, 5].map((n) => (
        <button key={n} type="button" disabled={!onPick} onClick={() => onPick?.(n)} aria-label={t('{n} stars', { n })}
          style={{ fontSize: size, lineHeight: 1 }}
          className={`${n <= value ? 'text-accent' : 'text-line'} ${onPick ? 'cursor-pointer' : 'cursor-default'}`}>★</button>
      ))}
    </div>
  )
}

/** Heart button: save the post to the wishlist and get an alert when its price drops. */
export function WatchButton({ listingId }: { listingId: number }) {
  const t = useT()
  const qc = useQueryClient()
  const watching = useQuery({ queryKey: ['watching', listingId], queryFn: () => api.isWatching(listingId) })
  const toggle = useMutation({
    mutationFn: () => (watching.data?.watching ? api.unwatch(listingId) : api.watch(listingId)),
    onSuccess: () => {
      qc.invalidateQueries({ queryKey: ['watching', listingId] })
      qc.invalidateQueries({ queryKey: ['watchlist'] })
    },
  })
  const on = !!watching.data?.watching
  return (
    <button onClick={() => toggle.mutate()} disabled={toggle.isPending || watching.isPending}
      aria-pressed={on} aria-label={on ? t('Remove from saved') : t('Save item')}
      className={`rounded-lg p-2 text-xl leading-none hover:bg-line/50 ${on ? 'text-lost' : 'text-muted'}`}>
      {on ? '♥' : '♡'}
    </button>
  )
}

/** After getting an item: rate the owner once. */
export function RateOwner({ listing }: { listing: Listing }) {
  const t = useT()
  const qc = useQueryClient()
  const [stars, setStars] = useState(0)
  const [comment, setComment] = useState('')
  const mine = useQuery({ queryKey: ['my-rating', listing.id], queryFn: () => api.myRating(listing.id), retry: false })
  const rate = useMutation({
    mutationFn: () => api.rate(listing.id, stars, comment.trim() || undefined),
    onSuccess: () => {
      qc.invalidateQueries({ queryKey: ['my-rating', listing.id] })
      qc.invalidateQueries({ queryKey: ['listing', listing.id] })
    },
  })
  if (mine.isPending) return null
  if (mine.data) {
    return (
      <div className="rounded-2xl border border-line bg-card p-3.5">
        <p className="font-semibold">{t('You rated {name}', { name: listing.ownerName })}</p>
        <div className="mt-1"><Stars value={mine.data.stars} size={22} /></div>
        {mine.data.comment && <p className="mt-1 text-sm text-ink/80">“{mine.data.comment}”</p>}
      </div>
    )
  }
  return (
    <form className="space-y-2.5 rounded-2xl border border-line bg-card p-3.5" onSubmit={(e) => { e.preventDefault(); rate.mutate() }}>
      <p className="font-semibold">{t('How was it with {name}?', { name: listing.ownerName })}</p>
      <p className="text-sm text-muted">{t('Your rating builds their trust score, which everyone sees on their posts.')}</p>
      <Stars value={stars} onPick={setStars} />
      <TextArea value={comment} onChange={(e) => setComment(e.target.value)} rows={2} maxLength={300} placeholder={t('A few words (optional)')} />
      <ErrorBox error={rate.error} />
      <Button type="submit" variant="primary" disabled={!stars} loading={rate.isPending}>{t('Submit rating')}</Button>
    </form>
  )
}

const statusLabel: Record<DealOffer['status'], string> = {
  PENDING: 'Waiting for seller', COUNTERED: 'Seller countered', ACCEPTED: 'Accepted', REJECTED: 'Declined', WITHDRAWN: 'Withdrawn',
}

export function OfferStatusPill({ offer }: { offer: DealOffer }) {
  const t = useT()
  const tone = offer.status === 'ACCEPTED' ? 'bg-ok-soft text-ok' : offer.status === 'COUNTERED' ? 'bg-accent-soft text-[#8a5a00]'
    : offer.status === 'PENDING' ? 'bg-brand-soft text-brand' : 'bg-line text-muted'
  return <span className={`shrink-0 rounded-full px-2 py-0.5 text-xs font-semibold ${tone}`}>{t(statusLabel[offer.status])}</span>
}

function errorText(e: unknown, t: (s: string) => string) {
  if (e instanceof ApiRequestError && e.code === 'LISTING_ALREADY_CLAIMED') return new Error(t('Someone else got there first. This item is no longer available.'))
  return e
}

/** Buyer side: make an offer, see its status, answer a counter offer. */
export function BuyerOffer({ listing }: { listing: Listing }) {
  const t = useT()
  const qc = useQueryClient()
  const [open, setOpen] = useState(false)
  const [amount, setAmount] = useState('')
  const [message, setMessage] = useState('')
  const offers = useQuery({ queryKey: ['offers', listing.id], queryFn: () => api.listingOffers(listing.id), refetchInterval: 20_000 })
  const refresh = () => {
    qc.invalidateQueries({ queryKey: ['offers', listing.id] })
    qc.invalidateQueries({ queryKey: ['listing', listing.id] })
    qc.invalidateQueries({ queryKey: ['claim', listing.id] })
  }
  const make = useMutation({
    mutationFn: () => api.makeOffer(listing.id, Number(amount), message.trim() || undefined),
    onSuccess: () => { setOpen(false); setAmount(''); setMessage(''); refresh() },
  })
  const act = useMutation({
    mutationFn: ({ id, action }: { id: number; action: 'accept' | 'reject' | 'withdraw' }) =>
      action === 'accept' ? api.acceptOffer(id) : action === 'reject' ? api.rejectOffer(id) : api.withdrawOffer(id),
    onSuccess: refresh,
  })
  const live = offers.data?.find((o) => o.status === 'PENDING' || o.status === 'COUNTERED')
  const last = live ?? offers.data?.[0]
  const price = listing.price ?? 0

  return (
    <section className="rounded-2xl border border-line bg-card p-3.5">
      <div className="flex items-center justify-between gap-2">
        <div>
          <h3 className="font-semibold">🤝 {t('Make an offer')}</h3>
          <p className="text-sm text-muted">{t('Asking {price}. Offer what you think is fair.', { price: formatPrice(listing.price) })}</p>
        </div>
        {!live && !open && listing.status === 'OPEN' && <Button variant="outline" onClick={() => setOpen(true)}>{t('Offer')}</Button>}
      </div>

      {last && (
        <div className="mt-3 rounded-xl bg-paper p-3 text-sm">
          <div className="flex items-center justify-between gap-2">
            <span>{last.status === 'ACCEPTED' ? t('Agreed price') : t('Your offer')}: <b>{formatPrice(last.status === 'ACCEPTED' ? (last.counterAmount ?? last.amount) : last.amount)}</b></span>
            <OfferStatusPill offer={last} />
          </div>
          {last.status === 'COUNTERED' && (
            <>
              <p className="mt-2">{t('The seller asks for {price}.', { price: formatPrice(last.counterAmount) })}</p>
              <div className="mt-2 flex gap-2">
                <Button variant="outline" className="flex-1" disabled={act.isPending} onClick={() => act.mutate({ id: last.id, action: 'reject' })}>{t('Decline')}</Button>
                <Button variant="accent" className="flex-1" disabled={act.isPending} onClick={() => act.mutate({ id: last.id, action: 'accept' })}>
                  {t('Accept {price}', { price: formatPrice(last.counterAmount) })}
                </Button>
              </div>
            </>
          )}
          {last.status === 'PENDING' && (
            <Button variant="ghost" className="mt-1 -ml-2" disabled={act.isPending} onClick={() => act.mutate({ id: last.id, action: 'withdraw' })}>{t('Withdraw offer')}</Button>
          )}
          {last.status === 'ACCEPTED' && <p className="mt-1 text-ok">{t('Deal! The item is reserved for you. Message the seller to meet up.')}</p>}
        </div>
      )}

      {open && (
        <form className="mt-3 space-y-2.5" onSubmit={(e) => { e.preventDefault(); make.mutate() }}>
          <div className="flex gap-2">
            {[0.8, 0.9].map((f) => (
              <Button key={f} type="button" variant="outline" className="flex-1" onClick={() => setAmount(String(Math.round(price * f)))}>
                {formatPrice(Math.round(price * f))}
              </Button>
            ))}
          </div>
          <Input type="number" inputMode="numeric" min={1} max={price - 1} required value={amount}
            onChange={(e) => setAmount(e.target.value)} placeholder={t('Your price in ₹')} aria-label={t('Your price in ₹')} />
          <TextArea value={message} onChange={(e) => setMessage(e.target.value)} rows={2} maxLength={200} placeholder={t('Message to the seller (optional)')} />
          <ErrorBox error={make.error} />
          <div className="flex gap-2">
            <Button type="button" variant="outline" className="flex-1" onClick={() => setOpen(false)}>{t('Cancel')}</Button>
            <Button type="submit" variant="accent" className="flex-1" loading={make.isPending}>{t('Send offer')}</Button>
          </div>
        </form>
      )}
      <ErrorBox error={errorText(act.error, t)} />
    </section>
  )
}

/** Seller side: every offer on the item, with accept, counter and decline. */
export function SellerOffers({ listing }: { listing: Listing }) {
  const t = useT()
  const qc = useQueryClient()
  const [countering, setCountering] = useState<number | null>(null)
  const [counter, setCounter] = useState('')
  const offers = useQuery({ queryKey: ['offers', listing.id], queryFn: () => api.listingOffers(listing.id), refetchInterval: 20_000 })
  const act = useMutation({
    mutationFn: ({ id, action, amount }: { id: number; action: 'accept' | 'reject' | 'counter'; amount?: number }) =>
      action === 'accept' ? api.acceptOffer(id) : action === 'reject' ? api.rejectOffer(id) : api.counterOffer(id, amount!),
    onSuccess: () => {
      setCountering(null)
      qc.invalidateQueries({ queryKey: ['offers', listing.id] })
      qc.invalidateQueries({ queryKey: ['listing', listing.id] })
      qc.invalidateQueries({ queryKey: ['claim', listing.id] })
    },
  })
  const list = offers.data ?? []
  if (!list.length) return null
  return (
    <section className="rounded-2xl border border-line bg-card p-3.5">
      <h3 className="font-semibold">🤝 {t('Offers')} <span className="text-muted">({list.length})</span></h3>
      <ul className="mt-3 space-y-2">
        {list.map((o) => (
          <li key={o.id} className="rounded-xl border border-line p-3">
            <div className="flex items-center gap-2.5">
              <Avatar name={o.buyerName} size={32} />
              <div className="min-w-0 flex-1">
                <p className="truncate font-semibold">{o.buyerName} · {formatPrice(o.amount)}</p>
                <p className="text-xs text-muted">{timeAgo(o.createdAt)}{o.counterAmount ? ` · ${t('you asked {price}', { price: formatPrice(o.counterAmount) })}` : ''}</p>
              </div>
              <OfferStatusPill offer={o} />
            </div>
            {o.message && <p className="mt-2 rounded-lg bg-paper px-3 py-2 text-sm">“{o.message}”</p>}
            {o.status === 'PENDING' && listing.status === 'OPEN' && (countering === o.id ? (
              <form className="mt-2.5 flex gap-2" onSubmit={(e) => { e.preventDefault(); act.mutate({ id: o.id, action: 'counter', amount: Number(counter) }) }}>
                <Input type="number" min={o.amount + 1} max={listing.price ?? undefined} required value={counter} onChange={(e) => setCounter(e.target.value)}
                  placeholder={t('Your price in ₹')} aria-label={t('Counter price')} />
                <Button type="submit" variant="primary" disabled={act.isPending}>{t('Send')}</Button>
              </form>
            ) : (
              <div className="mt-2.5 flex gap-2">
                <Button variant="outline" className="flex-1" disabled={act.isPending} onClick={() => act.mutate({ id: o.id, action: 'reject' })}>{t('Decline')}</Button>
                <Button variant="outline" className="flex-1" disabled={act.isPending} onClick={() => { setCountering(o.id); setCounter(String(Math.round((o.amount + (listing.price ?? o.amount)) / 2))) }}>{t('Counter')}</Button>
                <Button variant="primary" className="flex-1" disabled={act.isPending} onClick={() => act.mutate({ id: o.id, action: 'accept' })}>{t('Accept')}</Button>
              </div>
            ))}
          </li>
        ))}
      </ul>
      <ErrorBox error={errorText(act.error, t)} />
    </section>
  )
}
