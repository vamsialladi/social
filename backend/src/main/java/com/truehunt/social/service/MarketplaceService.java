package com.truehunt.social.service;

import com.truehunt.social.dto.MarketplaceListingRequest;
import com.truehunt.social.exception.ResourceNotFoundException;
import com.truehunt.social.model.MarketplaceInterestEntity;
import com.truehunt.social.model.MarketplaceListingEntity;
import com.truehunt.social.model.ProfileEntity;
import com.truehunt.social.model.UserAccountEntity;
import com.truehunt.social.repository.MarketplaceInterestRepository;
import com.truehunt.social.repository.MarketplaceListingRepository;
import com.truehunt.social.repository.ProfileRepository;
import com.truehunt.social.repository.UserAccountRepository;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

@Service
public class MarketplaceService {

    private final MarketplaceListingRepository listingRepository;
    private final MarketplaceInterestRepository interestRepository;
    private final UserAccountRepository userAccountRepository;
    private final ProfileRepository profileRepository;

    public MarketplaceService(
            MarketplaceListingRepository listingRepository,
            MarketplaceInterestRepository interestRepository,
            UserAccountRepository userAccountRepository,
            ProfileRepository profileRepository
    ) {
        this.listingRepository = listingRepository;
        this.interestRepository = interestRepository;
        this.userAccountRepository = userAccountRepository;
        this.profileRepository = profileRepository;
    }

    @Transactional(readOnly = true)
    public List<Map<String, Object>> getListings(String viewerEmail) {
        String normalizedEmail = normalizeEmail(viewerEmail);
        return listingRepository.findAllByOrderByCreatedAtDesc().stream()
                .map(listing -> toListingMap(listing, normalizedEmail))
                .toList();
    }

    @Transactional
    public Map<String, Object> createListing(MarketplaceListingRequest request, String ownerEmail) {
        MarketplaceListingEntity listing = new MarketplaceListingEntity();
        listing.setId("marketplace-" + UUID.randomUUID());
        listing.setOwnerEmail(normalizeEmail(ownerEmail));
        applyRequest(listing, request);
        return toListingMap(listingRepository.save(listing), normalizeEmail(ownerEmail));
    }

    @Transactional
    public Map<String, Object> updateListing(
            String listingId,
            MarketplaceListingRequest request,
            String ownerEmail
    ) {
        MarketplaceListingEntity listing = getListing(listingId);
        requireOwner(listing, ownerEmail);
        applyRequest(listing, request);
        return toListingMap(listingRepository.save(listing), normalizeEmail(ownerEmail));
    }

    @Transactional
    public Map<String, Object> deleteListing(String listingId, String ownerEmail) {
        MarketplaceListingEntity listing = getListing(listingId);
        requireOwner(listing, ownerEmail);
        interestRepository.deleteAll(interestRepository.findAllByListingIdOrderByCreatedAtDesc(listingId));
        listingRepository.delete(listing);
        return Map.of("id", listingId, "deleted", true);
    }

    @Transactional
    public Map<String, Object> showInterest(String listingId, String interestedEmail) {
        String normalizedEmail = normalizeEmail(interestedEmail);
        MarketplaceListingEntity listing = getListing(listingId);
        if (listing.getOwnerEmail().equalsIgnoreCase(normalizedEmail)) {
            throw new AccessDeniedException("You cannot show interest in your own listing.");
        }

        if (!interestRepository.existsByListingIdAndInterestedEmailIgnoreCase(listingId, normalizedEmail)) {
            MarketplaceInterestEntity interest = new MarketplaceInterestEntity();
            interest.setId(UUID.randomUUID().toString());
            interest.setListingId(listingId);
            interest.setInterestedEmail(normalizedEmail);
            interestRepository.save(interest);
        }
        return Map.of("listingId", listingId, "interested", true);
    }

