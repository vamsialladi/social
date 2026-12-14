package com.truehunt.social.model;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;

import java.time.LocalDateTime;

@Entity
@Table(
        name = "marketplace_interests",
        uniqueConstraints = @UniqueConstraint(
                name = "uk_marketplace_listing_interested_user",
                columnNames = {"listing_id", "interested_email"}
        )
)
public class MarketplaceInterestEntity {

    @Id
    private String id;

    @Column(name = "listing_id", nullable = false)
    private String listingId;

    @Column(name = "interested_email", nullable = false)
    private String interestedEmail;

    private String status = "PENDING";

    @Column(name = "hidden_from_owner")
    private Boolean hiddenFromOwner = Boolean.FALSE;

    private LocalDateTime createdAt = LocalDateTime.now();

    public MarketplaceInterestEntity() {}

    public String getId() { return id; }
    public void setId(String id) { this.id = id; }

    public String getListingId() { return listingId; }
    public void setListingId(String listingId) { this.listingId = listingId; }

    public String getInterestedEmail() { return interestedEmail; }
    public void setInterestedEmail(String interestedEmail) { this.interestedEmail = interestedEmail; }

    public String getStatus() { return status; }
    public void setStatus(String status) { this.status = status; }

    public LocalDateTime getCreatedAt() { return createdAt; }
    public void setCreatedAt(LocalDateTime createdAt) { this.createdAt = createdAt; }

    public boolean isHiddenFromOwner() { return Boolean.TRUE.equals(hiddenFromOwner); }
    public void setHiddenFromOwner(boolean hiddenFromOwner) { this.hiddenFromOwner = hiddenFromOwner; }
}
