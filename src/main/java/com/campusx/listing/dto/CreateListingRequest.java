package com.campusx.listing.dto;

import com.campusx.listing.ListingType;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;

/** Field-level checks here; the cross-field rule "SALE needs price > 0" lives in ListingService. */
public record CreateListingRequest(
        @NotNull ListingType type,
        @NotBlank @Size(max = 120) String title,
        @NotBlank @Size(max = 5000) String description,
        @NotNull Long categoryId,
        @DecimalMin(value = "0.0", inclusive = false) @Digits(integer = 8, fraction = 2) BigDecimal price,
        @Size(max = 200) String locationText) {
}
