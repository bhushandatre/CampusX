import type {
  AuditEntry, Category, Claim, Conversation, CursorPage, DealOffer, Listing, ListingStatus, ListingType, LostFoundKind,
  Match, Message, ModerationAction, ModerationCase, Notification, Page, PriceComparison, RatingItem, ReportReason,
  SavedSearch, Tokens, TrustProfile, UploadUrl, User, WatchedItem,
} from './types'

/** Error thrown for any non-2xx response, carrying the API's {code, message, fieldErrors}. */
export class ApiRequestError extends Error {
  status: number
  code: string
  fieldErrors?: Record<string, string>

  constructor(status: number, code: string, message: string, fieldErrors?: Record<string, string>) {
    super(message)
    this.status = status
    this.code = code
    this.fieldErrors = fieldErrors
  }
}

const TOKENS_KEY = 'campusx.tokens'

export const tokenStore = {
  get(): Tokens | null {
    const raw = localStorage.getItem(TOKENS_KEY)
    return raw ? (JSON.parse(raw) as Tokens) : null
  },
  set(tokens: Tokens) {
    localStorage.setItem(TOKENS_KEY, JSON.stringify(tokens))
  },
  clear() {
    localStorage.removeItem(TOKENS_KEY)
  },
}

/** Called when the session cannot be refreshed; AuthProvider sets it to log the user out. */
let onSessionExpired: () => void = () => {}
export function setSessionExpiredHandler(handler: () => void) {
  onSessionExpired = handler
}

// One refresh at a time: parallel 401s all wait for the same refresh call.
let refreshing: Promise<boolean> | null = null

async function refreshTokens(): Promise<boolean> {
  const current = tokenStore.get()
  if (!current) return false
  refreshing ??= fetch('/api/v1/auth/refresh', {
    method: 'POST',
    headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify({ refreshToken: current.refreshToken }),
  })
    .then(async (res) => {
      if (!res.ok) return false
      tokenStore.set((await res.json()) as Tokens)
      return true
    })
    .catch(() => false)
    .finally(() => {
      refreshing = null
    })
  return refreshing
}

async function request<T>(method: string, path: string, body?: unknown, retry = true): Promise<T> {
  const tokens = tokenStore.get()
  const headers: Record<string, string> = {}
  if (body !== undefined) headers['Content-Type'] = 'application/json'
  if (tokens && !path.startsWith('/auth/')) headers.Authorization = `Bearer ${tokens.accessToken}`

  const res = await fetch(`/api/v1${path}`, {
    method,
    headers,
    body: body === undefined ? undefined : JSON.stringify(body),
  })

  // Access token lives 15 minutes: on 401 refresh once and replay the request.
  if (res.status === 401 && tokens && retry && !path.startsWith('/auth/')) {
    if (await refreshTokens()) return request<T>(method, path, body, false)
    tokenStore.clear()
    onSessionExpired()
  }

  if (!res.ok) {
    let code = 'HTTP_' + res.status
    let message = res.status === 429 ? 'Too many requests, slow down a little.' : 'Something went wrong'
    let fieldErrors: Record<string, string> | undefined
    try {
      const err = await res.json()
      code = err.code ?? code
      message = err.message ?? message
      fieldErrors = err.fieldErrors
    } catch {
      /* body was not JSON */
    }
    throw new ApiRequestError(res.status, code, message, fieldErrors)
  }
  // 202/204 (and any empty body) carry no JSON
  const text = await res.text()
  return (text ? JSON.parse(text) : undefined) as T
}

const enc = encodeURIComponent

export interface SearchParams {
  type?: ListingType
  kind?: LostFoundKind
  categoryId?: number
  minPrice?: number
  maxPrice?: number
  status?: ListingStatus
  q?: string
  ownerId?: number
  page?: number
  size?: number
}

