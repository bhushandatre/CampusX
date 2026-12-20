import type { Listing } from '../types'

const emoji: Record<string, string> = {
  Electronics: '💻', Books: '📚', Cycles: '🚲', 'ID cards': '🪪', Clothing: '🧥', Other: '📦',
}

/** Shown when a listing has no photo: a soft tinted panel with the category's emoji. */
export function Placeholder({ listing, large }: { listing: Pick<Listing, 'type' | 'categoryName'>; large?: boolean }) {
  const tint = listing.type === 'SALE' ? 'from-accent-soft to-[#f7e3b5]' : 'from-lost-soft to-[#f3d2c8]'
  return (
    <div className={`flex h-full w-full items-center justify-center bg-gradient-to-br ${tint}`}>
      <span className={large ? 'text-7xl' : 'text-5xl'} aria-hidden>{emoji[listing.categoryName] ?? '📦'}</span>
    </div>
  )
}
