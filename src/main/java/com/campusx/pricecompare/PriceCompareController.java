package com.campusx.pricecompare;

import com.campusx.auth.AuthUser;
import com.campusx.pricecompare.PriceDtos.PriceComparison;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.constraints.Size;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@Tag(name = "Price comparison")
public class PriceCompareController {

    private final PriceCompareService service;

    public PriceCompareController(PriceCompareService service) {
        this.service = service;
    }

    /** Campus price vs online prices for a sale listing. */
    @GetMapping("/api/v1/listings/{id}/price-compare")
    public PriceComparison forListing(@AuthenticationPrincipal AuthUser user, @PathVariable Long id) {
        return service.forListing(user.id(), id);
    }

    /** Online prices for anything the student wants to buy. */
    @GetMapping("/api/v1/price-compare")
    public PriceComparison forQuery(@AuthenticationPrincipal AuthUser user,
                                    @RequestParam @Size(min = 2, max = 120) String q) {
        return service.forQuery(user.id(), q);
    }
}