export interface ListingInput {
  type: ListingType
  kind?: LostFoundKind | null
  title: string
  description: string
  categoryId: number
  price?: number | null
  locationText?: string | null
  verificationQuestion?: string | null
}

export const api = {
  register: (email: string, password: string, name: string) =>
    request<User>('POST', '/auth/register', { email, password, name }),
  login: (email: string, password: string) => request<Tokens>('POST', '/auth/login', { email, password }),
  logout: (refreshToken: string) => request<void>('POST', '/auth/logout', { refreshToken }),
  me: () => request<User>('GET', '/users/me'),
  updatePreferences: (emailAlerts: boolean) => request<User>('PATCH', '/users/me', { emailAlerts }),
  verifyEmail: (token: string) => request<Tokens>('POST', '/auth/verify-email', { token }),
  resendVerification: (email: string) => request<void>('POST', '/auth/resend-verification', { email }),
  forgotPassword: (email: string) => request<void>('POST', '/auth/forgot-password', { email }),
  resetPassword: (token: string, newPassword: string) =>
    request<void>('POST', '/auth/reset-password', { token, newPassword }),
  report: (id: number, reason: ReportReason, details?: string) =>
    request<void>('POST', `/listings/${id}/report`, { reason, details }),
  adminReports: () => request<ModerationCase[]>('GET', '/admin/reports'),
  moderate: (id: number, action: ModerationAction) => request<void>('POST', `/admin/listings/${id}/moderate`, { action }),
  setReminder: (id: number, days: number | null) =>
    request<{ matchEmailAt: string | null }>('PUT', `/listings/${id}/match-reminder`, { days }),
  priceCompareListing: (id: number) => request<PriceComparison>('GET', `/listings/${id}/price-compare`),
  priceCompare: (q: string) => request<PriceComparison>('GET', `/price-compare?q=${encodeURIComponent(q)}`),

  categories: () => request<Category[]>('GET', '/categories'),
  searchListings: (p: SearchParams) => {
    const qs = new URLSearchParams()
    Object.entries(p).forEach(([k, v]) => {
      if (v !== undefined && v !== null && v !== '') qs.set(k, String(v))
    })
    return request<Page<Listing>>('GET', `/listings?${qs}`)
  },
  listing: (id: number) => request<Listing>('GET', `/listings/${id}`),
  createListing: (input: ListingInput) => request<Listing>('POST', '/listings', input),
  updateListing: (id: number, version: number, input: Partial<ListingInput>) =>
    request<Listing>('PATCH', `/listings/${id}`, { version, ...input }),
  closeListing: (id: number) => request<Listing>('POST', `/listings/${id}/close`),
  claim: (id: number, answer?: string) => request<Claim>('POST', `/listings/${id}/claim`, answer ? { answer } : undefined),
  claimRequests: (id: number) => request<Claim[]>('GET', `/listings/${id}/claims`),
  approveClaim: (id: number, claimId: number) => request<Claim>('POST', `/listings/${id}/claims/${claimId}/approve`),
  rejectClaim: (id: number, claimId: number) => request<Claim>('POST', `/listings/${id}/claims/${claimId}/reject`),
  getClaim: (id: number) => request<Claim>('GET', `/listings/${id}/claim`),
  withdrawClaim: (id: number) => request<Claim>('DELETE', `/listings/${id}/claim`),
  matches: (id: number) => request<Match[]>('GET', `/listings/${id}/matches`),

  uploadUrl: (id: number, contentType: string, contentLength: number) =>
    request<UploadUrl>('POST', `/listings/${id}/images/upload-url`, { contentType, contentLength }),

  conversations: () => request<Conversation[]>('GET', '/conversations'),
  messages: (conversationId: string, cursor?: string | null) =>
    request<CursorPage<Message>>(
      'GET',
      `/conversations/${enc(conversationId)}/messages?limit=30${cursor ? `&cursor=${enc(cursor)}` : ''}`,
    ),
  sendMessage: (listingId: number, body: string, recipientId?: number) =>
    request<Message>('POST', `/listings/${listingId}/messages`, { body, recipientId }),

  // Make an offer
  makeOffer: (id: number, amount: number, message?: string) =>
    request<DealOffer>('POST', `/listings/${id}/offers`, { amount, message }),
  listingOffers: (id: number) => request<DealOffer[]>('GET', `/listings/${id}/offers`),
  myOffers: () => request<DealOffer[]>('GET', '/offers/mine'),
  counterOffer: (offerId: number, amount: number) => request<DealOffer>('POST', `/offers/${offerId}/counter`, { amount }),
  acceptOffer: (offerId: number) => request<DealOffer>('POST', `/offers/${offerId}/accept`),
  rejectOffer: (offerId: number) => request<DealOffer>('POST', `/offers/${offerId}/reject`),
  withdrawOffer: (offerId: number) => request<DealOffer>('DELETE', `/offers/${offerId}`),

  // Ratings and trust score
  rate: (id: number, stars: number, comment?: string) => request<RatingItem>('POST', `/listings/${id}/rating`, { stars, comment }),
  myRating: (id: number) => request<RatingItem>('GET', `/listings/${id}/rating`),
  trustProfile: (userId: number) => request<TrustProfile>('GET', `/users/${userId}/ratings`),

  // Wishlist and saved searches
  watch: (id: number) => request<void>('PUT', `/listings/${id}/watch`),
  unwatch: (id: number) => request<void>('DELETE', `/listings/${id}/watch`),
  isWatching: (id: number) => request<{ watching: boolean }>('GET', `/listings/${id}/watch`),
  watchlist: () => request<WatchedItem[]>('GET', '/watchlist'),
  savedSearches: () => request<SavedSearch[]>('GET', '/saved-searches'),
  saveSearch: (s: { q?: string; type?: ListingType; categoryId?: number; maxPrice?: number }) =>
    request<SavedSearch>('POST', '/saved-searches', s),
  deleteSavedSearch: (id: number) => request<void>('DELETE', `/saved-searches/${id}`),

  // Push notifications and admin audit log
  pushConfig: () => request<{ publicKey: string; devices: number }>('GET', '/push/config'),
  pushSubscribe: (sub: PushSubscriptionJSON) => request<void>('POST', '/push/subscriptions', sub),
  pushUnsubscribe: (endpoint: string) => request<void>('DELETE', '/push/subscriptions', { endpoint }),
  auditLog: () => request<AuditEntry[]>('GET', '/admin/audit?limit=50'),

  notifications: () => request<CursorPage<Notification>>('GET', '/notifications?limit=50'),
  markRead: (createdAt: string) => request<void>('POST', `/notifications/${enc(createdAt)}/read`),
}

/**
 * Uploads a photo straight to S3 with the pre-signed URL: the file never goes through our server.
 * The Content-Type must match what was signed; the browser sets Content-Length from the file.
 */
export async function uploadImage(listingId: number, file: File) {
  const target = await api.uploadUrl(listingId, file.type, file.size)
  const res = await fetch(target.uploadUrl, {
    method: 'PUT',
    headers: { 'Content-Type': file.type },
    body: file,
  })
  if (!res.ok) throw new ApiRequestError(res.status, 'UPLOAD_FAILED', 'Photo upload failed, try again')
  // Tell the API the bytes are in S3: the image worker makes a thumbnail, checks it and runs photo matching.
  await request<void>('POST', `/listings/${listingId}/images/${target.position}/uploaded`)
}

/** conversationId = listingId#smallerUserId#largerUserId, the same rule as the server. */
export function conversationIdFor(listingId: number, a: number, b: number) {
  return `${listingId}#${Math.min(a, b)}#${Math.max(a, b)}`
}

export function parseConversationId(id: string) {
  const [listingId, a, b] = id.split('#').map(Number)
  return { listingId, a, b }
}
