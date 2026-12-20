import { useState } from 'react'
import { useInfiniteQuery, useQuery } from '@tanstack/react-query'
import { Link } from 'react-router'
import { api } from '../api'
import { useMe } from '../auth'
import type { ListingType, LostFoundKind } from '../types'
import { ListingCard } from '../components/ListingCard'
import { Button, EmptyState, ErrorBox, PageSpinner } from '../components/ui'
import { SearchIcon } from '../components/icons'
import { useDebounced } from '../useDebounced'

interface Tab { label: string; type?: ListingType; kind?: LostFoundKind }
const tabs: Tab[] = [
  { label: 'Everything' },
  { label: 'Lost', type: 'LOST_FOUND', kind: 'LOST' },
  { label: 'Found', type: 'LOST_FOUND', kind: 'FOUND' },
  { label: 'For sale', type: 'SALE' },
]

export function FeedPage() {
  const me = useMe()
  const [tab, setTab] = useState<Tab>(tabs[0])
  const { type, kind } = tab
  const [categoryId, setCategoryId] = useState<number | undefined>()
  const [q, setQ] = useState('')
  const [showAll, setShowAll] = useState(false)
  const query = useDebounced(q.trim(), 300)

  const categories = useQuery({ queryKey: ['categories'], queryFn: api.categories, staleTime: Infinity })
  const feed = useInfiniteQuery({
    queryKey: ['listings', { type, kind, categoryId, query, showAll }],
    queryFn: ({ pageParam }) => api.searchListings({
      type, kind, categoryId, q: query || undefined, status: showAll ? undefined : 'OPEN', page: pageParam, size: 20,
    }),
    initialPageParam: 0,
    getNextPageParam: (last) => (last.page + 1 < last.totalPages ? last.page + 1 : undefined),
  })
  const items = feed.data?.pages.flatMap((p) => p.content) ?? []
  const firstName = me.name.split(' ')[0]

  return (
    <div>
      <div className="bg-brand px-4 pb-5 pt-6 text-white md:rounded-b-3xl">
        <p className="text-sm text-white/70">Hi {firstName} 👋</p>
        <h1 className="mt-0.5 text-2xl font-extrabold">What are you looking for?</h1>
        <label className="mt-4 flex h-12 items-center gap-2 rounded-2xl bg-white px-3.5 text-ink">
          <SearchIcon className="text-muted" />
          <input
            value={q}
            onChange={(e) => setQ(e.target.value)}
            placeholder="Search calculators, cycles, ID cards…"
            className="h-full flex-1 bg-transparent text-[15px] outline-none placeholder:text-muted/70"
          />
        </label>
        <Link to={q.trim() ? `/compare?q=${encodeURIComponent(q.trim())}` : '/compare'}
          className="mt-3 inline-flex items-center gap-1.5 rounded-full bg-white/10 px-3 py-1.5 text-sm font-medium hover:bg-white/15">
          💸 Compare prices online
        </Link>
      </div>

      <div className="sticky top-0 z-10 space-y-2.5 border-b border-line bg-paper/95 px-4 py-3 backdrop-blur">
        <div className="flex gap-1 rounded-xl bg-line/60 p-1">
          {tabs.map((t) => (
            <button key={t.label} onClick={() => setTab(t)}
              className={`flex-1 rounded-lg py-1.5 text-sm font-semibold transition ${tab.label === t.label ? 'bg-card text-brand shadow-sm' : 'text-muted'}`}>
              {t.label}
            </button>
          ))}
        </div>
        <div className="no-scrollbar -mx-4 flex gap-2 overflow-x-auto px-4">
          <Chip active={categoryId === undefined} onClick={() => setCategoryId(undefined)}>All</Chip>
          {categories.data?.map((c) => (
            <Chip key={c.id} active={categoryId === c.id} onClick={() => setCategoryId(c.id)}>{c.name}</Chip>
          ))}
          <Chip active={showAll} onClick={() => setShowAll(!showAll)}>{showAll ? 'Showing taken too' : 'Available only'}</Chip>
        </div>
      </div>

      <div className="px-4 py-4">
        {feed.isPending ? <PageSpinner /> : feed.isError ? <ErrorBox error={feed.error} /> : items.length === 0 ? (
          <EmptyState
            title={query ? `Nothing matches “${query}”` : 'No listings yet'}
            text="Be the first: post something you found, lost or want to sell."
            action={<Link to="/new"><Button variant="accent">Post a listing</Button></Link>}
          />
        ) : (
          <>
            <div className="grid grid-cols-2 gap-3 sm:grid-cols-3">
              {items.map((l) => <ListingCard key={l.id} listing={l} />)}
            </div>
            {feed.hasNextPage && (
              <div className="mt-5 flex justify-center">
                <Button variant="outline" loading={feed.isFetchingNextPage} onClick={() => feed.fetchNextPage()}>Load more</Button>
              </div>
            )}
          </>
        )}
      </div>
    </div>
  )
}

function Chip({ active, onClick, children }: { active: boolean; onClick: () => void; children: React.ReactNode }) {
  return (
    <button onClick={onClick}
      className={`shrink-0 rounded-full border px-3 py-1.5 text-sm font-medium transition
        ${active ? 'border-brand bg-brand text-white' : 'border-line bg-card text-ink hover:border-brand/40'}`}>
      {children}
    </button>
  )
}
