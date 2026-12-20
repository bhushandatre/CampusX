package com.campusx.listing;

import com.campusx.common.ApiException;
import com.campusx.common.PageResponse;
import com.campusx.common.RateLimitProperties;
import com.campusx.common.RateLimiter;
import com.campusx.events.ListingCreatedEvent;
import com.campusx.events.PriceDroppedEvent;
import com.campusx.listing.dto.CategoryResponse;
import com.campusx.listing.dto.CreateListingRequest;
import com.campusx.listing.dto.ListingResponse;
import com.campusx.listing.dto.ListingSearchCriteria;
import com.campusx.listing.dto.UpdateListingRequest;
import com.campusx.media.ImageService;
import com.campusx.search.SearchQuery;
import com.campusx.search.SearchVocabulary;
import com.campusx.user.UserRepository;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Business rules for listings. Every public method is one transaction. */
@Service
public class ListingService {

    static final Sort NEWEST_FIRST = Sort.by(Sort.Order.desc("createdAt"), Sort.Order.desc("id"));
    static final int FEED_PAGE_SIZE = 20;

    private final ListingRepository listingRepository;
    private final CategoryRepository categoryRepository;
    private final UserRepository userRepository;
    private final ListingMapper mapper;
    private final ListingCache cache;
    private final RateLimiter rateLimiter;
    private final RateLimitProperties rateLimits;
    private final ApplicationEventPublisher events;
    private final ImageService imageService;
    private final SearchVocabulary vocabulary;

    public ListingService(SearchVocabulary vocabulary, ListingRepository listingRepository, CategoryRepository categoryRepository,
                          UserRepository userRepository, ListingMapper mapper, ListingCache cache,
                          RateLimiter rateLimiter, RateLimitProperties rateLimits, ApplicationEventPublisher events,
                          ImageService imageService) {
        this.listingRepository = listingRepository;
        this.categoryRepository = categoryRepository;
        this.userRepository = userRepository;
        this.mapper = mapper;
        this.cache = cache;
        this.rateLimiter = rateLimiter;
        this.rateLimits = rateLimits;
        this.events = events;
        this.imageService = imageService;
        this.vocabulary = vocabulary;
    }

    @Transactional
    public ListingResponse create(Long ownerId, CreateListingRequest req) {
        if (!rateLimiter.tryAcquire("rl:user:" + ownerId + ":listings", rateLimits.listingsPerHourPerUser(),
                Duration.ofHours(1))) {
            throw ApiException.tooManyRequests("RATE_LIMITED",
                    "You can create at most " + rateLimits.listingsPerHourPerUser() + " listings per hour");
        }
        BigDecimal price = req.price();
        if (req.type() == ListingType.SALE && price == null) {
            throw ApiException.badRequest("PRICE_REQUIRED", "A SALE listing needs a price greater than 0");
        }
        if (req.type() == ListingType.LOST_FOUND) {
            price = null;   // lost and found items are never priced
            if (req.kind() == null) {
                throw ApiException.badRequest("KIND_REQUIRED", "Say whether you LOST or FOUND this item");
            }
        }
        Category category = findCategory(req.categoryId());
        Listing listing = new Listing(userRepository.getReferenceById(ownerId), req.type(), req.kind(), req.title().trim(),
                req.description().trim(), category, price, req.locationText());
        listing.setVerificationQuestion(req.verificationQuestion());
        Listing saved = listingRepository.save(listing);
        vocabulary.learn(saved.getTitle(), saved.getDescription());
        cache.evictAfterCommit(saved.getId());   // new item must appear in the recent feed
        // Delivered to Kafka by EventPublisher only after this transaction commits.
        events.publishEvent(new ListingCreatedEvent(UUID.randomUUID().toString(), saved.getId(), ownerId,
                saved.getType().name(), saved.getKind() == null ? null : saved.getKind().name(), saved.getTitle(),
                Instant.now()));
        return mapper.toResponse(listingRepository.findWithDetailsById(saved.getId()).orElseThrow());
    }

    /** Cache-aside read of listing detail (key listing:{id}, TTL 10 min). */
    @Transactional(readOnly = true)
    public ListingResponse get(Long id) {
        return cache.getListing(id).orElseGet(() -> {
            // Signed image URLs live 60 min, longer than the 10 min cache TTL, so cached URLs stay valid.
            ListingResponse fresh = ListingResponse.copyWithImageUrls(mapper.toResponse(findWithDetails(id)),
                    imageService.viewUrls(id));
            cache.putListing(fresh);
            return fresh;
        });
    }

