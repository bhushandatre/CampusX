package com.campusx.listing;

import com.campusx.common.ApiException;
import com.campusx.common.PageResponse;
import com.campusx.listing.dto.CategoryResponse;
import com.campusx.listing.dto.CreateListingRequest;
import com.campusx.listing.dto.ListingResponse;
import com.campusx.listing.dto.ListingSearchCriteria;
import com.campusx.listing.dto.UpdateListingRequest;
import com.campusx.user.UserRepository;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.List;

/** Business rules for listings. Every public method is one transaction. */
@Service
public class ListingService {

    static final Sort NEWEST_FIRST = Sort.by(Sort.Order.desc("createdAt"), Sort.Order.desc("id"));

    private final ListingRepository listingRepository;
    private final CategoryRepository categoryRepository;
    private final UserRepository userRepository;
    private final ListingMapper mapper;

    public ListingService(ListingRepository listingRepository, CategoryRepository categoryRepository,
                          UserRepository userRepository, ListingMapper mapper) {
        this.listingRepository = listingRepository;
        this.categoryRepository = categoryRepository;
        this.userRepository = userRepository;
        this.mapper = mapper;
    }

    @Transactional
    public ListingResponse create(Long ownerId, CreateListingRequest req) {
        BigDecimal price = req.price();
        if (req.type() == ListingType.SALE && price == null) {
            throw ApiException.badRequest("PRICE_REQUIRED", "A SALE listing needs a price greater than 0");
        }
        if (req.type() == ListingType.LOST_FOUND) {
            price = null;   // lost and found items are never priced
        }
        Category category = findCategory(req.categoryId());
        Listing listing = new Listing(userRepository.getReferenceById(ownerId), req.type(), req.title().trim(),
                req.description().trim(), category, price, req.locationText());
        Listing saved = listingRepository.save(listing);
        return mapper.toResponse(listingRepository.findWithDetailsById(saved.getId()).orElseThrow());
    }

    @Transactional(readOnly = true)
    public ListingResponse get(Long id) {
        return mapper.toResponse(findWithDetails(id));
    }

    @Transactional(readOnly = true)
    public PageResponse<ListingResponse> search(ListingSearchCriteria criteria, int page, int size) {
        var pageable = PageRequest.of(page, size, NEWEST_FIRST);
        return PageResponse.from(listingRepository.findAll(ListingSpecifications.from(criteria), pageable)
                .map(mapper::toResponse));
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
        listing.updateDetails(trim(req.title()), trim(req.description()), category, req.price(), req.locationText());
        // saveAndFlush runs the UPDATE now, so the version check happens inside this method
        // and the response carries the new version number.
        return mapper.toResponse(listingRepository.saveAndFlush(listing));
    }

    @Transactional
    public ListingResponse close(Long userId, Long id) {
        Listing listing = findOwned(userId, id);
        listing.close();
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
