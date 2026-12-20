package com.campusx.offer;

import com.campusx.auth.AuthUser;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.math.BigDecimal;
import java.util.List;

@RestController
@Tag(name = "Offers")
public class OfferController {

    public record OfferRequest(@NotNull @DecimalMin(value = "0.0", inclusive = false) @Digits(integer = 8, fraction = 2) BigDecimal amount,
                               @Size(max = 200) String message) {
    }

    public record CounterRequest(@NotNull @DecimalMin(value = "0.0", inclusive = false) @Digits(integer = 8, fraction = 2) BigDecimal amount) {
    }

    private final OfferService offers;

    public OfferController(OfferService offers) {
        this.offers = offers;
    }

    @PostMapping("/api/v1/listings/{id}/offers")
    @ResponseStatus(HttpStatus.CREATED)
    public OfferResponse make(@AuthenticationPrincipal AuthUser user, @PathVariable Long id,
                              @Valid @RequestBody OfferRequest r) {
        return offers.make(user.id(), id, r.amount(), r.message());
    }

    @GetMapping("/api/v1/listings/{id}/offers")
    public List<OfferResponse> forListing(@AuthenticationPrincipal AuthUser user, @PathVariable Long id) {
        return offers.forListing(user.id(), id);
    }

    @GetMapping("/api/v1/offers/mine")
    public List<OfferResponse> mine(@AuthenticationPrincipal AuthUser user) {
        return offers.mine(user.id());
    }

    @PostMapping("/api/v1/offers/{offerId}/counter")
    public OfferResponse counter(@AuthenticationPrincipal AuthUser user, @PathVariable Long offerId,
                                 @Valid @RequestBody CounterRequest r) {
        return offers.counter(user.id(), offerId, r.amount());
    }

    @PostMapping("/api/v1/offers/{offerId}/accept")
    public OfferResponse accept(@AuthenticationPrincipal AuthUser user, @PathVariable Long offerId) {
        return offers.accept(user.id(), offerId);
    }

    @PostMapping("/api/v1/offers/{offerId}/reject")
    public OfferResponse reject(@AuthenticationPrincipal AuthUser user, @PathVariable Long offerId) {
        return offers.reject(user.id(), offerId);
    }

    @DeleteMapping("/api/v1/offers/{offerId}")
    public OfferResponse withdraw(@AuthenticationPrincipal AuthUser user, @PathVariable Long offerId) {
        return offers.withdraw(user.id(), offerId);
    }
}
