package com.campusx.listing;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import static org.assertj.core.api.Assertions.assertThat;

/** Every pair of statuses: is the move allowed? The table is the spec of the status machine. */
class ListingStatusTest {

    @ParameterizedTest(name = "{0} -> {1} allowed={2}")
    @CsvSource({
            "OPEN,RESERVED,true", "OPEN,CLAIMED,true", "OPEN,CLOSED,true", "OPEN,OPEN,false",
            "RESERVED,CLOSED,true", "RESERVED,OPEN,false", "RESERVED,CLAIMED,false",
            "CLAIMED,CLOSED,true", "CLAIMED,OPEN,false", "CLAIMED,RESERVED,false",
            "CLOSED,OPEN,false", "CLOSED,RESERVED,false", "CLOSED,CLAIMED,false", "CLOSED,CLOSED,false"
    })
    void transitions(ListingStatus from, ListingStatus to, boolean allowed) {
        assertThat(from.canMoveTo(to)).isEqualTo(allowed);
    }
}
