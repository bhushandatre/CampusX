package com.campusx.listing;

import com.campusx.auth.AuthUser;
import com.campusx.common.PageResponse;
import com.campusx.listing.dto.CategoryResponse;
import com.campusx.listing.dto.CreateListingRequest;
import com.campusx.listing.dto.ListingResponse;
import com.campusx.listing.dto.ListingSearchCriteria;
import com.campusx.listing.dto.UpdateListingRequest;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import com.campusx.common.ApiException;
import com.campusx.user.Role;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.math.BigDecimal;
import java.util.List;

@RestController
@RequestMapping("/api/v1")
// No @Validated needed: Spring MVC validates @Min/@Max on parameters itself and throws
// HandlerMethodValidationException, which GlobalExceptionHandler maps to 400.
@Tag(name = "Listings")
public class ListingController {

    private final ListingService listingService;

    public ListingController(ListingService listingService) {
        this.listingService = listingService;
    }

    @PostMapping("/listings")
    @ResponseStatus(HttpStatus.CREATED)
    public ListingResponse create(@AuthenticationPrincipal AuthUser user, @Valid @RequestBody CreateListingRequest request) {
        return listingService.create(user.id(), request);
    }

    /** GET /listings?type=SALE&categoryId=1&minPrice=100&maxPrice=500&status=OPEN&q=cycle&ownerId=7&page=0&size=20 */
    @GetMapping("/listings")
    public PageResponse<ListingResponse> search(
            @RequestParam(required = false) ListingType type,
            @RequestParam(required = false) LostFoundKind kind,
            @RequestParam(required = false) Long categoryId,
            @RequestParam(required = false) BigDecimal minPrice,
            @RequestParam(required = false) BigDecimal maxPrice,
            @RequestParam(required = false) ListingStatus status,
            @RequestParam(required = false) String q,
            @RequestParam(required = false) Long ownerId,
            @RequestParam(defaultValue = "0") @Min(0) int page,
            @RequestParam(defaultValue = "20") @Min(1) @Max(50) int size) {
        var criteria = new ListingSearchCriteria(type, kind, categoryId, minPrice, maxPrice, status, q, ownerId);
        return listingService.search(criteria, page, size);
    }

    @GetMapping("/listings/{id}")
    public ListingResponse get(@AuthenticationPrincipal AuthUser user, @PathVariable Long id) {
        ListingResponse listing = listingService.get(id);
        // A hidden (moderated) post is only visible to its owner and to moderators.
        if (listing.hidden() && !listing.ownerId().equals(user.id()) && user.role() != Role.ADMIN) {
            throw ApiException.notFound("LISTING_NOT_FOUND", "Listing " + id + " not found");
        }
        return listing;
    }

    @PatchMapping("/listings/{id}")
    public ListingResponse update(@AuthenticationPrincipal AuthUser user, @PathVariable Long id,
                                  @Valid @RequestBody UpdateListingRequest request) {
        return listingService.update(user.id(), id, request);
    }

    @PostMapping("/listings/{id}/close")
    public ListingResponse close(@AuthenticationPrincipal AuthUser user, @PathVariable Long id) {
        return listingService.close(user.id(), id);
    }

    @GetMapping("/categories")
    public List<CategoryResponse> categories() {
        return listingService.categories();
    }
}
