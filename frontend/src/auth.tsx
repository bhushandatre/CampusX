import { createContext, useCallback, useContext, useEffect, useMemo, useState, type ReactNode } from 'react'
import { useQueryClient } from '@tanstack/react-query'
import { api, setSessionExpiredHandler, tokenStore } from './api'
import type { Tokens, User } from './types'

interface AuthState {
  user: User | null
  loading: boolean
  login: (email: string, password: string) => Promise<void>
  loginWithTokens: (tokens: Tokens) => Promise<void>
  setUser: (user: User) => void
  logout: () => Promise<void>
}

const AuthContext = createContext<AuthState | null>(null)

export function AuthProvider({ children }: { children: ReactNode }) {
  const [user, setUser] = useState<User | null>(null)
  const [loading, setLoading] = useState(true)
  const queryClient = useQueryClient()

  const reset = useCallback(() => {
    tokenStore.clear()
    setUser(null)
    queryClient.clear()
  }, [queryClient])

  useEffect(() => {
    setSessionExpiredHandler(reset)
    if (!tokenStore.get()) {
      setLoading(false)
      return
    }
    api.me().then(setUser).catch(reset).finally(() => setLoading(false))
  }, [reset])

  const login = useCallback(async (email: string, password: string) => {
    tokenStore.set(await api.login(email, password))
    setUser(await api.me())
  }, [])

  const loginWithTokens = useCallback(async (tokens: Tokens) => {
    tokenStore.set(tokens)
    setUser(await api.me())
  }, [])

  const logout = useCallback(async () => {
    const tokens = tokenStore.get()
    if (tokens) await api.logout(tokens.refreshToken).catch(() => {})
    reset()
  }, [reset])

  const value = useMemo(() => ({ user, loading, login, loginWithTokens, setUser, logout }),
    [user, loading, login, loginWithTokens, logout])
  return <AuthContext.Provider value={value}>{children}</AuthContext.Provider>
}

export function useAuth() {
  const ctx = useContext(AuthContext)
  if (!ctx) throw new Error('useAuth must be used inside AuthProvider')
  return ctx
}

/** The signed-in user; only call this inside routes guarded by RequireAuth. */
export function useMe(): User {
  const { user } = useAuth()
  if (!user) throw new Error('Not signed in')
  return user
}
