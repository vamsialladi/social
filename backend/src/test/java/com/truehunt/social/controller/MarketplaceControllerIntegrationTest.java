package com.truehunt.social.controller;

import com.truehunt.social.repository.MarketplaceListingRepository;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

import static org.hamcrest.Matchers.is;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
class MarketplaceControllerIntegrationTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private MarketplaceListingRepository listingRepository;

    @Test
    void authenticatedMemberCanShareListingAndSeeItInMarketplace() throws Exception {
        String ownerEmail = "marketplace-share-test@example.com";
        String token = "demo-token-" + ownerEmail;
        String listing = """
                {
                  "listingType": "Selling",
                  "productName": "Cinema Camera",
                  "productType": "Camera Equipment",
                  "brand": "Sony",
                  "model": "FX6",
                  "condition": "Good",
                  "price": "250000",
                  "priceUnit": "Per day",
                  "availability": "",
                  "location": "Hyderabad",
                  "usage": "Test listing",
                  "imageName": "",
                  "imageUrl": ""
                }
                """;

        mockMvc.perform(post("/api/marketplace/listings")
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(listing))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success", is(true)))
                .andExpect(jsonPath("$.data.productName", is("Cinema Camera")))
                .andExpect(jsonPath("$.data.isOwner", is(true)));

        mockMvc.perform(get("/api/marketplace/listings")
                        .header("Authorization", "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data[0].productName", is("Cinema Camera")))
                .andExpect(jsonPath("$.data[0].isOwner", is(true)));

        org.junit.jupiter.api.Assertions.assertEquals(1, listingRepository.count());
    }
}
