package com.truehunt.social.controller;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicLong;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
@AutoConfigureMockMvc
class FrontendBackendAlignmentIntegrationTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    private static final AtomicLong PHONE_SEQ = new AtomicLong(9822000000L);

    private JsonNode registerUser(String name, String email, String phone, String country, String countryCode) throws Exception {
        MvcResult res = mockMvc.perform(post("/api/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "fullName", name,
                                "email", email,
                                "phoneNumber", phone,
                                "country", country,
                                "countryCode", countryCode,
                                "password", "TrueHunt2026!",
                                "confirmPassword", "TrueHunt2026!",
                                "role", "TALENT",
                                "craft", "Acting"
                        ))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true))
                .andReturn();
        return objectMapper.readTree(res.getResponse().getContentAsString()).path("data");
    }

    private String uniqueIndianPhone() {
        return String.valueOf(PHONE_SEQ.incrementAndGet());
    }

    @Test
    void profileReturnsCountryFieldsAndAllowsInternationalCoverUpdateWithoutCountry() throws Exception {
        long suffix = System.nanoTime();
        String caEmail = "ca.profile." + suffix + "@truehunt.in";
        String caNational = "416555" + String.format("%04d", Math.floorMod(suffix, 10000));
        JsonNode regData = registerUser("Canadian Creator", caEmail, caNational, "CA", "+1");
        String caToken = regData.path("token").asText();
        String caUserId = regData.path("userId").asText();

        // Owner profile includes country and countryCode
        mockMvc.perform(get("/api/profiles/me")
                        .header("Authorization", "Bearer " + caToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.phone").value("+1" + caNational))
                .andExpect(jsonPath("$.data.country").value("CA"))
                .andExpect(jsonPath("$.data.countryCode").value("+1"));

        // Cover image update spreading E.164 phone without explicit country/countryCode succeeds and preserves CA
        mockMvc.perform(patch("/api/profiles/me")
                        .header("Authorization", "Bearer " + caToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "phone", "+1" + caNational,
                                "coverImageUrl", "data:image/png;base64,ZmFrZQ=="
                        ))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.country").value("CA"))
                .andExpect(jsonPath("$.data.countryCode").value("+1"))
                .andExpect(jsonPath("$.data.coverImageUrl").value("data:image/png;base64,ZmFrZQ=="));

        // Stranger view omits private contact/country fields
        String viewerEmail = "viewer.ca." + suffix + "@truehunt.in";
        String viewerToken = registerUser("Viewer User", viewerEmail, uniqueIndianPhone(), "IN", "+91")
                .path("token").asText();
        mockMvc.perform(get("/api/profiles/" + caUserId)
                        .header("Authorization", "Bearer " + viewerToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.phone").doesNotExist())
                .andExpect(jsonPath("$.data.country").doesNotExist())
                .andExpect(jsonPath("$.data.countryCode").doesNotExist());
    }

    @Test
    void searchVisibilityAndConnectionsMediaVisibilityAndSystemThemeWorkEndToEnd() throws Exception {
        long suffix = System.nanoTime();
        String uniqueName = "SearchHiddenActor" + suffix;
        String ownerEmail = "vis.owner." + suffix + "@truehunt.in";
        String connEmail = "vis.conn." + suffix + "@truehunt.in";
        String strangerEmail = "vis.stranger." + suffix + "@truehunt.in";

        JsonNode ownerReg = registerUser(uniqueName, ownerEmail, uniqueIndianPhone(), "IN", "+91");
        String ownerToken = ownerReg.path("token").asText();
        String ownerId = ownerReg.path("userId").asText();

        JsonNode connReg = registerUser("Connected Viewer", connEmail, uniqueIndianPhone(), "IN", "+91");
        String connToken = connReg.path("token").asText();
        String connId = connReg.path("userId").asText();

        JsonNode strangerReg = registerUser("Stranger Viewer", strangerEmail, uniqueIndianPhone(), "IN", "+91");
        String strangerToken = strangerReg.path("token").asText();

        // Connect owner and conn
        mockMvc.perform(post("/api/connections")
                        .header("Authorization", "Bearer " + ownerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("talentId", connId))))
                .andExpect(status().isOk());

        // Theme "system" is persisted
        mockMvc.perform(patch("/api/settings/theme")
                        .header("Authorization", "Bearer " + ownerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"theme\":\"system\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.theme").value("system"));

        // searchVisibility = false is reflected in directory, talents, and /api/search
        mockMvc.perform(patch("/api/settings/privacy")
                        .header("Authorization", "Bearer " + ownerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"searchVisibility\":false}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.privacyPreferences.searchVisibility").value(false));

        MvcResult dirRes = mockMvc.perform(get("/api/profiles/directory"))
                .andExpect(status().isOk())
                .andReturn();
        JsonNode dirData = objectMapper.readTree(dirRes.getResponse().getContentAsString()).path("data");
        boolean foundHiddenDir = false;
        for (JsonNode item : dirData) {
            if (ownerId.equals(item.path("userId").asText())) {
                foundHiddenDir = true;
                assertTrue(item.has("searchVisibility"), "Directory entry missing searchVisibility: " + item);
                assertFalse(item.path("searchVisibility").asBoolean(), "Expected searchVisibility=false: " + item);
            }
        }
        assertTrue(foundHiddenDir, "Expected ownerId " + ownerId + " in directory: " + dirData);

        MvcResult talentsRes = mockMvc.perform(get("/api/talents"))
                .andExpect(status().isOk())
                .andReturn();
        JsonNode talentsData = objectMapper.readTree(talentsRes.getResponse().getContentAsString()).path("data");
        boolean foundHiddenTalent = false;
        for (JsonNode item : talentsData) {
            if (ownerId.equals(item.path("userId").asText())) {
                foundHiddenTalent = true;
                assertTrue(item.has("searchVisibility"), "Talent entry missing searchVisibility: " + item);
                assertFalse(item.path("searchVisibility").asBoolean(), "Expected searchVisibility=false: " + item);
            }
        }
        assertTrue(foundHiddenTalent, "Expected ownerId " + ownerId + " in talents");

        mockMvc.perform(get("/api/search").param("q", uniqueName))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.talents[?(@.userId=='" + ownerId + "')]").isEmpty());

        // Media visibility "connections" mode is accepted and enforced
        mockMvc.perform(patch("/api/settings/media-visibility")
                        .header("Authorization", "Bearer " + ownerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"photoPosts\":\"connections\",\"videoPosts\":\"connections\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.mediaPreferences.photoPosts").value("connections"))
                .andExpect(jsonPath("$.data.mediaPreferences.videoPosts").value("connections"));

        mockMvc.perform(patch("/api/profiles/me")
                        .header("Authorization", "Bearer " + ownerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"videos\":[{\"url\":\"/uploads/conn-reel.mp4\",\"name\":\"Conn Reel\"}],\"videoUrls\":[\"https://youtu.be/conn123\"]}"))
                .andExpect(status().isOk());

        // Photo post without explicit audience defaults to "connections"
        MvcResult postRes = mockMvc.perform(post("/api/posts")
                        .header("Authorization", "Bearer " + ownerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"content\":\"Connections only photo " + suffix + "\",\"type\":\"post\",\"media\":{\"url\":\"/uploads/conn.jpg\",\"kind\":\"image\"}}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.audience").value("connections"))
                .andExpect(jsonPath("$.data.engagementAllowed").value(true))
                .andExpect(jsonPath("$.data.likesDisabled").value(false))
                .andReturn();
        assertNotNull(postRes);

        // Stranger does NOT see connections-only photo post or profile videos
        String strangerFeed = mockMvc.perform(get("/api/posts")
                        .header("Authorization", "Bearer " + strangerToken))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        assertFalse(strangerFeed.contains("Connections only photo " + suffix));

        String strangerProfile = mockMvc.perform(get("/api/profiles/" + ownerId)
                        .header("Authorization", "Bearer " + strangerToken))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        assertFalse(strangerProfile.contains("conn-reel.mp4"));

        // Connected user DOES see connections-only photo post and profile videos
        String connFeed = mockMvc.perform(get("/api/posts")
                        .header("Authorization", "Bearer " + connToken))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        assertTrue(connFeed.contains("Connections only photo " + suffix));

        String connProfile = mockMvc.perform(get("/api/profiles/" + ownerId)
                        .header("Authorization", "Bearer " + connToken))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        assertTrue(connProfile.contains("conn-reel.mp4"));
    }

    @Test
    void notificationsIncludeSenderNameJobsReturn404AndAppliedAndGroupMessagesAccessible() throws Exception {
        long suffix = System.nanoTime();
        String senderEmail = "notif.sender." + suffix + "@truehunt.in";
        String receiverEmail = "notif.recv." + suffix + "@truehunt.in";

        JsonNode senderReg = registerUser("Raghavendra Rao", senderEmail, uniqueIndianPhone(), "IN", "+91");
        String senderToken = senderReg.path("token").asText();
        String senderId = senderReg.path("userId").asText();

        JsonNode recvReg = registerUser("Meenakshi Iyer", receiverEmail, uniqueIndianPhone(), "IN", "+91");
        String recvToken = recvReg.path("token").asText();
        String recvId = recvReg.path("userId").asText();

        // Endorsement request notification carries senderName
        mockMvc.perform(post("/api/notifications/endorsement-requests")
                        .header("Authorization", "Bearer " + senderToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "senderProfileId", senderId,
                                "recipientProfileIds", List.of(recvId)
                        ))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data[0].senderName").value("Raghavendra Rao"));

        MvcResult recvNotifRes = mockMvc.perform(get("/api/notifications")
                        .header("Authorization", "Bearer " + recvToken))
                .andExpect(status().isOk())
                .andReturn();
        JsonNode recvNotifs = objectMapper.readTree(recvNotifRes.getResponse().getContentAsString()).path("data");
        boolean foundEndorseReqNotif = false;
        for (JsonNode n : recvNotifs) {
            if ("endorsement_request".equals(n.path("type").asText())) {
                foundEndorseReqNotif = true;
                assertEquals("Raghavendra Rao", n.path("senderName").asText(), "Missing senderName in " + n);
            }
        }
        assertTrue(foundEndorseReqNotif, "Expected endorsement_request notification in " + recvNotifs);

        // Jobs: unknown ID returns 404; applied status reflects prior application
        mockMvc.perform(get("/api/jobs/non-existent-job-" + suffix))
                .andExpect(status().isNotFound());

        mockMvc.perform(post("/api/jobs/job-1/applications")
                        .header("Authorization", "Bearer " + senderToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "applicantName", "Raghavendra Rao",
                                "applicantEmail", senderEmail,
                                "portfolioLink", "https://truehunt.in/reel",
                                "pitchNote", "Interested in role"
                        ))))
                .andExpect(status().isOk());

        mockMvc.perform(get("/api/jobs/job-1")
                        .header("Authorization", "Bearer " + senderToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.applied").value(true));

        // Group conversation messages are accessible to group members (stored in followerUserIds)
        mockMvc.perform(post("/api/connections")
                        .header("Authorization", "Bearer " + senderToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("talentId", recvId))))
                .andExpect(status().isOk());

        MvcResult groupRes = mockMvc.perform(post("/api/connections/groups")
                        .header("Authorization", "Bearer " + senderToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "name", "Shoot Unit " + suffix,
                                "memberProfileIds", List.of(recvId)
                        ))))
                .andExpect(status().isOk())
                .andReturn();
        String groupId = objectMapper.readTree(groupRes.getResponse().getContentAsString())
                .path("data").path("id").asText();

        MvcResult convRes = mockMvc.perform(post("/api/connections/groups/" + groupId + "/conversation")
                        .header("Authorization", "Bearer " + senderToken))
                .andExpect(status().isOk())
                .andReturn();
        String conversationId = objectMapper.readTree(convRes.getResponse().getContentAsString())
                .path("data").path("id").asText();

        mockMvc.perform(post("/api/conversations/" + conversationId + "/messages")
                        .header("Authorization", "Bearer " + senderToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"content\":\"Call sheet ready\",\"direction\":\"outgoing\"}"))
                .andExpect(status().isOk());

        mockMvc.perform(get("/api/messages/" + conversationId)
                        .header("Authorization", "Bearer " + recvToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data[0].content").value("Call sheet ready"));
    }

    @Test
    void marketplaceValidationPriceUnitAndNotificationsMatchFrontendContract() throws Exception {
        long suffix = System.nanoTime();
        String ownerEmail = "mkt.owner." + suffix + "@truehunt.in";
        String buyerEmail = "mkt.buyer." + suffix + "@truehunt.in";
        String ownerToken = registerUser("Seller One", ownerEmail, uniqueIndianPhone(), "IN", "+91")
                .path("token").asText();
        String buyerToken = registerUser("Buyer Two", buyerEmail, uniqueIndianPhone(), "IN", "+91")
                .path("token").asText();

        // Unauthenticated marketplace call returns marketplace-specific message
        mockMvc.perform(get("/api/marketplace/listings"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.error.message").value("A valid sign-in is required to access the marketplace."));

        // Oversized field (>255 chars) returns 400 VALIDATION_ERROR instead of 409 CONFLICT
        String longName = "X".repeat(300);
        mockMvc.perform(post("/api/marketplace/listings")
                        .header("Authorization", "Bearer " + ownerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "listingType", "Selling",
                                "productName", longName,
                                "productType", "Camera Equipment",
                                "brand", "Sony",
                                "model", "FX6",
                                "condition", "Good",
                                "price", "200000",
                                "location", "Hyderabad",
                                "usage", "Light studio usage"
                        ))))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error.code").value("VALIDATION_ERROR"));

        // Selling listing with omitted priceUnit stores empty string rather than "Per day"
        MvcResult createRes = mockMvc.perform(post("/api/marketplace/listings")
                        .header("Authorization", "Bearer " + ownerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "listingType", "Selling",
                                "productName", "ARRI Alexa Mini",
                                "productType", "Camera Equipment",
                                "brand", "ARRI",
                                "model", "Mini LF",
                                "condition", "Good",
                                "price", "4500000",
                                "location", "Mumbai",
                                "usage", "Feature film package"
                        ))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.priceUnit").value(""))
                .andExpect(jsonPath("$.data.ownerId").isNotEmpty())
                .andReturn();
        String listingId = objectMapper.readTree(createRes.getResponse().getContentAsString())
                .path("data").path("id").asText();

        // Buyer shows interest; owner receives show-interest notification; owner accepts; buyer receives decision notification
        mockMvc.perform(post("/api/marketplace/listings/" + listingId + "/interest")
                        .header("Authorization", "Bearer " + buyerToken))
                .andExpect(status().isOk());

        // Repeat click should not create duplicate owner notification
        mockMvc.perform(post("/api/marketplace/listings/" + listingId + "/interest")
                        .header("Authorization", "Bearer " + buyerToken))
                .andExpect(status().isOk());

        MvcResult ownerNotifRes = mockMvc.perform(get("/api/notifications")
                        .header("Authorization", "Bearer " + ownerToken))
                .andExpect(status().isOk())
                .andReturn();
        JsonNode ownerNotifs = objectMapper.readTree(ownerNotifRes.getResponse().getContentAsString()).path("data");
        int showInterestNotifCount = 0;
        for (JsonNode n : ownerNotifs) {
            if ("marketplace".equals(n.path("type").asText())
                    && "New Interest in Your Marketplace Listing".equals(n.path("title").asText())
                    && n.path("message").asText().contains("ARRI Alexa Mini")) {
                showInterestNotifCount++;
                assertEquals("Buyer Two", n.path("senderName").asText());
            }
        }
        assertEquals(1, showInterestNotifCount, "Expected exactly one show-interest notification for listing owner: " + ownerNotifs);

        MvcResult interestsRes = mockMvc.perform(get("/api/marketplace/listings/" + listingId + "/interests")
                        .header("Authorization", "Bearer " + ownerToken))
                .andExpect(status().isOk())
                .andReturn();
        String interestId = objectMapper.readTree(interestsRes.getResponse().getContentAsString())
                .path("data").get(0).path("interestId").asText();

        mockMvc.perform(post("/api/marketplace/listings/" + listingId + "/interests/" + interestId + "/accept")
                        .header("Authorization", "Bearer " + ownerToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("ACCEPTED"));

        MvcResult buyerNotifRes = mockMvc.perform(get("/api/notifications")
                        .header("Authorization", "Bearer " + buyerToken))
                .andExpect(status().isOk())
                .andReturn();
        JsonNode buyerNotifs = objectMapper.readTree(buyerNotifRes.getResponse().getContentAsString()).path("data");
        boolean foundMarketplaceNotif = false;
        for (JsonNode n : buyerNotifs) {
            if ("marketplace".equals(n.path("type").asText())) {
                foundMarketplaceNotif = true;
                assertEquals("Marketplace Interest Accepted", n.path("title").asText(), "Unexpected notification: " + n);
            }
        }
        assertTrue(foundMarketplaceNotif, "Expected marketplace notification in " + buyerNotifs);

        // Clean up listing so sibling integration tests checking global count remain isolated
        mockMvc.perform(delete("/api/marketplace/listings/" + listingId)
                        .header("Authorization", "Bearer " + ownerToken))
                .andExpect(status().isOk());
    }

    @Test
    void newMarketplaceListingIsVisibleOnlyInMarketplaceAndNotifiesOnlyConnections() throws Exception {
        long suffix = System.nanoTime();
        String sellerEmail = "mkt.conn.seller." + suffix + "@truehunt.in";
        String connectedEmail = "mkt.conn.friend." + suffix + "@truehunt.in";
        String strangerEmail = "mkt.conn.stranger." + suffix + "@truehunt.in";

        JsonNode sellerReg = registerUser("Cinema Seller", sellerEmail, uniqueIndianPhone(), "IN", "+91");
        String sellerToken = sellerReg.path("token").asText();

        JsonNode connReg = registerUser("Connected Peer", connectedEmail, uniqueIndianPhone(), "IN", "+91");
        String connToken = connReg.path("token").asText();
        String connId = connReg.path("userId").asText();

        JsonNode strangerReg = registerUser("Non Connection", strangerEmail, uniqueIndianPhone(), "IN", "+91");
        String strangerToken = strangerReg.path("token").asText();

        // Connect seller and connected peer (stranger remains unconnected)
        mockMvc.perform(post("/api/connections")
                        .header("Authorization", "Bearer " + sellerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("talentId", connId))))
                .andExpect(status().isOk());

        // Seller creates a new listing
        String uniqueProduct = "Cooke Anamorphic Lens " + suffix;
        MvcResult createRes = mockMvc.perform(post("/api/marketplace/listings")
                        .header("Authorization", "Bearer " + sellerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.ofEntries(
                                Map.entry("listingType", "Rental"),
                                Map.entry("productName", uniqueProduct),
                                Map.entry("productType", "Lenses"),
                                Map.entry("brand", "ARRI"),
                                Map.entry("model", "Anamorphic/i"),
                                Map.entry("condition", "Good"),
                                Map.entry("price", "15000"),
                                Map.entry("priceUnit", "Per day"),
                                Map.entry("availability", "Available Now"),
                                Map.entry("location", "Hyderabad"),
                                Map.entry("usage", "Available for feature shoots")
                        ))))
                .andExpect(status().isOk())
                .andReturn();
        String listingId = objectMapper.readTree(createRes.getResponse().getContentAsString())
                .path("data").path("id").asText();

        // Visible to everyone in Marketplace (connected peer and stranger)
        String connMarketplace = mockMvc.perform(get("/api/marketplace/listings")
                        .header("Authorization", "Bearer " + connToken))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        assertTrue(connMarketplace.contains(uniqueProduct));

        String strangerMarketplace = mockMvc.perform(get("/api/marketplace/listings")
                        .header("Authorization", "Bearer " + strangerToken))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        assertTrue(strangerMarketplace.contains(uniqueProduct));

        // Does NOT appear in Home feed (/api/posts)
        String homeFeed = mockMvc.perform(get("/api/posts")
                        .header("Authorization", "Bearer " + connToken))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        assertFalse(homeFeed.contains(uniqueProduct));

        // Connected peer receives notification
        MvcResult connNotifRes = mockMvc.perform(get("/api/notifications")
                        .header("Authorization", "Bearer " + connToken))
                .andExpect(status().isOk())
                .andReturn();
        JsonNode connNotifs = objectMapper.readTree(connNotifRes.getResponse().getContentAsString()).path("data");
        boolean foundConnNotif = false;
        for (JsonNode n : connNotifs) {
            if ("marketplace".equals(n.path("type").asText())
                    && "New Marketplace Listing".equals(n.path("title").asText())
                    && n.path("message").asText().contains(uniqueProduct)) {
                foundConnNotif = true;
                assertEquals("Cinema Seller", n.path("senderName").asText());
            }
        }
        assertTrue(foundConnNotif, "Expected connection to receive marketplace listing notification: " + connNotifs);

        // Stranger and seller do NOT receive the new-listing notification
        String strangerNotifs = mockMvc.perform(get("/api/notifications")
                        .header("Authorization", "Bearer " + strangerToken))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        assertFalse(strangerNotifs.contains(uniqueProduct));

        String sellerNotifs = mockMvc.perform(get("/api/notifications")
                        .header("Authorization", "Bearer " + sellerToken))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        assertFalse(sellerNotifs.contains(uniqueProduct));

        // Clean up listing
        mockMvc.perform(delete("/api/marketplace/listings/" + listingId)
                        .header("Authorization", "Bearer " + sellerToken))
                .andExpect(status().isOk());
    }

    @Test
    void viewInterestsReturnsAllDistinctUsersWhoClickedShowInterest() throws Exception {
        long suffix = System.nanoTime();
        String ownerEmail = "mkt.multi.owner." + suffix + "@truehunt.in";
        String userOneEmail = "mkt.multi.u1." + suffix + "@truehunt.in";
        String userTwoEmail = "mkt.multi.u2." + suffix + "@truehunt.in";
        String userThreeDemoEmail = "mkt.multi.u3." + suffix + "@example.com";

        String ownerToken = registerUser("Listing Owner", ownerEmail, uniqueIndianPhone(), "IN", "+91")
                .path("token").asText();
        String userOneToken = registerUser("Interested One", userOneEmail, uniqueIndianPhone(), "IN", "+91")
                .path("token").asText();
        String userTwoToken = registerUser("Interested Two", userTwoEmail, uniqueIndianPhone(), "IN", "+91")
                .path("token").asText();
        // Also simulate a demo-token user without a persisted UserAccount/ProfileEntity
        String userThreeToken = "demo-token-" + userThreeDemoEmail;

        MvcResult createRes = mockMvc.perform(post("/api/marketplace/listings")
                        .header("Authorization", "Bearer " + ownerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.ofEntries(
                                Map.entry("listingType", "Rental"),
                                Map.entry("productName", "Costumes Package " + suffix),
                                Map.entry("productType", "Costumes"),
                                Map.entry("brand", "Nikon"),
                                Map.entry("model", "daf"),
                                Map.entry("condition", "Good"),
                                Map.entry("price", "1000"),
                                Map.entry("priceUnit", "Per week"),
                                Map.entry("availability", "Available Now"),
                                Map.entry("location", "Hyderabad"),
                                Map.entry("usage", "Period costume collection")
                        ))))
                .andExpect(status().isOk())
                .andReturn();
        String listingId = objectMapper.readTree(createRes.getResponse().getContentAsString())
                .path("data").path("id").asText();

        mockMvc.perform(post("/api/marketplace/listings/" + listingId + "/interest")
                        .header("Authorization", "Bearer " + userOneToken))
                .andExpect(status().isOk());
        mockMvc.perform(post("/api/marketplace/listings/" + listingId + "/interest")
                        .header("Authorization", "Bearer " + userTwoToken))
                .andExpect(status().isOk());
        mockMvc.perform(post("/api/marketplace/listings/" + listingId + "/interest")
                        .header("Authorization", "Bearer " + userThreeToken))
                .andExpect(status().isOk());

        // Owner sees interestCount = 3 on listing card
        MvcResult listingsRes = mockMvc.perform(get("/api/marketplace/listings")
                        .header("Authorization", "Bearer " + ownerToken))
                .andExpect(status().isOk())
                .andReturn();
        JsonNode listingsData = objectMapper.readTree(listingsRes.getResponse().getContentAsString()).path("data");
        int reportedCount = -1;
        for (JsonNode item : listingsData) {
            if (listingId.equals(item.path("id").asText())) {
                reportedCount = item.path("interestCount").asInt(-1);
            }
        }
        assertEquals(3, reportedCount);

        // View interests returns all 3 distinct users with unique IDs
        MvcResult interestsRes = mockMvc.perform(get("/api/marketplace/listings/" + listingId + "/interests")
                        .header("Authorization", "Bearer " + ownerToken))
                .andExpect(status().isOk())
                .andReturn();
        JsonNode interestsData = objectMapper.readTree(interestsRes.getResponse().getContentAsString()).path("data");
        assertEquals(3, interestsData.size(), "Expected all 3 interested users, got: " + interestsData);
        List<String> names = new java.util.ArrayList<>();
        java.util.Set<String> ids = new java.util.HashSet<>();
        for (JsonNode entry : interestsData) {
            names.add(entry.path("name").asText());
            ids.add(entry.path("id").asText());
        }
        assertTrue(names.contains("Interested One"));
        assertTrue(names.contains("Interested Two"));
        assertTrue(names.contains("mkt.multi.u3." + suffix));
        assertEquals(3, ids.size());

        // Accepting one interest sends ACCEPTED notification to them and REJECTED to all remaining requests
        String acceptedInterestId = null;
        for (JsonNode entry : interestsData) {
            if ("Interested One".equals(entry.path("name").asText())) {
                acceptedInterestId = entry.path("interestId").asText();
            }
        }
        assertNotNull(acceptedInterestId);

        // Create a second unrelated listing by the same owner with a pending interest from userTwo
        MvcResult otherListingRes = mockMvc.perform(post("/api/marketplace/listings")
                        .header("Authorization", "Bearer " + ownerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.ofEntries(
                                Map.entry("listingType", "Selling"),
                                Map.entry("productName", "Other Camera " + suffix),
                                Map.entry("productType", "Camera Equipment"),
                                Map.entry("brand", "Sony"),
                                Map.entry("model", "FX3"),
                                Map.entry("condition", "Good"),
                                Map.entry("price", "300000"),
                                Map.entry("location", "Hyderabad"),
                                Map.entry("usage", "Backup body")
                        ))))
                .andExpect(status().isOk())
                .andReturn();
        String otherListingId = objectMapper.readTree(otherListingRes.getResponse().getContentAsString())
                .path("data").path("id").asText();
        mockMvc.perform(post("/api/marketplace/listings/" + otherListingId + "/interest")
                        .header("Authorization", "Bearer " + userTwoToken))
                .andExpect(status().isOk());

        mockMvc.perform(post("/api/marketplace/listings/" + listingId + "/interests/" + acceptedInterestId + "/accept")
                        .header("Authorization", "Bearer " + ownerToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("ACCEPTED"));

        // Unrelated listing's interest remains PENDING
        mockMvc.perform(get("/api/marketplace/listings/" + otherListingId + "/interests")
                        .header("Authorization", "Bearer " + ownerToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data[0].status").value("PENDING"));

        mockMvc.perform(delete("/api/marketplace/listings/" + otherListingId)
                        .header("Authorization", "Bearer " + ownerToken))
                .andExpect(status().isOk());

        MvcResult afterAcceptRes = mockMvc.perform(get("/api/marketplace/listings/" + listingId + "/interests")
                        .header("Authorization", "Bearer " + ownerToken))
                .andExpect(status().isOk())
                .andReturn();
        JsonNode afterAcceptData = objectMapper.readTree(afterAcceptRes.getResponse().getContentAsString()).path("data");
        for (JsonNode entry : afterAcceptData) {
            if (acceptedInterestId.equals(entry.path("interestId").asText())) {
                assertEquals("ACCEPTED", entry.path("status").asText());
            } else {
                assertEquals("REJECTED", entry.path("status").asText(), "Remaining requests should be rejected: " + entry);
            }
        }

        String u1Notifs = mockMvc.perform(get("/api/notifications")
                        .header("Authorization", "Bearer " + userOneToken))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        assertTrue(u1Notifs.contains("Marketplace Interest Accepted"));

        String u2Notifs = mockMvc.perform(get("/api/notifications")
                        .header("Authorization", "Bearer " + userTwoToken))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        assertTrue(u2Notifs.contains("Marketplace Interest Declined"));

        String u3Notifs = mockMvc.perform(get("/api/notifications")
                        .header("Authorization", "Bearer " + userThreeToken))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        assertTrue(u3Notifs.contains("Marketplace Interest Declined"));

        // Listing responses for each interested user reflect ACCEPTED vs REJECTED interestStatus
        String u1Listings = mockMvc.perform(get("/api/marketplace/listings")
                        .header("Authorization", "Bearer " + userOneToken))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        assertTrue(u1Listings.contains("\"interestStatus\":\"ACCEPTED\""));

        String u2Listings = mockMvc.perform(get("/api/marketplace/listings")
                        .header("Authorization", "Bearer " + userTwoToken))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        assertTrue(u2Listings.contains("\"interestStatus\":\"REJECTED\""));

        // Non-owner cannot delete an interest entry; owner can delete it and interestCount updates
        String deletedInterestId = null;
        for (JsonNode entry : afterAcceptData) {
            if (!acceptedInterestId.equals(entry.path("interestId").asText())) {
                deletedInterestId = entry.path("interestId").asText();
                break;
            }
        }
        assertNotNull(deletedInterestId);

        mockMvc.perform(delete("/api/marketplace/listings/" + listingId + "/interests/" + deletedInterestId)
                        .header("Authorization", "Bearer " + userOneToken))
                .andExpect(status().isForbidden());

        mockMvc.perform(delete("/api/marketplace/listings/" + listingId + "/interests/" + deletedInterestId)
                        .header("Authorization", "Bearer " + ownerToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.interestId").value(deletedInterestId))
                .andExpect(jsonPath("$.data.deleted").value(true));

        MvcResult afterDeleteRes = mockMvc.perform(get("/api/marketplace/listings/" + listingId + "/interests")
                        .header("Authorization", "Bearer " + ownerToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.length()").value(2))
                .andReturn();
        assertFalse(afterDeleteRes.getResponse().getContentAsString().contains(deletedInterestId));

        String u1ListingsAfterDelete = mockMvc.perform(get("/api/marketplace/listings")
                        .header("Authorization", "Bearer " + userOneToken))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        assertTrue(u1ListingsAfterDelete.contains("\"interestStatus\":\"ACCEPTED\""));

        String u2ListingsAfterDelete = mockMvc.perform(get("/api/marketplace/listings")
                        .header("Authorization", "Bearer " + userTwoToken))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        assertTrue(u2ListingsAfterDelete.contains("\"interestStatus\":\"REJECTED\""));

        String u3ListingsAfterDelete = mockMvc.perform(get("/api/marketplace/listings")
                        .header("Authorization", "Bearer " + userThreeToken))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        assertTrue(u3ListingsAfterDelete.contains("\"interestStatus\":\"REJECTED\""));

        mockMvc.perform(delete("/api/marketplace/listings/" + listingId)
                        .header("Authorization", "Bearer " + ownerToken))
                .andExpect(status().isOk());
    }

    @Test
    void settingsVisibilityPublicConnectionsAndPrivateEnforcedEndToEnd() throws Exception {
        long suffix = System.nanoTime();
        String ownerEmail = "vis.e2e.owner." + suffix + "@truehunt.in";
        String connEmail = "vis.e2e.conn." + suffix + "@truehunt.in";
        String strangerEmail = "vis.e2e.stranger." + suffix + "@truehunt.in";

        JsonNode ownerReg = registerUser("Vis E2E Owner", ownerEmail, uniqueIndianPhone(), "IN", "+91");
        String ownerToken = ownerReg.path("token").asText();
        String ownerId = ownerReg.path("userId").asText();

        JsonNode connReg = registerUser("Vis E2E Conn", connEmail, uniqueIndianPhone(), "IN", "+91");
        String connToken = connReg.path("token").asText();
        String connId = connReg.path("userId").asText();

        JsonNode strangerReg = registerUser("Vis E2E Stranger", strangerEmail, uniqueIndianPhone(), "IN", "+91");
        String strangerToken = strangerReg.path("token").asText();

        mockMvc.perform(post("/api/connections")
                        .header("Authorization", "Bearer " + ownerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("talentId", connId))))
                .andExpect(status().isOk());

        mockMvc.perform(patch("/api/profiles/me")
                        .header("Authorization", "Bearer " + ownerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"videos\":[{\"url\":\"/uploads/vis-reel.mp4\",\"name\":\"Vis Reel\"}],\"videoUrls\":[\"https://youtu.be/vis" + suffix + "\"],\"websiteUrl\":\"https://portfolio.example.com/" + suffix + "\"}"))
                .andExpect(status().isOk());

        // 1. Set photoPosts=connections, videoPosts=private, externalUrls=public
        mockMvc.perform(patch("/api/settings/media-visibility")
                        .header("Authorization", "Bearer " + ownerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"photoPosts\":\"connections\",\"videoPosts\":\"private\",\"externalUrls\":\"public\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.mediaPreferences.photoPosts").value("connections"))
                .andExpect(jsonPath("$.data.mediaPreferences.videoPosts").value("private"))
                .andExpect(jsonPath("$.data.mediaPreferences.externalUrls").value("public"));

        // Create posts without explicit audience override (default composer behavior)
        String photoText = "VisE2E photo " + suffix;
        String videoText = "VisE2E video " + suffix;
        String urlText = "VisE2E link https://example.com/" + suffix;

        MvcResult photoRes = mockMvc.perform(post("/api/posts")
                        .header("Authorization", "Bearer " + ownerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"content\":\"" + photoText + "\",\"type\":\"post\",\"media\":{\"url\":\"/uploads/vis-" + suffix + ".jpg\",\"kind\":\"image\"}}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.audience").value("connections"))
                .andReturn();
        String photoPostId = objectMapper.readTree(photoRes.getResponse().getContentAsString()).path("data").path("id").asText();

        mockMvc.perform(post("/api/posts")
                        .header("Authorization", "Bearer " + ownerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"content\":\"" + videoText + "\",\"type\":\"post\",\"media\":{\"url\":\"/uploads/vis-" + suffix + ".mp4\",\"kind\":\"video\"}}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.audience").value("private"));

        mockMvc.perform(post("/api/posts")
                        .header("Authorization", "Bearer " + ownerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"content\":\"" + urlText + "\",\"type\":\"post\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.audience").value("public"));

        // Connection saves the photo post while connected
        mockMvc.perform(post("/api/posts/" + photoPostId + "/save")
                        .header("Authorization", "Bearer " + connToken))
                .andExpect(status().isOk());

        // Owner sees all 3 posts
        String ownerFeed = mockMvc.perform(get("/api/posts").header("Authorization", "Bearer " + ownerToken))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        assertTrue(ownerFeed.contains(photoText));
        assertTrue(ownerFeed.contains(videoText));
        assertTrue(ownerFeed.contains(urlText));

        // Connection sees photo (connections) & url (public), NOT video (private)
        String connFeed = mockMvc.perform(get("/api/posts").header("Authorization", "Bearer " + connToken))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        assertTrue(connFeed.contains(photoText));
        assertFalse(connFeed.contains(videoText));
        assertTrue(connFeed.contains(urlText));

        String connSearch = mockMvc.perform(get("/api/search").param("q", "VisE2E")
                        .header("Authorization", "Bearer " + connToken))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        assertTrue(connSearch.contains(photoText));
        assertFalse(connSearch.contains(videoText));
        assertTrue(connSearch.contains(urlText));

        // Connection sees websiteUrl (public), NOT showreel (private) on talents
        String connTalent = mockMvc.perform(get("/api/talents/" + ownerId)
                        .header("Authorization", "Bearer " + connToken))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        assertTrue(connTalent.contains("portfolio.example.com/" + suffix));
        assertFalse(connTalent.contains("youtu.be/vis" + suffix));

        // Stranger sees ONLY url (public), NOT photo (connections) and NOT video (private)
        String strangerFeed = mockMvc.perform(get("/api/posts").header("Authorization", "Bearer " + strangerToken))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        assertFalse(strangerFeed.contains(photoText));
        assertFalse(strangerFeed.contains(videoText));
        assertTrue(strangerFeed.contains(urlText));

        // Multi-attribute post (photo + URL): photoPosts=private + externalUrls=public -> stays private
        String photoAndUrlText = "VisE2E combo https://example.org/" + suffix;
        mockMvc.perform(patch("/api/settings/media-visibility")
                        .header("Authorization", "Bearer " + ownerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"photoPosts\":\"private\"}"))
                .andExpect(status().isOk());

        mockMvc.perform(post("/api/posts")
                        .header("Authorization", "Bearer " + ownerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"content\":\"" + photoAndUrlText + "\",\"type\":\"post\",\"media\":{\"url\":\"/uploads/combo-" + suffix + ".jpg\",\"kind\":\"image\"}}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.audience").value("private"));

        mockMvc.perform(patch("/api/settings/media-visibility")
                        .header("Authorization", "Bearer " + ownerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"externalUrls\":\"public\"}"))
                .andExpect(status().isOk());

        // Combo post must remain private (photoPosts=private) and connection's saved photo post is now unavailable
        String connFeedAfterPrivate = mockMvc.perform(get("/api/posts").header("Authorization", "Bearer " + connToken))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        assertFalse(connFeedAfterPrivate.contains(photoAndUrlText));
        assertFalse(connFeedAfterPrivate.contains(photoText));

        String connSavedAfterPrivate = mockMvc.perform(get("/api/posts/saved").header("Authorization", "Bearer " + connToken))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        assertFalse(connSavedAfterPrivate.contains(photoText));
        assertTrue(connSavedAfterPrivate.contains("\"ownerRemoved\":true"));

        // Switching all 3 back to public shows them to stranger & anonymous
        mockMvc.perform(patch("/api/settings/media-visibility")
                        .header("Authorization", "Bearer " + ownerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"photoPosts\":\"public\",\"videoPosts\":\"public\",\"externalUrls\":\"public\"}"))
                .andExpect(status().isOk());

        String strangerFeedAllPublic = mockMvc.perform(get("/api/posts").header("Authorization", "Bearer " + strangerToken))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        assertTrue(strangerFeedAllPublic.contains(photoText));
        assertTrue(strangerFeedAllPublic.contains(videoText));
        assertTrue(strangerFeedAllPublic.contains(urlText));
        assertTrue(strangerFeedAllPublic.contains(photoAndUrlText));
    }
}
