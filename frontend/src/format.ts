const rupees = new Intl.NumberFormat('en-IN', { style: 'currency', currency: 'INR', maximumFractionDigits: 0 })

export function formatPrice(price: number | null) {
  return price == null ? '' : rupees.format(price)
}

/** "just now", "5m", "3h", "2d", or a date for older items. */
export function timeAgo(iso: string) {
  const t = new Date(iso.split('#')[0].split('_')[0]).getTime()
  const s = Math.max(0, (Date.now() - t) / 1000)
  const hindi = document.documentElement.lang === 'hi'
  if (s < 60) return hindi ? 'अभी' : 'just now'
  if (s < 3600) return hindi ? `${Math.floor(s / 60)} मिनट पहले` : `${Math.floor(s / 60)}m ago`
  if (s < 86400) return hindi ? `${Math.floor(s / 3600)} घंटे पहले` : `${Math.floor(s / 3600)}h ago`
  if (s < 7 * 86400) return hindi ? `${Math.floor(s / 86400)} दिन पहले` : `${Math.floor(s / 86400)}d ago`
  return new Date(t).toLocaleDateString('en-IN', { day: 'numeric', month: 'short' })
}

export function clockTime(iso: string) {
  return new Date(iso.split('#')[0]).toLocaleTimeString('en-IN', { hour: 'numeric', minute: '2-digit' })
}

export function initials(name: string | null | undefined) {
  if (!name) return '?'
  return name.split(/\s+/).filter(Boolean).slice(0, 2).map((p) => p[0]!.toUpperCase()).join('')
}
