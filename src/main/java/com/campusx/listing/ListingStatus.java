package com.campusx.listing;

import java.util.Set;

/**
 * Status machine: OPEN -> RESERVED (sale) or CLAIMED (found item) -> CLOSED, and OPEN -> CLOSED.
 * It never moves backwards. Keeping the allowed moves in the enum makes the rule one unit-testable place.
 */
public enum ListingStatus {
    OPEN,
    RESERVED,
    CLAIMED,
    CLOSED;

    public boolean canMoveTo(ListingStatus next) {
        return switch (this) {
            case OPEN -> Set.of(RESERVED, CLAIMED, CLOSED).contains(next);
            case RESERVED, CLAIMED -> next == CLOSED;
            case CLOSED -> false;
        };
    }
}
