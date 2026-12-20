package com.campusx.common;

import java.nio.charset.StandardCharsets;
import java.util.Base64;

/** Base64url-wraps a sort-key value so clients treat the cursor as opaque. */
public final class Cursors {

    private Cursors() {
    }

    public static String encode(String sortKey) {
        return sortKey == null ? null
                : Base64.getUrlEncoder().withoutPadding().encodeToString(sortKey.getBytes(StandardCharsets.UTF_8));
    }

    public static String decode(String cursor) {
        if (cursor == null || cursor.isBlank()) {
            return null;
        }
        try {
            return new String(Base64.getUrlDecoder().decode(cursor), StandardCharsets.UTF_8);
        } catch (IllegalArgumentException ex) {
            throw ApiException.badRequest("INVALID_CURSOR", "Cursor is malformed");
        }
    }
}
