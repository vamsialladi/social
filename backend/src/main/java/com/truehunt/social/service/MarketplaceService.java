package com.truehunt.social.service;

import com.truehunt.social.dto.MarketplaceListingRequest;
import com.truehunt.social.exception.ResourceNotFoundException;
import com.truehunt.social.model.MarketplaceInterestEntity;
import com.truehunt.social.model.MarketplaceListingEntity;
import com.truehunt.social.model.NotificationEntity;
import com.truehunt.social.model.ProfileEntity;
import com.truehunt.social.model.UserAccountEntity;
import com.truehunt.social.repository.MarketplaceInterestRepository;
import com.truehunt.social.repository.MarketplaceListingRepository;
import com.truehunt.social.repository.NotificationRepository;
import com.truehunt.social.repository.ProfileRepository;
import com.truehunt.social.repository.UserAccountRepository;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

@Service
public class MarketplaceService {

    private final MarketplaceListingRepository listingRepository;
    private final MarketplaceInterestRepository interestRepository;
    private final UserAccountRepository userAccountRepository;
    private final ProfileRepository profileRepository;
    @Autowired(required = false)
    private NotificationRepository notificationRepository;
    @Autowired(required = false)
    private ConnectionService connectionService;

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
        String normalizedOwnerEmail = normalizeEmail(ownerEmail);
        MarketplaceListingEntity listing = new MarketplaceListingEntity();
        listing.setId("marketplace-" + UUID.randomUUID());
        listing.setOwnerEmail(normalizedOwnerEmail);
        applyRequest(listing, request);
        MarketplaceListingEntity saved = listingRepository.save(listing);
        notifyConnectionsOfNewListing(saved, normalizedOwnerEmail);
        return toListingMap(saved, normalizedOwnerEmail);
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
            notifyOwnerOfInterest(listing, normalizedEmail);
        }
        return Map.of("listingId", listingId, "interested", true);
    }

    @Transactional(readOnly = true)
    public List<Map<String, Object>> getInterests(String listingId, String requesterEmail) {
        MarketplaceListingEntity listing = getListing(listingId);
        requireOwner(listing, requesterEmail);

        List<Map<String, Object>> profiles = new ArrayList<>();
        for (MarketplaceInterestEntity interest : interestRepository.findAllByListingIdOrderByCreatedAtDesc(listingId)) {
            if (interest.isHiddenFromOwner()) {
                continue;
            }
            String identifier = interest.getInterestedEmail() != null ? interest.getInterestedEmail().trim() : "";
            UserAccountEntity account = resolveAccount(identifier);
            ProfileEntity profile = resolveProfile(identifier, account);

            String profileId = resolveProfileId(account, profile, identifier);
            if (profileId == null || profileId.isBlank()) {
                profileId = interest.getId() != null ? interest.getId() : "interested-member";
            }

            String name = (profile != null && profile.getName() != null && !profile.getName().isBlank())
                    ? profile.getName().trim()
                    : (account != null && account.getName() != null && !account.getName().isBlank()
                            ? account.getName().trim()
                            : deriveNameFromIdentifier(identifier));

            Map<String, Object> profileSummary = new HashMap<>();
            profileSummary.put("id", profileId);
            profileSummary.put("interestId", interest.getId());
            profileSummary.put("name", name);
            profileSummary.put("avatar", profile != null && profile.getProfileImageUrl() != null
                    ? profile.getProfileImageUrl() : "");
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
        UserAccountEntity owner = resolveAccount(listing.getOwnerEmail());
        ProfileEntity ownerProfile = resolveProfile(listing.getOwnerEmail(), owner);
        String ownerName = resolveDisplayName(owner, ownerProfile);
        String ownerProfileId = resolveProfileId(owner, ownerProfile, listing.getOwnerEmail());
        notifyInterestDecision(listing, interest, decision, ownerName, ownerProfileId);

        List<String> rejectedInterestIds = new ArrayList<>();
        if ("ACCEPTED".equalsIgnoreCase(decision)) {
            for (MarketplaceInterestEntity other : interestRepository.findAllByListingIdOrderByCreatedAtDesc(listingId)) {
                if (other == null || interestId.equals(other.getId())) {
                    continue;
                }
                if (!"REJECTED".equalsIgnoreCase(other.getStatus())) {
                    other.setStatus("REJECTED");
                    interestRepository.save(other);
                    notifyInterestDecision(listing, other, "REJECTED", ownerName, ownerProfileId);
                }
                rejectedInterestIds.add(other.getId());
            }
        }
        Map<String, Object> result = new HashMap<>();
        result.put("interestId", interestId);
        result.put("status", decision);
        if (!rejectedInterestIds.isEmpty()) {
            result.put("rejectedInterestIds", rejectedInterestIds);
        }
        return result;
    }

    public Map<String, Object> deleteInterest(String listingId, String interestId, String ownerEmail) {
        MarketplaceListingEntity listing = getListing(listingId);
        requireOwner(listing, ownerEmail);
        MarketplaceInterestEntity interest = interestRepository.findById(interestId)
                .orElseThrow(() -> new ResourceNotFoundException("Marketplace interest", "id", interestId));
        if (!listingId.equals(interest.getListingId())) {
            throw new ResourceNotFoundException("Marketplace interest", "id", interestId);
        }
        // Hide only from the owner's Interested people list so the user's Accepted/Rejected status stays intact.
        interest.setHiddenFromOwner(true);
        interestRepository.save(interest);
        return Map.of("interestId", interestId, "deleted", true);
    }

    private void notifyInterestDecision(
            MarketplaceListingEntity listing,
            MarketplaceInterestEntity targetInterest,
            String decision,
            String ownerName,
            String ownerProfileId
    ) {
        if (notificationRepository == null
                || targetInterest == null
                || targetInterest.getInterestedEmail() == null
                || targetInterest.getInterestedEmail().isBlank()) {
            return;
        }
        boolean accepted = "ACCEPTED".equalsIgnoreCase(decision);
        String title = accepted
                ? "Marketplace Interest Accepted"
                : "Marketplace Interest Declined";
        String msg = accepted
                ? "Your interest in " + listing.getProductName() + " was accepted."
                : "Your interest in " + listing.getProductName() + " was declined.";
        NotificationEntity notification = new NotificationEntity(
                targetInterest.getInterestedEmail(),
                title,
                msg,
                "marketplace",
                ownerProfileId
        );
        notification.setSenderName(ownerName);
        notificationRepository.save(notification);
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
        String listingType = request.getListingType().trim();
        listing.setListingType(listingType);
        listing.setProductName(request.getProductName().trim());
        listing.setProductType(request.getProductType().trim());
        listing.setBrand(request.getBrand().trim());
        listing.setModel(request.getModel().trim());
        listing.setCondition(request.getCondition().trim());
        listing.setPrice(request.getPrice().trim());
        if ("Selling".equalsIgnoreCase(listingType)) {
            listing.setPriceUnit(request.getPriceUnit() != null ? request.getPriceUnit().trim() : "");
        } else {
            listing.setPriceUnit(request.getPriceUnit() != null && !request.getPriceUnit().isBlank()
                    ? request.getPriceUnit().trim()
                    : "Per day");
        }
        listing.setAvailability(request.getAvailability() != null ? request.getAvailability().trim() : "");
        listing.setLocation(request.getLocation().trim());
        listing.setUsage(request.getUsage().trim());
        listing.setImageUrl(request.getImageUrl() != null ? request.getImageUrl().trim() : "");
    }

    private Map<String, Object> toListingMap(MarketplaceListingEntity listing, String viewerEmail) {
        boolean isOwner = listing.getOwnerEmail().equalsIgnoreCase(viewerEmail);
        UserAccountEntity owner = userAccountRepository.findByEmail(listing.getOwnerEmail()).orElse(null);
        ProfileEntity ownerProfile = owner == null ? profileRepository.findByEmail(listing.getOwnerEmail()).orElse(null) : null;
        String ownerId = "";
        if (owner != null) {
            ownerId = (owner.getPublicUserId() != null && !owner.getPublicUserId().isBlank())
                    ? owner.getPublicUserId()
                    : (owner.getId() != null ? String.valueOf(owner.getId()) : "");
        } else if (ownerProfile != null && ownerProfile.getUserId() != null) {
            ownerId = ownerProfile.getUserId();
        }
        String ownerName = owner != null && owner.getName() != null && !owner.getName().isBlank()
                ? owner.getName()
                : (ownerProfile != null && ownerProfile.getName() != null && !ownerProfile.getName().isBlank()
                        ? ownerProfile.getName()
                        : "TrueHunt Member");
        Map<String, Object> result = new HashMap<>();
        result.put("id", listing.getId());
        result.put("ownerId", ownerId);
        result.put("ownerName", ownerName);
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
        boolean interested = interestRepository.existsByListingIdAndInterestedEmailIgnoreCase(
                listing.getId(), viewerEmail);
        result.put("interested", interested);
        if (interested) {
            String interestStatus = interestRepository
                    .findFirstByListingIdAndInterestedEmailIgnoreCase(listing.getId(), viewerEmail)
                    .map(MarketplaceInterestEntity::getStatus)
                    .filter(s -> s != null && !s.isBlank())
                    .orElse("PENDING");
            result.put("interestStatus", interestStatus);
        }
        if (isOwner) {
            result.put("interestCount", interestRepository.countVisibleByListingId(listing.getId()));
        }
        return result;
    }

    private void notifyOwnerOfInterest(MarketplaceListingEntity listing, String interestedEmail) {
        if (notificationRepository == null || listing == null
                || listing.getOwnerEmail() == null || listing.getOwnerEmail().isBlank()) {
            return;
        }
        UserAccountEntity interestedAccount = userAccountRepository.findByEmail(interestedEmail).orElse(null);
        ProfileEntity interestedProfile = profileRepository.findByEmail(interestedEmail).orElse(null);
        String interestedName = resolveDisplayName(interestedAccount, interestedProfile);
        String senderProfileId = resolveProfileId(interestedAccount, interestedProfile, interestedEmail);

        NotificationEntity notification = new NotificationEntity(
                listing.getOwnerEmail(),
                "New Interest in Your Marketplace Listing",
                interestedName + " showed interest in your listing: " + listing.getProductName() + ".",
                "marketplace",
                senderProfileId
        );
        notification.setSenderName(interestedName);
        notificationRepository.save(notification);
    }

    private String resolveDisplayName(UserAccountEntity account, ProfileEntity profile) {
        if (account != null && account.getName() != null && !account.getName().isBlank()) {
            return account.getName().trim();
        }
        if (profile != null && profile.getName() != null && !profile.getName().isBlank()) {
            return profile.getName().trim();
        }
        return "TrueHunt Member";
    }

    private String resolveProfileId(UserAccountEntity account, ProfileEntity profile, String fallback) {
        if (account != null && account.getPublicUserId() != null && !account.getPublicUserId().isBlank()) {
            return account.getPublicUserId().trim();
        }
        if (profile != null && profile.getUserId() != null && !profile.getUserId().isBlank()) {
            return profile.getUserId().trim();
        }
        if (account != null && account.getId() != null) {
            return String.valueOf(account.getId());
        }
        return fallback;
    }

    private void notifyConnectionsOfNewListing(MarketplaceListingEntity listing, String normalizedOwnerEmail) {
        if (connectionService == null || notificationRepository == null || listing == null) {
            return;
        }
        List<Map<String, Object>> connectedProfiles = connectionService.getConnectedProfiles(normalizedOwnerEmail);
        if (connectedProfiles == null || connectedProfiles.isEmpty()) {
            return;
        }

        UserAccountEntity owner = userAccountRepository.findByEmail(normalizedOwnerEmail).orElse(null);
        ProfileEntity ownerProfile = profileRepository.findByEmail(normalizedOwnerEmail).orElse(null);
        String ownerName = resolveDisplayName(owner, ownerProfile);
        String senderProfileId = resolveProfileId(owner, ownerProfile, normalizedOwnerEmail);

        Set<String> ownerKeys = new HashSet<>();
        ownerKeys.add(normalizedOwnerEmail);
        if (owner != null) {
            if (owner.getPublicUserId() != null && !owner.getPublicUserId().isBlank()) {
                ownerKeys.add(owner.getPublicUserId().trim().toLowerCase(Locale.ROOT));
            }
            if (owner.getId() != null) {
                ownerKeys.add(String.valueOf(owner.getId()));
            }
        }
        if (ownerProfile != null && ownerProfile.getUserId() != null && !ownerProfile.getUserId().isBlank()) {
            ownerKeys.add(ownerProfile.getUserId().trim().toLowerCase(Locale.ROOT));
        }

        String title = "New Marketplace Listing";
        String message = ownerName + " listed " + listing.getProductName()
                + " (" + listing.getListingType() + ") in Marketplace.";

        Set<String> notifiedKeys = new HashSet<>();
        for (Map<String, Object> profile : connectedProfiles) {
            if (profile == null) {
                continue;
            }
            String recipientId = firstNonBlank(profile, "email", "userId", "publicUserId", "id");
            if (recipientId.isEmpty()) {
                continue;
            }
            String normRecipient = recipientId.toLowerCase(Locale.ROOT);
            if (ownerKeys.contains(normRecipient) || notifiedKeys.contains(normRecipient)) {
                continue;
            }
            NotificationEntity notification = new NotificationEntity(
                    recipientId,
                    title,
                    message,
                    "marketplace",
                    senderProfileId
            );
            notification.setSenderName(ownerName);
            notificationRepository.save(notification);
            notifiedKeys.add(normRecipient);
            for (String keyField : List.of("email", "userId", "publicUserId", "id")) {
                Object val = profile.get(keyField);
                if (val != null) {
                    String cleanVal = String.valueOf(val).trim().toLowerCase(Locale.ROOT);
                    if (!cleanVal.isEmpty()) {
                        notifiedKeys.add(cleanVal);
                    }
                }
            }
        }
    }

    private String firstNonBlank(Map<String, Object> map, String... keys) {
        for (String key : keys) {
            Object val = map.get(key);
            if (val != null) {
                String trimmed = String.valueOf(val).trim();
                if (!trimmed.isEmpty()) {
                    return trimmed;
                }
            }
        }
        return "";
    }

    private UserAccountEntity resolveAccount(String identifier) {
        if (identifier == null || identifier.isBlank()) {
            return null;
        }
        UserAccountEntity account = userAccountRepository.findByEmail(identifier).orElse(null);
        if (account == null) {
            account = userAccountRepository.findByPublicUserId(identifier).orElse(null);
        }
        if (account == null && identifier.matches("^\\d+$")) {
            try {
                account = userAccountRepository.findById(Long.parseLong(identifier)).orElse(null);
            } catch (NumberFormatException ignored) {
            }
        }
        return account;
    }

    private ProfileEntity resolveProfile(String identifier, UserAccountEntity account) {
        if (identifier != null && !identifier.isBlank()) {
            ProfileEntity profile = profileRepository.findByEmail(identifier).orElse(null);
            if (profile == null) {
                profile = profileRepository.findByUserId(identifier).orElse(null);
            }
            if (profile != null) {
                return profile;
            }
        }
        if (account != null) {
            if (account.getEmail() != null && !account.getEmail().isBlank()) {
                ProfileEntity byAccEmail = profileRepository.findByEmail(account.getEmail()).orElse(null);
                if (byAccEmail != null) {
                    return byAccEmail;
                }
            }
            if (account.getPublicUserId() != null && !account.getPublicUserId().isBlank()) {
                return profileRepository.findByUserId(account.getPublicUserId()).orElse(null);
            }
        }
        return null;
    }

    private String deriveNameFromIdentifier(String identifier) {
        if (identifier != null && identifier.contains("@")) {
            String prefix = identifier.substring(0, identifier.indexOf('@')).trim();
            if (!prefix.isEmpty()) {
                return prefix;
            }
        }
        return "TrueHunt Member";
    }

    private String normalizeEmail(String email) {
        return email.trim().toLowerCase(Locale.ROOT);
    }
}
