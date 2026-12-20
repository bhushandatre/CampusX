import type { PriceComparison } from '../types'
import { formatPrice } from '../format'

/** Online prices vs the campus price, with "buy" links that open the store. */
export function PriceCompareResult({ data }: { data: PriceComparison }) {
  const savings = data.savings
  return (
    <div className="space-y-3">
      {data.cheapestOnline && data.campusPrice != null && savings != null && (
        <div className={`rounded-xl px-3 py-2.5 text-sm ${savings > 0 ? 'bg-ok-soft text-ok' : 'bg-accent-soft text-[#8a5a00]'}`}>
          {savings > 0
            ? <>Good deal: <b>{formatPrice(savings)}</b> cheaper than the lowest new price online ({formatPrice(data.cheapestOnline.price)} at {data.cheapestOnline.store}).</>
            : <>Online it starts at <b>{formatPrice(data.cheapestOnline.price)}</b> at {data.cheapestOnline.store}, {formatPrice(-savings)} less than this. Try negotiating.</>}
        </div>
      )}
      {data.offers.length > 0 && (
        <ul className="divide-y divide-line overflow-hidden rounded-xl border border-line">
          {data.offers.map((o, i) => (
            <li key={i}>
              <a href={o.url} target="_blank" rel="noopener noreferrer nofollow"
                className="flex items-center gap-3 bg-card p-2.5 hover:bg-paper">
                {o.thumbnail
                  ? <img src={o.thumbnail} alt="" className="h-11 w-11 shrink-0 rounded-lg object-contain" loading="lazy" />
                  : <div className="h-11 w-11 shrink-0 rounded-lg bg-paper" />}
                <div className="min-w-0 flex-1">
                  <p className="truncate text-sm font-semibold">{o.title}</p>
                  <p className="truncate text-xs text-muted">{o.store}</p>
                </div>
                <span className={`shrink-0 font-bold ${o === data.cheapestOnline ? 'text-ok' : 'text-ink'}`}>{formatPrice(o.price)}</span>
                <span className="text-muted" aria-hidden>↗</span>
              </a>
            </li>
          ))}
        </ul>
      )}
      {!data.livePrices && (
        <p className="text-xs text-muted">Live prices are off on this server. Search the stores directly:</p>
      )}
      {data.livePrices && data.offers.length === 0 && (
        <p className="text-xs text-muted">No online prices found for “{data.query}”. Try the stores directly:</p>
      )}
      <div className="flex flex-wrap gap-2">
        {data.storeLinks.map((s) => (
          <a key={s.store} href={s.url} target="_blank" rel="noopener noreferrer nofollow"
            className="rounded-full border border-line bg-card px-3 py-1.5 text-sm font-medium hover:border-brand/40">
            {s.store} ↗
          </a>
        ))}
      </div>
    </div>
  )
}
