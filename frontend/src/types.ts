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
  emailAlerts: boolean
  /** Average stars from people who got an item from this user (null before the first rating). */
  ratingAverage: number | null
  ratingCount: number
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
  /** Hidden by moderation; only the owner and moderators still see it. */
  hidden: boolean
  /** When the owner will be emailed a match update (null = no reminder). */
  matchEmailAt: string | null
  /** The owner's trust score: average stars and how many ratings. */
  ownerRating: number | null
  ownerRatingCount: number
  imageUrls: string[]
}

export interface Page<T> {
  content: T[]
  page: number
  size: number
  totalElements: number
  totalPages: number
  /** Search only: the query with typos fixed, when the server corrected it. */
  correctedQuery?: string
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
  | 'CLAIM_REQUESTED' | 'CLAIM_APPROVED' | 'CLAIM_REJECTED' | 'LISTING_EXPIRED' | 'IMAGE_REJECTED' | 'SAVED_SEARCH_HIT'
  | 'PRICE_DROP' | 'OFFER_RECEIVED' | 'OFFER_COUNTERED' | 'OFFER_ACCEPTED' | 'OFFER_REJECTED' | 'NEW_RATING'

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

export interface Offer {
  store: string | null
  title: string | null
  price: number
  url: string
  thumbnail: string | null
}

export interface PriceComparison {
  query: string
  campusPrice: number | null
  offers: Offer[]
  cheapestOnline: Offer | null
  /** Cheapest online price minus campus price: positive means the campus deal is cheaper. */
  savings: number | null
  storeLinks: { store: string; url: string }[]
  livePrices: boolean
  fetchedAt: string
}

export type ReportReason = 'SCAM' | 'FAKE' | 'OFFENSIVE' | 'PROHIBITED' | 'OTHER'
export type ModerationAction = 'DISMISS' | 'REMOVE' | 'BAN_OWNER'

export interface ModerationCase {
  listingId: number
  title: string
  description: string
  listingStatus: ListingStatus
  hidden: boolean
  ownerId: number
  ownerName: string
  ownerBanned: boolean
  reports: { reportId: number; reporterName: string; reason: ReportReason; details: string | null; createdAt: string }[]
}

export type DealStatus = 'PENDING' | 'COUNTERED' | 'ACCEPTED' | 'REJECTED' | 'WITHDRAWN'

/** A price offer from a buyer on a sale item ("Make an offer"). */
export interface DealOffer {
  id: number
  listingId: number
  listingTitle: string
  listingPrice: number
  buyerId: number
  buyerName: string
  amount: number
  counterAmount: number | null
  message: string | null
  status: DealStatus
  createdAt: string
  updatedAt: string
}

export interface RatingItem {
  id: number
  stars: number
  comment: string | null
  raterName: string
  listingId: number
  listingTitle: string
  createdAt: string
}

export interface TrustProfile {
  userId: number
  name: string
  average: number | null
  count: number
  recent: RatingItem[]
}

export interface SavedSearch {
  id: number
  q: string | null
  type: ListingType | null
  categoryId: number | null
  maxPrice: number | null
  createdAt: string
}

export interface WatchedItem {
  listing: Listing
  priceWhenSaved: number | null
  priceDropped: boolean
  savedAt: string
}

export interface AuditEntry {
  id: number
  adminId: number
  adminName: string
  action: string
  targetType: 'LISTING' | 'USER'
  targetId: number
  details: string | null
  createdAt: string
}
