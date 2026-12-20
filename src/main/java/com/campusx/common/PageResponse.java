package com.campusx.common;

import org.springframework.data.domain.Page;

import java.util.List;

/**
 * Stable JSON shape for paged results. We do not return Spring's Page directly because its JSON
 * layout is an implementation detail that can change between versions.
 */
public record PageResponse<T>(List<T> content, int page, int size, long totalElements, int totalPages) {

    public static <T> PageResponse<T> from(Page<T> page) {
        return new PageResponse<>(page.getContent(), page.getNumber(), page.getSize(),
                page.getTotalElements(), page.getTotalPages());
    }
}
