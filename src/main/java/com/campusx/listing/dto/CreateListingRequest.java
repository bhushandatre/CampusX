package com.campusx.listing.dto;

import com.campusx.listing.ListingType;
import com.campusx.listing.LostFoundKind;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;

/**
 * Field-level checks here; cross-field rules ("SALE needs price > 0", "LOST_FOUND needs kind LOST or FOUND")
 * live in ListingService.
 */
public record CreateListingRequest(
        @NotNull ListingType type,
        LostFoundKind kind,
        @NotBlank @Size(max = 120) String title,
        @NotBlank @Size(max = 5000) String description,
        @NotNull Long categoryId,
        @DecimalMin(value = "0.0", inclusive = false) @Digits(integer = 8, fraction = 2) BigDecimal price,
        @Size(max = 200) String locationText,
        @Size(max = 200) String verificationQuestion) {
}
