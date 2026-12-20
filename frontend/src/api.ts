import type {
  Category, Claim, Conversation, CursorPage, Listing, ListingStatus, ListingType, LostFoundKind, Match, Message,
  Notification, Page, Tokens, UploadUrl, User,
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
  if (res.status === 204) return undefined as T
  return (await res.json()) as T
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
}

/** conversationId = listingId#smallerUserId#largerUserId, the same rule as the server. */
export function conversationIdFor(listingId: number, a: number, b: number) {
  return `${listingId}#${Math.min(a, b)}#${Math.max(a, b)}`
}

export function parseConversationId(id: string) {
  const [listingId, a, b] = id.split('#').map(Number)
  return { listingId, a, b }
}
