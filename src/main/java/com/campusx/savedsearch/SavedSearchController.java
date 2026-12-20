package com.campusx.savedsearch;

import com.campusx.auth.AuthUser;
import com.campusx.listing.ListingType;
import com.campusx.savedsearch.SavedSearchService.SavedSearch;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Size;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.math.BigDecimal;
import java.util.List;

@RestController
@RequestMapping("/api/v1/saved-searches")
@Tag(name = "Saved searches")
public class SavedSearchController {

    public record SaveRequest(@Size(max = 100) String q, ListingType type, Long categoryId,
                              @DecimalMin(value = "0.0", inclusive = false) BigDecimal maxPrice) {
    }

    private final SavedSearchService service;

    public SavedSearchController(SavedSearchService service) {
        this.service = service;
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public SavedSearch create(@AuthenticationPrincipal AuthUser user, @Valid @RequestBody SaveRequest r) {
        return service.create(user.id(), r.q(), r.type(), r.categoryId(), r.maxPrice());
    }

    @GetMapping
    public List<SavedSearch> list(@AuthenticationPrincipal AuthUser user) {
        return service.list(user.id());
    }

    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void delete(@AuthenticationPrincipal AuthUser user, @PathVariable Long id) {
        service.delete(user.id(), id);
    }
}
