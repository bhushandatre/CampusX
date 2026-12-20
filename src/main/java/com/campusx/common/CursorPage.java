package com.campusx.common;

import java.util.List;

/**
 * Cursor-based page: nextCursor is an opaque token for "the page after this one" (null on the last page).
 * Unlike page numbers, a cursor stays correct while new items arrive, and DynamoDB supports it natively
 * (LastEvaluatedKey / ExclusiveStartKey), whereas OFFSET would need scanning skipped items.
 */
public record CursorPage<T>(List<T> items, String nextCursor) {
}
