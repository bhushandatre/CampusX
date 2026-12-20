import { BrowserRouter, Navigate, Route, Routes, useLocation } from 'react-router'
import type { ReactNode } from 'react'
import { useAuth } from './auth'
import { Layout } from './components/Layout'
import { PageSpinner } from './components/ui'
import { AuthPage } from './pages/AuthPage'
import { FeedPage } from './pages/FeedPage'
import { ListingPage } from './pages/ListingPage'
import { ListingFormPage } from './pages/ListingFormPage'
import { InboxPage } from './pages/InboxPage'
import { ChatPage } from './pages/ChatPage'
import { AlertsPage } from './pages/AlertsPage'
import { ProfilePage } from './pages/ProfilePage'
import { ForgotPasswordPage, ResetPasswordPage, VerifyEmailPage } from './pages/AccountPages'
import { AdminPage } from './pages/AdminPage'
import { ComparePage } from './pages/ComparePage'
import { MyOffersPage, SavedItemsPage, SavedSearchesPage, TrustPage } from './pages/CollectionsPages'

function RequireAuth({ children }: { children: ReactNode }) {
  const { user, loading } = useAuth()
  const location = useLocation()
  if (loading) return <PageSpinner />
  if (!user) return <Navigate to="/login" replace state={{ from: location.pathname }} />
  return children
}

export function App() {
  return (
    <BrowserRouter>
      <Routes>
        <Route path="/login" element={<AuthPage mode="login" />} />
        <Route path="/register" element={<AuthPage mode="register" />} />
        <Route path="/verify" element={<VerifyEmailPage />} />
        <Route path="/forgot-password" element={<ForgotPasswordPage />} />
        <Route path="/reset-password" element={<ResetPasswordPage />} />
        <Route element={<RequireAuth><Layout /></RequireAuth>}>
          <Route index element={<FeedPage />} />
          <Route path="/new" element={<ListingFormPage />} />
          <Route path="/listings/:id" element={<ListingPage />} />
          <Route path="/listings/:id/edit" element={<ListingFormPage />} />
          <Route path="/inbox" element={<InboxPage />} />
          <Route path="/chat/:id" element={<ChatPage />} />
          <Route path="/alerts" element={<AlertsPage />} />
          <Route path="/me" element={<ProfilePage />} />
          <Route path="/compare" element={<ComparePage />} />
          <Route path="/admin" element={<AdminPage />} />
          <Route path="/saved" element={<SavedItemsPage />} />
          <Route path="/searches" element={<SavedSearchesPage />} />
          <Route path="/offers" element={<MyOffersPage />} />
          <Route path="/users/:id" element={<TrustPage />} />
        </Route>
        <Route path="*" element={<Navigate to="/" replace />} />
      </Routes>
    </BrowserRouter>
  )
}
