import { Link } from 'react-router'
import type { Listing } from '../types'
import { formatPrice, timeAgo } from '../format'
import { PinIcon } from './icons'
import { StatusBadge, TypeBadge } from './ui'
import { Placeholder } from './Placeholder'

export function ListingCard({ listing }: { listing: Listing }) {
  const cover = listing.imageUrls[0]
  return (
    <Link
      to={`/listings/${listing.id}`}
      className="group block overflow-hidden rounded-2xl border border-line bg-card transition hover:-translate-y-0.5 hover:shadow-[0_8px_24px_-12px_rgba(15,61,62,0.35)]"
    >
      <div className="relative aspect-[4/3] overflow-hidden bg-paper">
        {cover
          ? <img src={cover} alt="" className="h-full w-full object-cover transition group-hover:scale-[1.03]" loading="lazy" />
          : <Placeholder listing={listing} />}
        <div className="absolute left-2 top-2"><TypeBadge type={listing.type} kind={listing.kind} /></div>
        {listing.status !== 'OPEN' && <div className="absolute right-2 top-2"><StatusBadge status={listing.status} /></div>}
      </div>
      <div className="p-3">
        <div className="flex items-start justify-between gap-2">
          <h3 className="line-clamp-2 text-[15px] font-semibold leading-snug">{listing.title}</h3>
          {listing.type === 'SALE' && <span className="shrink-0 font-bold text-brand">{formatPrice(listing.price)}</span>}
        </div>
        <div className="mt-1.5 flex items-center gap-1 text-xs text-muted">
          {listing.locationText && <><PinIcon width={13} height={13} /><span className="truncate">{listing.locationText}</span><span>·</span></>}
          <span className="shrink-0">{timeAgo(listing.createdAt)}</span>
        </div>
      </div>
    </Link>
  )
}
