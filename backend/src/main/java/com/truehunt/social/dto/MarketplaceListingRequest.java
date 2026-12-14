package com.truehunt.social.dto;

import jakarta.validation.constraints.NotBlank;

public class MarketplaceListingRequest {

    @NotBlank
    private String listingType;
    @NotBlank
    private String productName;
    @NotBlank
    private String productType;
    @NotBlank
    private String brand;
    @NotBlank
    private String model;
    @NotBlank
    private String condition;
    @NotBlank
    private String price;
    private String priceUnit;
    private String availability;
    @NotBlank
    private String location;
    @NotBlank
    private String usage;
    private String imageUrl;

    public String getListingType() { return listingType; }
    public void setListingType(String listingType) { this.listingType = listingType; }

    public String getProductName() { return productName; }
    public void setProductName(String productName) { this.productName = productName; }

    public String getProductType() { return productType; }
    public void setProductType(String productType) { this.productType = productType; }

    public String getBrand() { return brand; }
    public void setBrand(String brand) { this.brand = brand; }

    public String getModel() { return model; }
    public void setModel(String model) { this.model = model; }

    public String getCondition() { return condition; }
    public void setCondition(String condition) { this.condition = condition; }

    public String getPrice() { return price; }
    public void setPrice(String price) { this.price = price; }

    public String getPriceUnit() { return priceUnit; }
    public void setPriceUnit(String priceUnit) { this.priceUnit = priceUnit; }

    public String getAvailability() { return availability; }
    public void setAvailability(String availability) { this.availability = availability; }

    public String getLocation() { return location; }
    public void setLocation(String location) { this.location = location; }

    public String getUsage() { return usage; }
    public void setUsage(String usage) { this.usage = usage; }

    public String getImageUrl() { return imageUrl; }
    public void setImageUrl(String imageUrl) { this.imageUrl = imageUrl; }
}
