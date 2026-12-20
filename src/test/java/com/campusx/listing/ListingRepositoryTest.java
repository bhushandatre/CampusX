package com.campusx.listing;

import com.campusx.listing.dto.ListingSearchCriteria;
import com.campusx.support.TestcontainersConfig;
import com.campusx.user.Role;
import com.campusx.user.User;
import com.campusx.user.UserRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import org.springframework.context.annotation.Import;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.orm.ObjectOptimisticLockingFailureException;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Repository slice test: only JPA beans load, against a real MySQL (Testcontainers), with the
 * real Flyway schema. Not wrapped in a test transaction (NOT_SUPPORTED) so that the optimistic
 * lock test can use separate, real transactions.
 */
@DataJpaTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Import(TestcontainersConfig.class)
@Transactional(propagation = Propagation.NOT_SUPPORTED)
class ListingRepositoryTest {

    @Autowired
    ListingRepository listings;
    @Autowired
    UserRepository users;
    @Autowired
    CategoryRepository categories;
    @Autowired
    PlatformTransactionManager txManager;

    private User owner;
    private String tag;

    @BeforeEach
    void setUp() {
        owner = users.save(new User("repo" + System.nanoTime() + "@campus.edu", "h", "Owner", Role.USER));
        tag = "t" + System.nanoTime();   // unique word so each test only sees its own rows
    }

    private Listing save(ListingType type, String title, long categoryId, String price, Instant createdAt) {
        Category category = categories.findById(categoryId).orElseThrow();
        Listing l = new Listing(owner, type, type == ListingType.LOST_FOUND ? LostFoundKind.LOST : null, title + " " + tag, "desc", category,
                price == null ? null : new BigDecimal(price), null);
        ReflectionTestUtils.setField(l, "createdAt", createdAt);
        return listings.save(l);
    }

    private Page<Listing> search(ListingSearchCriteria c, int page, int size) {
        // tag is always part of q, so results are limited to this test's rows
        return listings.findAll(ListingSpecifications.from(c), PageRequest.of(page, size, ListingService.NEWEST_FIRST));
    }

    @Test
    void filtersByTypeCategoryAndPriceRange() {
        Instant now = Instant.now();
        save(ListingType.SALE, "Cheap book", 2, "100", now);
        save(ListingType.SALE, "Pricey book", 2, "900", now);
        save(ListingType.SALE, "Phone", 1, "300", now);
        save(ListingType.LOST_FOUND, "Lost book", 2, null, now);

        var result = search(new ListingSearchCriteria(ListingType.SALE, null, 2L, new BigDecimal("50"),
                new BigDecimal("500"), ListingStatus.OPEN, tag, null), 0, 10);

        assertThat(result.getContent()).extracting(Listing::getTitle).containsExactly("Cheap book " + tag);
    }

    @Test
    void keywordMatchesTitleOrDescriptionCaseInsensitive() {
        Instant now = Instant.now();
        save(ListingType.SALE, "Hero CYCLE", 3, "2000", now);
        save(ListingType.SALE, "Lamp", 6, "200", now);

        var result = search(new ListingSearchCriteria(null, null, null, null, null, null, "cycle " + tag, null), 0, 10);
        assertThat(result.getContent()).extracting(Listing::getTitle).containsExactly("Hero CYCLE " + tag);
    }

    @Test
    void paginatesNewestFirst() {
        Instant base = Instant.parse("2027-01-01T00:00:00Z");
        for (int i = 0; i < 5; i++) {
            save(ListingType.SALE, "Item" + i, 6, "10", base.plusSeconds(i));
        }
        var criteria = new ListingSearchCriteria(null, null, null, null, null, null, tag, null);

        Page<Listing> first = search(criteria, 0, 2);
        Page<Listing> last = search(criteria, 2, 2);

        assertThat(first.getTotalElements()).isEqualTo(5);
        assertThat(first.getTotalPages()).isEqualTo(3);
        assertThat(first.getContent()).extracting(Listing::getTitle)
                .containsExactly("Item4 " + tag, "Item3 " + tag);
        assertThat(last.getContent()).extracting(Listing::getTitle).containsExactly("Item0 " + tag);
    }

    @Test
    void staleCopyFailsWithOptimisticLockException() {
        TransactionTemplate tx = new TransactionTemplate(txManager);
        Long id = save(ListingType.SALE, "Desk", 6, "500", Instant.now()).getId();

        // Two "users" load the same row at version 0
        Listing aliceCopy = tx.execute(s -> listings.findById(id).orElseThrow());
        Listing bobCopy = tx.execute(s -> listings.findById(id).orElseThrow());

        // Alice saves first: version becomes 1
        tx.executeWithoutResult(s -> {
            aliceCopy.updateDetails("Desk (Alice)", null, null, null, null);
            listings.saveAndFlush(aliceCopy);
        });

        // Bob saves his stale version-0 copy: rejected
        bobCopy.updateDetails("Desk (Bob)", null, null, null, null);
        assertThatThrownBy(() -> tx.executeWithoutResult(s -> listings.saveAndFlush(bobCopy)))
                .isInstanceOf(ObjectOptimisticLockingFailureException.class);

        Listing current = listings.findById(id).orElseThrow();
        assertThat(current.getTitle()).isEqualTo("Desk (Alice)");
        assertThat(current.getVersion()).isEqualTo(1);
    }

    @Test
    void filtersByOwner() {
        save(ListingType.SALE, "Mine", 6, "10", Instant.now());
        User other = users.save(new User("other" + System.nanoTime() + "@campus.edu", "h", "Other", Role.USER));
        Listing theirs = new Listing(other, ListingType.SALE, null, "Theirs " + tag, "desc", categories.findById(6L).orElseThrow(),
                new BigDecimal("10"), null);
        listings.save(theirs);

        var result = search(new ListingSearchCriteria(null, null, null, null, null, null, tag, owner.getId()), 0, 10);
        assertThat(result.getContent()).extracting(Listing::getTitle).containsExactly("Mine " + tag);
    }

    @Test
    void seededCategoriesExist() {
        assertThat(categories.findAll()).extracting(Category::getName)
                .containsAll(List.of("Electronics", "Books", "Cycles", "ID cards", "Clothing", "Other"));
    }
}
