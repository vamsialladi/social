package com.truehunt.social.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

@JsonIgnoreProperties(ignoreUnknown = true)
public class MarketplaceListingRequest {

    @NotBlank
    @Size(max = 255)
    private String listingType;
    @NotBlank
    @Size(max = 255)
    private String productName;
    @NotBlank
    @Size(max = 255)
    private String productType;
    @NotBlank
    @Size(max = 255)
    private String brand;
    @NotBlank
    @Size(max = 255)
    private String model;
    @NotBlank
    @Size(max = 255)
    private String condition;
    @NotBlank
    @Size(max = 255)
    private String price;
    @Size(max = 255)
    private String priceUnit;
    @Size(max = 255)
    private String availability;
    @NotBlank
    @Size(max = 255)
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
