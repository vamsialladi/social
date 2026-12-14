package com.truehunt.social.repository;

import com.truehunt.social.model.MarketplaceListingEntity;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface MarketplaceListingRepository extends JpaRepository<MarketplaceListingEntity, String> {
    List<MarketplaceListingEntity> findAllByOrderByCreatedAtDesc();
    List<MarketplaceListingEntity> findAllByOwnerEmailIgnoreCaseOrderByCreatedAtDesc(String ownerEmail);
}