    @Transactional(readOnly = true)
    public PageResponse<ListingResponse> search(ListingSearchCriteria criteria, int page, int size) {
        // The home feed (first page, no filters except type) is the hottest query: cache it for 60 s.
        boolean isHomeFeed = page == 0 && size == FEED_PAGE_SIZE
                && new ListingSearchCriteria(null, criteria.kind(), criteria.categoryId(), criteria.minPrice(), criteria.maxPrice(),
                criteria.status(), criteria.q(), criteria.ownerId()).isEmpty();
        if (isHomeFeed) {
            var cached = cache.getRecent(criteria.type());
            if (cached.isPresent()) {
                return cached.get();
            }
        }
        var pageable = PageRequest.of(page, size, NEWEST_FIRST);
        SearchQuery query = vocabulary.parse(criteria.q());
        var found = listingRepository.findAll(ListingSpecifications.from(criteria, query), pageable).map(mapper::toResponse);
        Map<Long, String> covers = imageService.coverUrls(found.getContent().stream().map(ListingResponse::id).toList());
        var result = PageResponse.from(found.map(r -> covers.containsKey(r.id())
                ? ListingResponse.copyWithImageUrls(r, List.of(covers.get(r.id()))) : r))
                .withCorrectedQuery(query.corrected());
        if (isHomeFeed) {
            cache.putRecent(criteria.type(), result);
        }
        return result;
    }

    @Transactional
    public ListingResponse update(Long userId, Long id, UpdateListingRequest req) {
        Listing listing = findOwned(userId, id);
        if (listing.getVersion() != req.version()) {
            throw ApiException.conflict("STALE_VERSION",
                    "Listing was modified since version " + req.version() + "; reload and retry");
        }
        if (req.price() != null && listing.getType() == ListingType.LOST_FOUND) {
            throw ApiException.badRequest("PRICE_NOT_ALLOWED", "LOST_FOUND listings cannot have a price");
        }
        Category category = req.categoryId() == null ? null : findCategory(req.categoryId());
        BigDecimal oldPrice = listing.getPrice();
        listing.updateDetails(trim(req.title()), trim(req.description()), category, req.price(), req.locationText());
        if (req.title() != null || req.description() != null) {
            vocabulary.learn(req.title(), req.description());
        }
        if (req.verificationQuestion() != null) {
            listing.setVerificationQuestion(req.verificationQuestion());
        }
        if (oldPrice != null && req.price() != null && req.price().compareTo(oldPrice) < 0) {
            // Watchers are alerted by a consumer (listing.price-dropped), through the outbox like every event.
            events.publishEvent(new PriceDroppedEvent(UUID.randomUUID().toString(), id, listing.getTitle(), oldPrice,
                    req.price(), Instant.now()));
        }
        cache.evictAfterCommit(id);
        // saveAndFlush runs the UPDATE now, so the version check happens inside this method
        // and the response carries the new version number.
        return mapper.toResponse(listingRepository.saveAndFlush(listing));
    }

    @Transactional
    public ListingResponse close(Long userId, Long id) {
        Listing listing = findOwned(userId, id);
        listing.close();
        cache.evictAfterCommit(id);
        return mapper.toResponse(listingRepository.saveAndFlush(listing));
    }

    @Transactional(readOnly = true)
    public List<CategoryResponse> categories() {
        return categoryRepository.findAll(Sort.by("id")).stream().map(mapper::toResponse).toList();
    }

    private Listing findWithDetails(Long id) {
        return listingRepository.findWithDetailsById(id)
                .orElseThrow(() -> ApiException.notFound("LISTING_NOT_FOUND", "Listing " + id + " not found"));
    }

    private Listing findOwned(Long userId, Long id) {
        Listing listing = findWithDetails(id);
        if (!listing.isOwnedBy(userId)) {
            throw ApiException.forbidden("NOT_LISTING_OWNER", "Only the owner can change this listing");
        }
        return listing;
    }

    private Category findCategory(Long categoryId) {
        return categoryRepository.findById(categoryId)
                .orElseThrow(() -> ApiException.badRequest("UNKNOWN_CATEGORY", "Category " + categoryId + " does not exist"));
    }

    private static String trim(String s) {
        return s == null ? null : s.trim();
    }
}
