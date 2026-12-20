package com.campusx.matching;

import com.campusx.listing.Category;
import com.campusx.listing.Listing;
import com.campusx.listing.ListingType;
import com.campusx.listing.LostFoundKind;
import com.campusx.user.Role;
import com.campusx.user.User;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.Duration;
import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class MatchScorerTest {

    private static final Instant T0 = Instant.parse("2027-01-20T10:00:00Z");
    private final MatchScorer scorer = new MatchScorer();

    private static Category category(long id) {
        Category c = mock(Category.class);
        when(c.getId()).thenReturn(id);
        return c;
    }

    private static Listing listing(LostFoundKind kind, String title, String description, long categoryId,
                                   String location, Instant createdAt) {
        Listing l = new Listing(new User("u@campus.edu", "h", "U", Role.USER), ListingType.LOST_FOUND, kind, title,
                description, category(categoryId), null, location);
        ReflectionTestUtils.setField(l, "createdAt", createdAt);
        return l;
    }

    @Test
    void lostAndFoundCalculatorMatchStrongly() {
        Listing lost = listing(LostFoundKind.LOST, "Lost my Casio fx-991EX calculator",
                "Grey, my name is written on the back", 1, "Room 204", T0);
        Listing found = listing(LostFoundKind.FOUND, "Found: Casio calculator",
                "Left on the last bench after the lecture", 1, "Room 204, Academic block", T0.plus(Duration.ofHours(5)));

        MatchScorer.Result r = scorer.score(lost, found);

        assertThat(r.isMatch()).isTrue();
        assertThat(r.score()).isGreaterThanOrEqualTo(85);
        assertThat(r.sharedWords()).contains("casio", "calculator");
        assertThat(r.reasons()).contains("Same category", "Same place", "Posted the same day");
    }

    @Test
    void sameCategoryPlaceAndDayButNoSharedWordIsNotAMatch() {
        Listing lost = listing(LostFoundKind.LOST, "Lost black umbrella", "Folding", 6, "Library", T0);
        Listing found = listing(LostFoundKind.FOUND, "Found water bottle", "Steel, blue", 6, "Library", T0);

        MatchScorer.Result r = scorer.score(lost, found);

        assertThat(r.sharedWords()).isEmpty();
        assertThat(r.isMatch()).isFalse();
    }

    @Test
    void differentCategoryWithOneCommonWordStaysBelowThreshold() {
        Listing lost = listing(LostFoundKind.LOST, "Lost blue water bottle", "Milton, steel", 6, "Gym", T0);
        Listing found = listing(LostFoundKind.FOUND, "Found blue jacket", "Size M", 5, "Canteen", T0.plus(Duration.ofDays(10)));

        assertThat(scorer.score(lost, found).isMatch()).isFalse();
    }

    @Test
    void oldPostsGetNoTimePoints() {
        Listing lost = listing(LostFoundKind.LOST, "Lost ID card", "Kabir Mehta", 4, null, T0);
        Listing sameDay = listing(LostFoundKind.FOUND, "Found ID card", "Kabir", 4, null, T0);
        Listing later = listing(LostFoundKind.FOUND, "Found ID card", "Kabir", 4, null, T0.plus(Duration.ofDays(20)));

        assertThat(scorer.score(lost, sameDay).score() - scorer.score(lost, later).score()).isEqualTo(10);
    }

    @Test
    void tokensDropStopwordsPunctuationAndPlurals() {
        assertThat(MatchScorer.tokens("Lost: my KEYS near the Library!")).containsExactly("key", "library");
        assertThat(MatchScorer.tokens("Found glasses, watches and batteries")).containsExactly("glass", "watch", "battery");
        assertThat(MatchScorer.tokens("campus bus")).containsExactly("campus", "bus");
        assertThat(MatchScorer.overlap(MatchScorer.tokens("casio calculator"),
                MatchScorer.tokens("grey casio calculator fx"))).isEqualTo(1.0);
    }
}
