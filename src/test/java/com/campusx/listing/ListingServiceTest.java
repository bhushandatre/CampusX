package com.campusx.listing;

import com.campusx.common.ApiException;
import com.campusx.common.RateLimitProperties;
import com.campusx.common.RateLimiter;
import com.campusx.listing.dto.CreateListingRequest;
import com.campusx.listing.dto.UpdateListingRequest;
import com.campusx.user.Role;
import com.campusx.user.User;
import com.campusx.user.UserRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import org.springframework.test.util.ReflectionTestUtils;

import java.math.BigDecimal;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class ListingServiceTest {

    private ListingRepository listings;
    private CategoryRepository categories;
    private UserRepository users;
    private ListingService service;

    @BeforeEach
    void setUp() {
        listings = mock(ListingRepository.class);
        categories = mock(CategoryRepository.class);
        users = mock(UserRepository.class);
        RateLimiter limiter = mock(RateLimiter.class);
        when(limiter.tryAcquire(any(), anyInt(), any())).thenReturn(true);
        service = new ListingService(mock(com.campusx.search.SearchVocabulary.class), listings, categories, users, new ListingMapperImpl(), mock(ListingCache.class),
                limiter, new RateLimitProperties(100, 10, 120, 2), mock(org.springframework.context.ApplicationEventPublisher.class),
                mock(com.campusx.media.ImageService.class));
    }

    private static User user(long id) {
        User u = new User("u" + id + "@campus.edu", "h", "U" + id, Role.USER);
        ReflectionTestUtils.setField(u, "id", id);
        return u;
    }

    private static Category category() {
        Category c = Mockito.mock(Category.class);
        when(c.getId()).thenReturn(1L);
        when(c.getName()).thenReturn("Books");
        return c;
    }

    private static Listing listing(User owner, ListingType type) {
        Listing l = new Listing(owner, type, type == ListingType.LOST_FOUND ? LostFoundKind.FOUND : null,
                "Title", "Desc", category(),
                type == ListingType.SALE ? new BigDecimal("100") : null, null);
        ReflectionTestUtils.setField(l, "id", 10L);
        return l;
    }

    @Test
    void saleWithoutPriceIsRejected() {
        var req = new CreateListingRequest(ListingType.SALE, null, "Cycle", "Blue cycle", 1L, null, null, null);
        assertThatThrownBy(() -> service.create(1L, req))
                .isInstanceOf(ApiException.class)
                .hasFieldOrPropertyWithValue("code", "PRICE_REQUIRED");
        verify(listings, never()).save(any());
    }

    @Test
    void lostFoundPriceIsDropped() {
        Category c = category();
        when(categories.findById(1L)).thenReturn(Optional.of(c));
        when(users.getReferenceById(1L)).thenReturn(user(1));
        when(listings.save(any(Listing.class))).thenAnswer(inv -> {
            Listing l = inv.getArgument(0);
            ReflectionTestUtils.setField(l, "id", 5L);
            when(listings.findWithDetailsById(5L)).thenReturn(Optional.of(l));
            return l;
        });

        var res = service.create(1L, new CreateListingRequest(ListingType.LOST_FOUND, LostFoundKind.FOUND, "ID card", "Found near library",
                1L, new BigDecimal("50"), "Library", null));

        assertThat(res.price()).isNull();
        assertThat(res.status()).isEqualTo(ListingStatus.OPEN);
        assertThat(res.categoryName()).isEqualTo("Books");
    }

    @Test
    void lostFoundNeedsKind() {
        var req = new CreateListingRequest(ListingType.LOST_FOUND, null, "Wallet", "Brown", 1L, null, null, null);
        assertThatThrownBy(() -> service.create(1L, req)).hasFieldOrPropertyWithValue("code", "KIND_REQUIRED");
    }

    @Test
    void onlyOwnerCanEdit() {
        Listing l = listing(user(1), ListingType.SALE);
        when(listings.findWithDetailsById(10L)).thenReturn(Optional.of(l));
        assertThatThrownBy(() -> service.update(2L, 10L, new UpdateListingRequest(0, "New", null, null, null, null, null)))
                .hasFieldOrPropertyWithValue("code", "NOT_LISTING_OWNER");
    }

    @Test
    void staleVersionIsConflict() {
        Listing l = listing(user(1), ListingType.SALE);
        when(listings.findWithDetailsById(10L)).thenReturn(Optional.of(l));
        assertThatThrownBy(() -> service.update(1L, 10L, new UpdateListingRequest(3, "New", null, null, null, null, null)))
                .hasFieldOrPropertyWithValue("code", "STALE_VERSION");
    }

    @Test
    void closedListingCannotBeClosedAgainOrEdited() {
        Listing l = listing(user(1), ListingType.SALE);
        l.close();
        when(listings.findWithDetailsById(10L)).thenReturn(Optional.of(l));

        assertThatThrownBy(() -> service.close(1L, 10L)).hasFieldOrPropertyWithValue("code", "INVALID_STATUS_TRANSITION");
        assertThatThrownBy(() -> service.update(1L, 10L, new UpdateListingRequest(0, "x", null, null, null, null, null)))
                .hasFieldOrPropertyWithValue("code", "LISTING_CLOSED");
    }

    @Test
    void markTakenDependsOnType() {
        Listing sale = listing(user(1), ListingType.SALE);
        sale.markTaken();
        assertThat(sale.getStatus()).isEqualTo(ListingStatus.RESERVED);

        Listing found = listing(user(1), ListingType.LOST_FOUND);
        found.markTaken();
        assertThat(found.getStatus()).isEqualTo(ListingStatus.CLAIMED);
        assertThatThrownBy(found::markTaken).isInstanceOf(ApiException.class);
    }

    @Test
    void likeWildcardsAreEscaped() {
        assertThat(ListingSpecifications.escapeLike("50%_off\\")).isEqualTo("50\\%\\_off\\\\");
    }
}