    @Transactional(readOnly = true)
    public List<Map<String, Object>> getInterests(String listingId, String requesterEmail) {
        MarketplaceListingEntity listing = getListing(listingId);
        requireOwner(listing, requesterEmail);

        List<Map<String, Object>> profiles = new ArrayList<>();
        for (MarketplaceInterestEntity interest : interestRepository.findAllByListingIdOrderByCreatedAtDesc(listingId)) {
            String email = interest.getInterestedEmail();
            UserAccountEntity account = userAccountRepository.findByEmail(email).orElse(null);
            ProfileEntity profile = profileRepository.findByEmail(email).orElse(null);

            String profileId = account != null ? account.getPublicUserId() : null;
            if ((profileId == null || profileId.isBlank()) && profile != null) {
                profileId = profile.getUserId();
            }
            if (profileId == null || profileId.isBlank()) {
                continue;
            }

            Map<String, Object> profileSummary = new HashMap<>();
            profileSummary.put("id", profileId);
            profileSummary.put("interestId", interest.getId());
            profileSummary.put("name", profile != null && profile.getName() != null && !profile.getName().isBlank()
                    ? profile.getName()
                    : account != null ? account.getName() : "TrueHunt Member");
            profileSummary.put("avatar", profile != null ? profile.getProfileImageUrl() : "");
            profileSummary.put("status", interest.getStatus() != null ? interest.getStatus() : "PENDING");
            profiles.add(profileSummary);
        }
        return profiles;
    }

    @Transactional
    public Map<String, Object> decideInterest(
            String listingId,
            String interestId,
            String decision,
            String requesterEmail
    ) {
        MarketplaceListingEntity listing = getListing(listingId);
        requireOwner(listing, requesterEmail);
        MarketplaceInterestEntity interest = interestRepository.findById(interestId)
                .orElseThrow(() -> new ResourceNotFoundException("Marketplace interest", "id", interestId));
        if (!listingId.equals(interest.getListingId())) {
            throw new ResourceNotFoundException("Marketplace interest", "id", interestId);
        }
        interest.setStatus(decision);
        interestRepository.save(interest);
        return Map.of("interestId", interestId, "status", decision);
    }

    private MarketplaceListingEntity getListing(String listingId) {
        return listingRepository.findById(listingId)
                .orElseThrow(() -> new ResourceNotFoundException("Marketplace listing", "id", listingId));
    }

    private void requireOwner(MarketplaceListingEntity listing, String requesterEmail) {
        if (!listing.getOwnerEmail().equalsIgnoreCase(normalizeEmail(requesterEmail))) {
            throw new AccessDeniedException("Only the person who posted this listing can manage it.");
        }
    }

    private void applyRequest(MarketplaceListingEntity listing, MarketplaceListingRequest request) {
        listing.setListingType(request.getListingType().trim());
        listing.setProductName(request.getProductName().trim());
        listing.setProductType(request.getProductType().trim());
        listing.setBrand(request.getBrand().trim());
        listing.setModel(request.getModel().trim());
        listing.setCondition(request.getCondition().trim());
        listing.setPrice(request.getPrice().trim());
        listing.setPriceUnit(request.getPriceUnit() != null ? request.getPriceUnit().trim() : "Per day");
        listing.setAvailability(request.getAvailability() != null ? request.getAvailability().trim() : "");
        listing.setLocation(request.getLocation().trim());
        listing.setUsage(request.getUsage().trim());
        listing.setImageUrl(request.getImageUrl() != null ? request.getImageUrl().trim() : "");
    }

    private Map<String, Object> toListingMap(MarketplaceListingEntity listing, String viewerEmail) {
        boolean isOwner = listing.getOwnerEmail().equalsIgnoreCase(viewerEmail);
        UserAccountEntity owner = userAccountRepository.findByEmail(listing.getOwnerEmail()).orElse(null);
        Map<String, Object> result = new HashMap<>();
        result.put("id", listing.getId());
        result.put("ownerId", owner != null ? owner.getPublicUserId() : "");
        result.put("ownerName", owner != null ? owner.getName() : "TrueHunt Member");
        result.put("isOwner", isOwner);
        result.put("listingType", listing.getListingType());
        result.put("productName", listing.getProductName());
        result.put("productType", listing.getProductType());
        result.put("brand", listing.getBrand());
        result.put("model", listing.getModel());
        result.put("condition", listing.getCondition());
        result.put("price", listing.getPrice());
        result.put("priceUnit", listing.getPriceUnit());
        result.put("availability", listing.getAvailability());
        result.put("location", listing.getLocation());
        result.put("usage", listing.getUsage());
        result.put("imageUrl", listing.getImageUrl());
        result.put("interested", interestRepository.existsByListingIdAndInterestedEmailIgnoreCase(
                listing.getId(), viewerEmail));
        if (isOwner) {
            result.put("interestCount", interestRepository.countByListingId(listing.getId()));
        }
        return result;
    }

    private String normalizeEmail(String email) {
        return email.trim().toLowerCase(Locale.ROOT);
    }
}
