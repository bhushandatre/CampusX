// Shapes returned by the Spring Boot API (records in com.campusx.*).

export type ListingType = 'LOST_FOUND' | 'SALE'
export type LostFoundKind = 'LOST' | 'FOUND'
export type ListingStatus = 'OPEN' | 'RESERVED' | 'CLAIMED' | 'CLOSED'

export interface ApiError {
  code: string
  message: string
  timestamp: string
  fieldErrors?: Record<string, string>
}

export interface Tokens {
  accessToken: string
  refreshToken: string
  tokenType: string
  expiresIn: number
}

export interface User {
  id: number
  email: string
  name: string
  role: 'USER' | 'ADMIN'
  createdAt: string
}

export interface Category {
  id: number
  name: string
}

export interface Listing {
  id: number
  type: ListingType
  /** LOST or FOUND for lost-and-found posts, null for sale posts. */
  kind: LostFoundKind | null
  title: string
  description: string
  categoryId: number
  categoryName: string
  price: number | null
  status: ListingStatus
  locationText: string | null
  /** FOUND posts: a question only the real owner can answer. */
  verificationQuestion: string | null
  ownerId: number
  ownerName: string
  version: number
  createdAt: string
  updatedAt: string
  imageUrls: string[]
}

export interface Page<T> {
  content: T[]
  page: number
  size: number
  totalElements: number
  totalPages: number
}

export interface CursorPage<T> {
  items: T[]
  nextCursor: string | null
}

export type ClaimStatus = 'PENDING' | 'APPROVED' | 'REJECTED' | 'CANCELLED'

export interface Claim {
  claimId: number
  listingId: number
  claimantId: number
  claimantName: string | null
  status: ClaimStatus
  /** Answer to the finder's question; only the finder and the claimant see it. */
  answer: string | null
  listingStatus: ListingStatus
  createdAt: string
  decidedAt: string | null
}

export interface Message {
  conversationId: string
  sentAt: string
  senderId: number
  body: string
}

export interface Conversation {
  conversationId: string
  listingId: number
  listingTitle: string | null
  otherUserId: number
  otherUserName: string | null
  lastMessageAt: string
  lastMessagePreview: string
}

export type NotificationType = 'LISTING_CLAIMED' | 'LISTING_RESERVED' | 'NEW_MESSAGE' | 'POSSIBLE_MATCH'
  | 'CLAIM_REQUESTED' | 'CLAIM_APPROVED' | 'CLAIM_REJECTED'

/** A post of the opposite kind that probably describes the same item (GET /listings/{id}/matches). */
export interface Match {
  listing: Listing
  score: number
  reasons: string[]
}

export interface Notification {
  createdAt: string
  type: NotificationType
  listingId: number
  text: string
  read: boolean
}

export interface UploadUrl {
  uploadUrl: string
  s3Key: string
  position: number
  expiresAt: string
  requiredHeaders: Record<string, string>
}
