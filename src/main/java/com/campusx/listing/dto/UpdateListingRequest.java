package com.campusx.listing.dto;

import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;

/**
 * PATCH body: null fields are left unchanged. version is the value the client last saw;
 * if the listing changed since then the server answers 409 instead of silently overwriting.
 */
public record UpdateListingRequest(
        @NotNull Integer version,
        @Size(min = 1, max = 120) String title,
        @Size(min = 1, max = 5000) String description,
        Long categoryId,
        @DecimalMin(value = "0.0", inclusive = false) @Digits(integer = 8, fraction = 2) BigDecimal price,
        @Size(max = 200) String locationText,
        @Size(max = 200) String verificationQuestion) {
}
