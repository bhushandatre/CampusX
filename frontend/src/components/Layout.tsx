import { NavLink, Outlet, useLocation } from 'react-router'
import { useQuery } from '@tanstack/react-query'
import { api } from '../api'
import { useRealtime } from '../realtime'
import { BellIcon, ChatIcon, HomeIcon, PlusIcon, UserIcon } from './icons'
import { useT } from '../i18n'

/** App shell: content area plus a bottom tab bar on phones, a side rail on wide screens. */
export function Layout() {
  const t = useT()
  const { pathname } = useLocation()
  useRealtime(true)
  const { data } = useQuery({
    queryKey: ['notifications'],
    queryFn: api.notifications,
    refetchInterval: 15_000,
  })
  const unread = data?.items.filter((n) => !n.read).length ?? 0
  // Detail and chat screens have their own bottom bar (action button / message box) and a back button.
  const hideNav = pathname.startsWith('/chat/') || pathname.startsWith('/listings/')

  return (
    <div className="mx-auto min-h-screen max-w-5xl md:flex">
      <nav className="sticky top-0 hidden h-screen w-56 shrink-0 flex-col gap-1 border-r border-line px-3 py-6 md:flex">
        <Brand />
        <div className="mt-6 flex flex-col gap-1">
          <RailLink to="/" icon={<HomeIcon />} label={t('Browse')} end />
          <RailLink to="/new" icon={<PlusIcon />} label={t('Post')} />
          <RailLink to="/inbox" icon={<ChatIcon />} label={t('Messages')} />
          <RailLink to="/alerts" icon={<BellIcon />} label={t('Alerts')} badge={unread} />
          <RailLink to="/me" icon={<UserIcon />} label={t('Profile')} />
        </div>
      </nav>

      <main className={`min-w-0 flex-1 ${hideNav ? '' : 'pb-24 md:pb-8'}`}>
        <Outlet />
      </main>

      {!hideNav && (
        <nav className="pb-safe fixed inset-x-0 bottom-0 z-20 border-t border-line bg-card/95 backdrop-blur md:hidden">
          <div className="mx-auto flex max-w-md items-end justify-around px-2 pt-1.5">
            <TabLink to="/" icon={<HomeIcon />} label={t('Browse')} end />
            <TabLink to="/inbox" icon={<ChatIcon />} label={t('Messages')} />
            <NavLink to="/new" className="-mt-5 flex flex-col items-center" aria-label={t('Post')}>
              <span className="flex h-13 w-13 items-center justify-center rounded-2xl bg-accent text-ink shadow-[0_6px_16px_-6px_rgba(244,183,64,0.9)]">
                <PlusIcon width={26} height={26} />
              </span>
              <span className="mt-0.5 text-[11px] font-medium text-muted">{t('Post')}</span>
            </NavLink>
            <TabLink to="/alerts" icon={<BellIcon />} label={t('Alerts')} badge={unread} />
            <TabLink to="/me" icon={<UserIcon />} label={t('Profile')} />
          </div>
        </nav>
      )}
    </div>
  )
}

export function Brand() {
  return (
    <div className="flex items-center gap-2 px-2">
      <img src="/icon.svg" alt="" className="h-8 w-8" />
      <span className="text-lg font-extrabold tracking-tight text-brand">CampusX</span>
    </div>
  )
}

function Badge({ count }: { count: number }) {
  if (!count) return null
  return (
    <span className="absolute -right-2 -top-1 min-w-[18px] rounded-full bg-lost px-1 text-center text-[11px] font-bold leading-[18px] text-white">
      {count > 9 ? '9+' : count}
    </span>
  )
}

function TabLink({ to, icon, label, badge = 0, end }: { to: string; icon: React.ReactNode; label: string; badge?: number; end?: boolean }) {
  return (
    <NavLink to={to} end={end} className={({ isActive }) =>
      `flex w-16 flex-col items-center py-1 ${isActive ? 'text-brand' : 'text-muted'}`}>
      <span className="relative">{icon}<Badge count={badge} /></span>
      <span className="mt-0.5 text-[11px] font-medium">{label}</span>
    </NavLink>
  )
}

function RailLink({ to, icon, label, badge = 0, end }: { to: string; icon: React.ReactNode; label: string; badge?: number; end?: boolean }) {
  return (
    <NavLink to={to} end={end} className={({ isActive }) =>
      `flex items-center gap-3 rounded-xl px-3 py-2.5 font-medium ${isActive ? 'bg-brand-soft text-brand' : 'text-muted hover:bg-card'}`}>
      <span className="relative">{icon}<Badge count={badge} /></span>
      {label}
    </NavLink>
  )
}

/** Sticky page header used by every screen. */
export function PageHeader({ title, left, right }: { title: React.ReactNode; left?: React.ReactNode; right?: React.ReactNode }) {
  return (
    <header className="sticky top-0 z-10 flex h-14 items-center gap-2 border-b border-line bg-paper/90 px-4 backdrop-blur">
      {left}
      <h1 className="min-w-0 flex-1 truncate text-lg font-bold">{title}</h1>
      {right}
    </header>
  )
}
