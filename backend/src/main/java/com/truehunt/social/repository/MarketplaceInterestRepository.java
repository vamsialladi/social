package com.truehunt.social.repository;

import com.truehunt.social.model.MarketplaceInterestEntity;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface MarketplaceInterestRepository extends JpaRepository<MarketplaceInterestEntity, String> {
    List<MarketplaceInterestEntity> findAllByListingIdOrderByCreatedAtDesc(String listingId);
    boolean existsByListingIdAndInterestedEmailIgnoreCase(String listingId, String interestedEmail);
    long countByListingId(String listingId);
}
