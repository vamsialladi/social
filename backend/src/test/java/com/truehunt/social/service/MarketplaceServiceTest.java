package com.truehunt.social.service;

import com.truehunt.social.model.MarketplaceInterestEntity;
import com.truehunt.social.model.MarketplaceListingEntity;
import com.truehunt.social.model.ProfileEntity;
import com.truehunt.social.model.UserAccountEntity;
import com.truehunt.social.repository.MarketplaceInterestRepository;
import com.truehunt.social.repository.MarketplaceListingRepository;
import com.truehunt.social.repository.ProfileRepository;
import com.truehunt.social.repository.UserAccountRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.security.access.AccessDeniedException;

import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.junit.jupiter.api.extension.ExtendWith;

@ExtendWith(MockitoExtension.class)
class MarketplaceServiceTest {

    @Mock
    private MarketplaceListingRepository listingRepository;
    @Mock
    private MarketplaceInterestRepository interestRepository;
    @Mock
    private UserAccountRepository userAccountRepository;
    @Mock
    private ProfileRepository profileRepository;

    private MarketplaceService marketplaceService;

    @BeforeEach
    void setUp() {
        marketplaceService = new MarketplaceService(
                listingRepository,
                interestRepository,
                userAccountRepository,
                profileRepository
        );
    }

    @Test
    void interestedProfilesAreReturnedOnlyToListingOwner() {
        MarketplaceListingEntity listing = listing("listing-1", "owner@example.com");
        MarketplaceInterestEntity interest = new MarketplaceInterestEntity();
        interest.setListingId("listing-1");
        interest.setInterestedEmail("interested@example.com");
        UserAccountEntity account = new UserAccountEntity();
        account.setName("Interested Member");
        account.setPublicUserId("public-123");
        ProfileEntity profile = new ProfileEntity();
        profile.setEmail("interested@example.com");
        profile.setName("Interested Member");
        profile.setProfileImageUrl("/uploads/avatar.png");

        when(listingRepository.findById("listing-1")).thenReturn(Optional.of(listing));
        when(interestRepository.findAllByListingIdOrderByCreatedAtDesc("listing-1"))
                .thenReturn(List.of(interest));
        when(userAccountRepository.findByEmail("interested@example.com")).thenReturn(Optional.of(account));
        when(profileRepository.findByEmail("interested@example.com")).thenReturn(Optional.of(profile));

        assertThrows(AccessDeniedException.class,
                () -> marketplaceService.getInterests("listing-1", "other@example.com"));
        verify(interestRepository, never()).findAllByListingIdOrderByCreatedAtDesc("listing-1");

        clearInvocations(interestRepository);
        List<Map<String, Object>> profiles = marketplaceService.getInterests("listing-1", "OWNER@example.com");

        assertEquals(1, profiles.size());
        assertEquals("public-123", profiles.get(0).get("id"));
        assertEquals("PENDING", profiles.get(0).get("status"));
        assertEquals("Interested Member", profiles.get(0).get("name"));
        assertEquals("/uploads/avatar.png", profiles.get(0).get("avatar"));
        assertFalse(profiles.get(0).containsKey("email"));
    }

    @Test
    void publicListingResponseDoesNotIncludeInterestProfilesOrCount() {
        MarketplaceListingEntity listing = listing("listing-1", "owner@example.com");
        when(listingRepository.findAllByOrderByCreatedAtDesc()).thenReturn(List.of(listing));
        when(userAccountRepository.findByEmail("owner@example.com")).thenReturn(Optional.empty());
        when(interestRepository.existsByListingIdAndInterestedEmailIgnoreCase("listing-1", "viewer@example.com"))
                .thenReturn(true);

        Map<String, Object> response = marketplaceService.getListings("viewer@example.com").get(0);

        assertTrue(Boolean.TRUE.equals(response.get("interested")));
        assertFalse(response.containsKey("interestCount"));
        assertFalse(response.containsKey("interestedProfiles"));
    }

    @Test
    void showingInterestPersistsOnlyTheAuthenticatedIdentityAndPreventsSelfInterest() {
        MarketplaceListingEntity listing = listing("listing-1", "owner@example.com");
        when(listingRepository.findById("listing-1")).thenReturn(Optional.of(listing));
        when(interestRepository.existsByListingIdAndInterestedEmailIgnoreCase(
                "listing-1", "viewer@example.com")).thenReturn(false);

        Map<String, Object> response = marketplaceService.showInterest("listing-1", "VIEWER@example.com");

        assertTrue(Boolean.TRUE.equals(response.get("interested")));
        verify(interestRepository).save(any(MarketplaceInterestEntity.class));
        assertThrows(AccessDeniedException.class,
                () -> marketplaceService.showInterest("listing-1", "owner@example.com"));
    }

    @Test
    void onlyListingOwnerCanAcceptOrRejectAnInterest() {
        MarketplaceListingEntity listing = listing("listing-1", "owner@example.com");
        MarketplaceInterestEntity accepted = interest("interest-1", "listing-1");
        MarketplaceInterestEntity rejected = interest("interest-2", "listing-1");
        when(listingRepository.findById("listing-1")).thenReturn(Optional.of(listing));
        when(interestRepository.findById("interest-1")).thenReturn(Optional.of(accepted));
        when(interestRepository.findById("interest-2")).thenReturn(Optional.of(rejected));

        assertEquals("ACCEPTED", marketplaceService.decideInterest(
                "listing-1", "interest-1", "ACCEPTED", "owner@example.com").get("status"));
        assertEquals("ACCEPTED", accepted.getStatus());
        assertEquals("REJECTED", marketplaceService.decideInterest(
                "listing-1", "interest-2", "REJECTED", "owner@example.com").get("status"));
        assertEquals("REJECTED", rejected.getStatus());
        verify(interestRepository).save(accepted);
        verify(interestRepository).save(rejected);

        assertThrows(AccessDeniedException.class,
                () -> marketplaceService.decideInterest(
                        "listing-1", "interest-1", "REJECTED", "other@example.com"));
    }

    private MarketplaceListingEntity listing(String id, String ownerEmail) {
        MarketplaceListingEntity listing = new MarketplaceListingEntity();
        listing.setId(id);
        listing.setOwnerEmail(ownerEmail);
        listing.setProductName("Camera");
        return listing;
    }

    private MarketplaceInterestEntity interest(String id, String listingId) {
        MarketplaceInterestEntity interest = new MarketplaceInterestEntity();
        interest.setId(id);
        interest.setListingId(listingId);
        return interest;
    }
}
