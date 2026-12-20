package com.campusx.search;

import java.util.List;

/**
 * A user's search text, prepared for MySQL full-text search.
 *
 * @param booleanQuery  e.g. "+(calculater* calculator*) +casio*" for MATCH ... AGAINST (... IN BOOLEAN MODE);
 *                      null when no word is long enough for the full-text index
 * @param likeTerms     words too short for the index (under 3 letters, or non-Latin text): matched with LIKE
 * @param corrected     the query with typos fixed ("casio calculator"), or null if nothing was corrected
 */
public record SearchQuery(String booleanQuery, List<String> likeTerms, String corrected) {

    public boolean isEmpty() {
        return booleanQuery == null && likeTerms.isEmpty();
    }
}
