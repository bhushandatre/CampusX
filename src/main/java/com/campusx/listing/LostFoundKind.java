package com.campusx.listing;

/** For LOST_FOUND listings: did the poster lose the item or find it? Matching pairs a LOST with a FOUND. */
public enum LostFoundKind {
    LOST,
    FOUND;

    public LostFoundKind opposite() {
        return this == LOST ? FOUND : LOST;
    }
}
