package com.truehunt.social.service;

import com.truehunt.social.dto.CreatePostRequest;
import com.truehunt.social.dto.CreateConversationRequest;
import com.truehunt.social.dto.InvestorAccessRequestDto;
import com.truehunt.social.exception.UnauthorizedException;
import com.truehunt.social.model.InvestorAccessRequestEntity;
import com.truehunt.social.model.NotificationEntity;
import com.truehunt.social.model.UserAccountEntity;
import com.truehunt.social.repository.InvestorAccessRequestRepository;
import com.truehunt.social.repository.UserAccountRepository;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class InvestorAccessServiceTest {

    @Test
    void interestCreatesConversationAndEndorsementNotificationForInvestor() {
        InvestorAccessRequestRepository requestRepository = mock(InvestorAccessRequestRepository.class);
        UserAccountRepository userAccountRepository = mock(UserAccountRepository.class);
        ConversationService conversationService = mock(ConversationService.class);
        NotificationService notificationService = mock(NotificationService.class);
        InvestorAccessRequestEntity listing = new InvestorAccessRequestEntity();
        listing.setApplicantEmail("investor@example.com");
        listing.setStatus("PUBLISHED");
        when(requestRepository.findById(12L)).thenReturn(Optional.of(listing));

        UserAccountEntity sender = new UserAccountEntity();
        sender.setEmail("sender@example.com");
        sender.setName("Ava Actor");
        UserAccountEntity owner = new UserAccountEntity();
        owner.setEmail("investor@example.com");
        owner.setPublicUserId("THSC12345");
        when(userAccountRepository.findByEmail("sender@example.com")).thenReturn(Optional.of(sender));
        when(userAccountRepository.findByEmail("investor@example.com")).thenReturn(Optional.of(owner));

        Map<String, Object> conversation = Map.of(
                "id", 99L,
                "thread", List.of(Map.of("content", "Ava Actor is interested in investing in your project."))
        );
        when(conversationService.createConversation(any(CreateConversationRequest.class), eq("sender@example.com")))
                .thenReturn(conversation);
        when(notificationService.createNotification(
                "investor@example.com",
                "Investor Interest",
                "Ava Actor is interested in investing in your project.",
                "investor-interest"
        )).thenReturn(new NotificationEntity(
                "investor@example.com",
                "Investor Interest",
                "Ava Actor is interested in investing in your project.",
                "investor-interest"
        ));

        Map<String, Object> result = new InvestorAccessService(
                requestRepository,
                userAccountRepository,
                mock(PostService.class),
                conversationService,
                notificationService
        ).sendInvestorInterest(12L, "sender@example.com");

        assertEquals(conversation, result.get("conversation"));
        assertEquals("Ava Actor is interested in investing in your project.", result.get("message"));
        ArgumentCaptor<CreateConversationRequest> requestCaptor = ArgumentCaptor.forClass(CreateConversationRequest.class);
        verify(conversationService).createConversation(requestCaptor.capture(), eq("sender@example.com"));
        assertEquals("THSC12345", requestCaptor.getValue().getRecipient());
        assertEquals("Ava Actor is interested in investing in your project.",
                requestCaptor.getValue().getMessageText());
        verify(notificationService).createNotification(
                "investor@example.com",
                "Investor Interest",
                "Ava Actor is interested in investing in your project.",
                "investor-interest"
        );
    }

    @Test
    void publishesInvestorProfileAndCreatesFeedPost() {
        InvestorAccessRequestRepository requestRepository = mock(InvestorAccessRequestRepository.class);
        UserAccountRepository userAccountRepository = mock(UserAccountRepository.class);
        PostService postService = mock(PostService.class);
        String email = "investor@example.com";
        UserAccountEntity account = new UserAccountEntity();
        account.setId(7L);
        account.setEmail(email);
        account.setPublicUserId("THSC12345");

        when(userAccountRepository.findByEmail(email)).thenReturn(Optional.of(account));
        when(requestRepository.findFirstByApplicantEmailIgnoreCaseOrderByCreatedAtDesc(email))
                .thenReturn(Optional.empty());
        when(requestRepository.save(any(InvestorAccessRequestEntity.class))).thenAnswer(invocation -> {
            InvestorAccessRequestEntity entity = invocation.getArgument(0);
            entity.setId(12L);
            return entity;
        });
        when(postService.createPost(any(CreatePostRequest.class), eq(email)))
                .thenReturn(Map.of("id", 21L));

        InvestorAccessRequestDto request = new InvestorAccessRequestDto();
        request.setName("Ava Investor");
        request.setBudget("$100,000");
        request.setRole("Investor");
        request.setDescription("Backing independent film projects.");
        request.setConsentAccepted(true);

        Map<String, Object> result = new InvestorAccessService(
                requestRepository,
                userAccountRepository,
                postService,
                mock(ConversationService.class),
                mock(NotificationService.class)
        ).submit(email, request);

        assertEquals("PUBLISHED", result.get("status"));
        assertEquals("", result.get("mobileNumber"));
        assertEquals("Backing independent film projects.", result.get("description"));
        assertEquals(Map.of("id", 21L), result.get("feedPost"));

        ArgumentCaptor<CreatePostRequest> feedPostCaptor = ArgumentCaptor.forClass(CreatePostRequest.class);
        verify(postService).createPost(feedPostCaptor.capture(), eq(email));
        assertEquals("post", feedPostCaptor.getValue().getType());
        assertEquals(12L, feedPostCaptor.getValue().getInvestorProfileId());
        assertEquals("Role: Investor\nInvestment budget: ₹100,000\n\nBacking independent film projects.",
                feedPostCaptor.getValue().getContent());
    }

    @Test
    void updatesPublishedInvestorProfileAndItsFeedPost() {
        InvestorAccessRequestRepository requestRepository = mock(InvestorAccessRequestRepository.class);
        UserAccountRepository userAccountRepository = mock(UserAccountRepository.class);
        PostService postService = mock(PostService.class);
        String email = "investor@example.com";
        InvestorAccessRequestEntity existing = new InvestorAccessRequestEntity();
        existing.setId(12L);
        existing.setApplicantAccountId(7L);
        existing.setApplicantEmail(email);
        existing.setMobileNumber("5551234567");
        existing.setFeedPostId(21L);
        existing.setStatus("PUBLISHED");
        when(userAccountRepository.findByEmail(email)).thenReturn(Optional.of(new UserAccountEntity()));
        when(requestRepository.findFirstByApplicantEmailIgnoreCaseOrderByCreatedAtDesc(email))
                .thenReturn(Optional.of(existing));
        when(requestRepository.save(any(InvestorAccessRequestEntity.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));
        when(postService.updatePost(eq("21"), any(CreatePostRequest.class), eq(email)))
                .thenReturn(Map.of("id", 21L, "content", "updated feed post"));

        InvestorAccessRequestDto request = new InvestorAccessRequestDto();
        request.setName("Ava Investor");
        request.setBudget("$250,000");
        request.setRole("Investor");
        request.setDescription("Backing new independent film projects.");
        request.setConsentAccepted(true);

        Map<String, Object> result = new InvestorAccessService(
                requestRepository,
                userAccountRepository,
                postService,
                mock(ConversationService.class),
                mock(NotificationService.class)
        ).submit(email, request);

        assertEquals("Ava Investor", result.get("name"));
        assertEquals("$250,000", result.get("budget"));
        assertEquals("5551234567", result.get("mobileNumber"));
        assertEquals(Map.of("id", 21L, "content", "updated feed post"), result.get("feedPost"));
        ArgumentCaptor<CreatePostRequest> feedPostCaptor = ArgumentCaptor.forClass(CreatePostRequest.class);
        verify(postService).updatePost(eq("21"), feedPostCaptor.capture(), eq(email));
        assertEquals(12L, feedPostCaptor.getValue().getInvestorProfileId());
        assertEquals("Role: Investor\nInvestment budget: ₹250,000\n\nBacking new independent film projects.",
                feedPostCaptor.getValue().getContent());
        verify(postService, never()).createPost(any(CreatePostRequest.class), eq(email));
    }

    @Test
    void publicListingsExcludeContactAndAccountIdentifiers() {
        InvestorAccessRequestRepository requestRepository = mock(InvestorAccessRequestRepository.class);
        InvestorAccessRequestEntity entity = new InvestorAccessRequestEntity();
        entity.setId(12L);
        entity.setName("Ava Investor");
        entity.setApplicantEmail("investor@example.com");
        entity.setUserId("THSC12345");
        entity.setMobileNumber("5551234567");
        entity.setRole("Investor");
        entity.setDescription("Backing independent film projects.");
        entity.setBudget("$100,000");
        entity.setCreatedAt(LocalDateTime.now());
        when(requestRepository.findAllByStatusOrderByCreatedAtDesc("PUBLISHED")).thenReturn(List.of(entity));

        List<Map<String, Object>> listings = new InvestorAccessService(
                requestRepository,
                mock(UserAccountRepository.class),
                mock(PostService.class),
                mock(ConversationService.class),
                mock(NotificationService.class)
        ).getPublishedListings("viewer@example.com");

        Map<String, Object> listing = listings.get(0);
        assertEquals("Ava Investor", listing.get("name"));
        assertEquals("Investor", listing.get("role"));
        assertEquals("Backing independent film projects.", listing.get("description"));
        assertEquals("₹100,000", listing.get("budget"));
        assertFalse(listing.containsKey("mobileNumber"));
        assertFalse(listing.containsKey("email"));
        assertFalse(listing.containsKey("userId"));
        assertFalse(listing.containsKey("feedPostId"));
        assertFalse((Boolean) listing.get("isMine"));
    }

    @Test
    void publicListingsDoNotExposeBudgetWhenItDuplicatesTheMobileNumber() {
        InvestorAccessRequestRepository requestRepository = mock(InvestorAccessRequestRepository.class);
        InvestorAccessRequestEntity entity = new InvestorAccessRequestEntity();
        entity.setId(12L);
        entity.setApplicantEmail("investor@example.com");
        entity.setName("Ava Investor");
        entity.setMobileNumber("+1 (555) 123-4567");
        entity.setBudget("5551234567");
        entity.setRole("Investor");
        entity.setDescription("Backing independent film projects.");
        when(requestRepository.findAllByStatusOrderByCreatedAtDesc("PUBLISHED")).thenReturn(List.of(entity));

        Map<String, Object> listing = new InvestorAccessService(
                requestRepository,
                mock(UserAccountRepository.class),
                mock(PostService.class),
                mock(ConversationService.class),
                mock(NotificationService.class)
        ).getPublishedListings("viewer@example.com").get(0);

        assertFalse(listing.containsKey("budget"));
        assertFalse(listing.containsKey("mobileNumber"));
    }

    @Test
    void deletingPublishedPostRemovesItsListing() {
        InvestorAccessRequestRepository requestRepository = mock(InvestorAccessRequestRepository.class);
        InvestorAccessRequestEntity entity = new InvestorAccessRequestEntity();
        entity.setId(12L);
        entity.setApplicantEmail("investor@example.com");
        entity.setStatus("PUBLISHED");
        entity.setFeedPostId(21L);
        when(requestRepository.findFirstByFeedPostIdAndApplicantEmailIgnoreCase(21L, "investor@example.com"))
                .thenReturn(Optional.of(entity));

        boolean withdrawn = new InvestorAccessService(
                requestRepository,
                mock(UserAccountRepository.class),
                mock(PostService.class),
                mock(ConversationService.class),
                mock(NotificationService.class)
        ).deletePublishedListingForDeletedPost("21", "investor@example.com");

        assertTrue(withdrawn);
        verify(requestRepository).delete(entity);
        verify(requestRepository, never()).save(entity);
    }

    @Test
    void ownerCanDeleteListingAndLinkedFeedPost() {
        InvestorAccessRequestRepository requestRepository = mock(InvestorAccessRequestRepository.class);
        PostService postService = mock(PostService.class);
        InvestorAccessRequestEntity entity = new InvestorAccessRequestEntity();
        entity.setId(12L);
        entity.setApplicantEmail("investor@example.com");
        entity.setStatus("PUBLISHED");
        entity.setFeedPostId(21L);
        when(requestRepository.findById(12L)).thenReturn(Optional.of(entity));

        Map<String, Object> result = new InvestorAccessService(
                requestRepository,
                mock(UserAccountRepository.class),
                postService,
                mock(ConversationService.class),
                mock(NotificationService.class)
        ).deletePublishedListing(12L, "investor@example.com");

        assertEquals(12L, result.get("id"));
        assertEquals(21L, result.get("feedPostId"));
        verify(postService).deletePostIfPresent("21", "investor@example.com");
        verify(requestRepository).delete(entity);
    }

    @Test
    void otherUsersCannotDeleteInvestorListing() {
        InvestorAccessRequestRepository requestRepository = mock(InvestorAccessRequestRepository.class);
        InvestorAccessRequestEntity entity = new InvestorAccessRequestEntity();
        entity.setId(12L);
        entity.setApplicantEmail("investor@example.com");
        when(requestRepository.findById(12L)).thenReturn(Optional.of(entity));
        PostService postService = mock(PostService.class);

        InvestorAccessService service = new InvestorAccessService(
                requestRepository,
                mock(UserAccountRepository.class),
                postService,
                mock(ConversationService.class),
                mock(NotificationService.class)
        );

        assertThrows(UnauthorizedException.class, () -> service.deletePublishedListing(12L, "other@example.com"));
        verify(postService, never()).deletePostIfPresent(any(), any());
        verify(requestRepository, never()).delete(entity);
    }
}
