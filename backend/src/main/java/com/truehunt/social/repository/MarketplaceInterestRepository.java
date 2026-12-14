package com.truehunt.social.repository;

import com.truehunt.social.model.MarketplaceInterestEntity;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;

public interface MarketplaceInterestRepository extends JpaRepository<MarketplaceInterestEntity, String> {
    List<MarketplaceInterestEntity> findAllByListingIdOrderByCreatedAtDesc(String listingId);
    Optional<MarketplaceInterestEntity> findFirstByListingIdAndInterestedEmailIgnoreCase(String listingId, String interestedEmail);
    boolean existsByListingIdAndInterestedEmailIgnoreCase(String listingId, String interestedEmail);
    long countByListingId(String listingId);

    @Query("select count(i) from MarketplaceInterestEntity i where i.listingId = :listingId and (i.hiddenFromOwner is null or i.hiddenFromOwner = false)")
    long countVisibleByListingId(@Param("listingId") String listingId);
}
