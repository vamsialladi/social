package com.truehunt.social.controller;

import com.truehunt.social.dto.ApiResponse;
import com.truehunt.social.dto.MarketplaceListingRequest;
import com.truehunt.social.security.AuthenticatedUserResolver;
import com.truehunt.social.service.MarketplaceService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/marketplace/listings")
public class MarketplaceController {

    private final MarketplaceService marketplaceService;
    private final AuthenticatedUserResolver authenticatedUserResolver;

    public MarketplaceController(
            MarketplaceService marketplaceService,
            AuthenticatedUserResolver authenticatedUserResolver
    ) {
        this.marketplaceService = marketplaceService;
        this.authenticatedUserResolver = authenticatedUserResolver;
    }

    private static final String MARKETPLACE_AUTH_MSG = "A valid sign-in is required to access the marketplace.";

    @GetMapping
    public ResponseEntity<ApiResponse<List<Map<String, Object>>>> getListings(HttpServletRequest request) {
        String email = authenticatedUserResolver.requireJwtEmail(request, MARKETPLACE_AUTH_MSG);
        return ResponseEntity.ok(ApiResponse.success(marketplaceService.getListings(email)));
    }

    @PostMapping
    public ResponseEntity<ApiResponse<Map<String, Object>>> createListing(
            @Valid @RequestBody MarketplaceListingRequest listing,
            HttpServletRequest request
    ) {
        String email = authenticatedUserResolver.requireJwtEmail(request, MARKETPLACE_AUTH_MSG);
        return ResponseEntity.ok(ApiResponse.success(marketplaceService.createListing(listing, email)));
    }

    @PutMapping("/{id}")
    public ResponseEntity<ApiResponse<Map<String, Object>>> updateListing(
            @PathVariable String id,
            @Valid @RequestBody MarketplaceListingRequest listing,
            HttpServletRequest request
    ) {
        String email = authenticatedUserResolver.requireJwtEmail(request, MARKETPLACE_AUTH_MSG);
        return ResponseEntity.ok(ApiResponse.success(marketplaceService.updateListing(id, listing, email)));
    }

    @DeleteMapping("/{id}")
    public ResponseEntity<ApiResponse<Map<String, Object>>> deleteListing(
            @PathVariable String id,
            HttpServletRequest request
    ) {
        String email = authenticatedUserResolver.requireJwtEmail(request, MARKETPLACE_AUTH_MSG);
        return ResponseEntity.ok(ApiResponse.success(marketplaceService.deleteListing(id, email)));
    }

    @PostMapping("/{id}/interest")
    public ResponseEntity<ApiResponse<Map<String, Object>>> showInterest(
            @PathVariable String id,
            HttpServletRequest request
    ) {
        String email = authenticatedUserResolver.requireJwtEmail(request, MARKETPLACE_AUTH_MSG);
        return ResponseEntity.ok(ApiResponse.success(marketplaceService.showInterest(id, email)));
    }

    @GetMapping("/{id}/interests")
    public ResponseEntity<ApiResponse<List<Map<String, Object>>>> getInterests(
            @PathVariable String id,
            HttpServletRequest request
    ) {
        String email = authenticatedUserResolver.requireJwtEmail(request, MARKETPLACE_AUTH_MSG);
        return ResponseEntity.ok(ApiResponse.success(marketplaceService.getInterests(id, email)));
    }

    @PostMapping("/{id}/interests/{interestId}/accept")
    public ResponseEntity<ApiResponse<Map<String, Object>>> acceptInterest(
            @PathVariable String id,
            @PathVariable String interestId,
            HttpServletRequest request
    ) {
        String email = authenticatedUserResolver.requireJwtEmail(request, MARKETPLACE_AUTH_MSG);
        return ResponseEntity.ok(ApiResponse.success(
                marketplaceService.decideInterest(id, interestId, "ACCEPTED", email)
        ));
    }

    @PostMapping("/{id}/interests/{interestId}/reject")
    public ResponseEntity<ApiResponse<Map<String, Object>>> rejectInterest(
            @PathVariable String id,
            @PathVariable String interestId,
            HttpServletRequest request
    ) {
        String email = authenticatedUserResolver.requireJwtEmail(request, MARKETPLACE_AUTH_MSG);
        return ResponseEntity.ok(ApiResponse.success(
                marketplaceService.decideInterest(id, interestId, "REJECTED", email)
        ));
    }

    @DeleteMapping("/{id}/interests/{interestId}")
    public ResponseEntity<ApiResponse<Map<String, Object>>> deleteInterest(
            @PathVariable String id,
            @PathVariable String interestId,
            HttpServletRequest request
    ) {
        String email = authenticatedUserResolver.requireJwtEmail(request, MARKETPLACE_AUTH_MSG);
        return ResponseEntity.ok(ApiResponse.success(
                marketplaceService.deleteInterest(id, interestId, email)
        ));
    }
}
