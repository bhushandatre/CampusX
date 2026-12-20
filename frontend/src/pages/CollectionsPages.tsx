import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import { Link, useNavigate, useParams } from 'react-router'
import { api } from '../api'
import { formatPrice, timeAgo } from '../format'
import { PageHeader } from '../components/Layout'
import { ListingCard } from '../components/ListingCard'
import { OfferStatusPill, Stars, TrustBadge } from '../components/Deals'
import { BackIcon } from '../components/icons'
import { Button, EmptyState, ErrorBox, PageSpinner } from '../components/ui'
import { useT } from '../i18n'

function Back() {
  const navigate = useNavigate()
  return <button onClick={() => navigate(-1)} className="-ml-2 rounded-lg p-2 hover:bg-line/50" aria-label="Back"><BackIcon /></button>
}

/** Wishlist: saved items, with a "price dropped" tag when the seller lowered the price since. */
export function SavedItemsPage() {
  const t = useT()
  const saved = useQuery({ queryKey: ['watchlist'], queryFn: api.watchlist })
  return (
    <div>
      <PageHeader title={t('Saved items')} left={<Back />} />
      <div className="px-4 py-4">
        {saved.isPending ? <PageSpinner /> : saved.isError ? <ErrorBox error={saved.error} /> : saved.data.length === 0 ? (
          <EmptyState title={t('Nothing saved yet')} text={t('Tap ♡ on any post to save it. We alert you when its price drops.')} />
        ) : (
          <div className="grid grid-cols-2 gap-3 sm:grid-cols-3">
            {saved.data.map((w) => (
              <div key={w.listing.id} className="relative">
                <ListingCard listing={w.listing} />
                {w.priceDropped && (
                  <span className="absolute left-2 top-2 rounded-full bg-ok px-2 py-0.5 text-xs font-bold text-white">
                    📉 {t('was {price}', { price: formatPrice(w.priceWhenSaved) })}
                  </span>
                )}
              </div>
            ))}
          </div>
        )}
      </div>
    </div>
  )
}

export function SavedSearchesPage() {
  const t = useT()
  const qc = useQueryClient()
  const searches = useQuery({ queryKey: ['saved-searches'], queryFn: api.savedSearches })
  const categories = useQuery({ queryKey: ['categories'], queryFn: api.categories, staleTime: Infinity })
  const remove = useMutation({
    mutationFn: (id: number) => api.deleteSavedSearch(id),
    onSuccess: () => qc.invalidateQueries({ queryKey: ['saved-searches'] }),
  })
  const categoryName = (id: number | null) => categories.data?.find((c) => c.id === id)?.name
  return (
    <div>
      <PageHeader title={t('Saved searches')} left={<Back />} />
      <div className="space-y-2 px-4 py-4">
        <p className="text-sm text-muted">{t('We alert you when someone posts something that matches. Save one from search on the home screen.')}</p>
        {searches.isPending ? <PageSpinner /> : searches.isError ? <ErrorBox error={searches.error} /> : searches.data.length === 0 ? (
          <EmptyState title={t('No saved searches')} text={t('Search for something, then tap “Alert me about new posts like this”.')}
            action={<Link to="/"><Button variant="accent">{t('Search now')}</Button></Link>} />
        ) : searches.data.map((s) => (
          <div key={s.id} className="flex items-center gap-3 rounded-2xl border border-line bg-card p-3.5">
            <div className="min-w-0 flex-1">
              <p className="truncate font-semibold">🔔 {s.q ?? t('Any words')}</p>
              <p className="text-xs text-muted">
                {[s.type === 'SALE' ? t('For sale') : s.type === 'LOST_FOUND' ? t('Lost & found') : null,
                  s.categoryId ? t(categoryName(s.categoryId) ?? '') : null,
                  s.maxPrice ? t('up to {price}', { price: formatPrice(s.maxPrice) }) : null].filter(Boolean).join(' · ') || t('All posts')}
              </p>
            </div>
            <Button variant="ghost" disabled={remove.isPending} onClick={() => remove.mutate(s.id)}>{t('Delete')}</Button>
          </div>
        ))}
      </div>
    </div>
  )
}

export function MyOffersPage() {
  const t = useT()
  const offers = useQuery({ queryKey: ['my-offers'], queryFn: api.myOffers, refetchInterval: 20_000 })
  return (
    <div>
      <PageHeader title={t('My offers')} left={<Back />} />
      <div className="space-y-2 px-4 py-4">
        {offers.isPending ? <PageSpinner /> : offers.isError ? <ErrorBox error={offers.error} /> : offers.data.length === 0 ? (
          <EmptyState title={t('No offers yet')} text={t('Open any item for sale and tap Offer to suggest your price.')} />
        ) : offers.data.map((o) => (
          <Link key={o.id} to={`/listings/${o.listingId}`} className="flex items-center gap-3 rounded-2xl border border-line bg-card p-3.5 hover:border-brand/40">
            <div className="min-w-0 flex-1">
              <p className="truncate font-semibold">{o.listingTitle}</p>
              <p className="text-xs text-muted">
                {t('You offered {amount} for {price}', { amount: formatPrice(o.amount), price: formatPrice(o.listingPrice) })}
                {o.counterAmount ? ` · ${t('seller asks {price}', { price: formatPrice(o.counterAmount) })}` : ''} · {timeAgo(o.updatedAt)}
              </p>
            </div>
            <OfferStatusPill offer={o} />
          </Link>
        ))}
      </div>
    </div>
  )
}

/** Someone's trust profile: average stars and recent ratings. */
export function TrustPage() {
  const t = useT()
  const userId = Number(useParams().id)
  const profile = useQuery({ queryKey: ['trust', userId], queryFn: () => api.trustProfile(userId) })
  const p = profile.data
  return (
    <div>
      <PageHeader title={p ? p.name : t('Ratings')} left={<Back />} />
      <div className="space-y-3 px-4 py-4">
        {profile.isPending ? <PageSpinner /> : profile.isError || !p ? <ErrorBox error={profile.error} /> : (
          <>
            <div className="flex items-center gap-4 rounded-2xl border border-line bg-card p-4">
              <p className="text-4xl font-extrabold text-brand">{p.average?.toFixed(1) ?? '–'}</p>
              <div>
                <Stars value={Math.round(p.average ?? 0)} size={22} />
                <p className="text-sm text-muted">{t(p.count === 1 ? '1 rating' : '{count} ratings', { count: p.count })} <TrustBadge average={p.average} count={p.count} /></p>
              </div>
            </div>
            {p.recent.length === 0 ? (
              <EmptyState title={t('No ratings yet')} text={t('Ratings come from people who got an item from this person.')} />
            ) : p.recent.map((r) => (
              <div key={r.id} className="rounded-2xl border border-line bg-card p-3.5">
                <div className="flex items-center justify-between gap-2">
                  <Stars value={r.stars} size={18} />
                  <span className="text-xs text-muted">{timeAgo(r.createdAt)}</span>
                </div>
                {r.comment && <p className="mt-1.5">“{r.comment}”</p>}
                <p className="mt-1 text-xs text-muted">{r.raterName} · <Link className="underline" to={`/listings/${r.listingId}`}>{r.listingTitle}</Link></p>
              </div>
            ))}
          </>
        )}
      </div>
    </div>
  )
}
