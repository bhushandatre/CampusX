package com.campusx.common;

import org.springframework.data.domain.Page;

import com.fasterxml.jackson.annotation.JsonInclude;
import java.util.List;

/**
 * Stable JSON shape for paged results. We do not return Spring's Page directly because its JSON
 * layout is an implementation detail that can change between versions.
 */
/** correctedQuery: set on search results when typos were fixed ("Showing results for calculator"). */
public record PageResponse<T>(List<T> content, int page, int size, long totalElements, int totalPages,
                              @JsonInclude(JsonInclude.Include.NON_NULL) String correctedQuery) {

    public static <T> PageResponse<T> from(Page<T> page) {
        return new PageResponse<>(page.getContent(), page.getNumber(), page.getSize(),
                page.getTotalElements(), page.getTotalPages(), null);
    }

    public PageResponse<T> withCorrectedQuery(String corrected) {
        return new PageResponse<>(content, page, size, totalElements, totalPages, corrected);
    }
}
