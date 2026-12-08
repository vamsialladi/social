package com.truehunt.social.service;

import com.truehunt.social.dto.CreatePostRequest;
import com.truehunt.social.exception.BadRequestException;
import com.truehunt.social.exception.UnauthorizedException;
import com.truehunt.social.model.OpportunityApplicationEntity;
import com.truehunt.social.model.NotificationEntity;
import com.truehunt.social.model.PostEntity;
import com.truehunt.social.model.ProfileEntity;
import com.truehunt.social.repository.NotificationRepository;
import com.truehunt.social.repository.OpportunityApplicationRepository;
import com.truehunt.social.repository.PostRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentCaptor.forClass;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.mockito.Mockito.never;

class PostServiceOpportunityModerationTest {

    private PostRepository postRepository;
    private OpportunityApplicationRepository opportunityApplicationRepository;
    private NotificationRepository notificationRepository;
    private ProfileService profileService;
    private PostService postService;
    private ProfileEntity ownerProfile;

    @BeforeEach
    void setUp() {
        postRepository = mock(PostRepository.class);
        opportunityApplicationRepository = mock(OpportunityApplicationRepository.class);
        notificationRepository = mock(NotificationRepository.class);
        profileService = mock(ProfileService.class);
        postService = new PostService(
                postRepository,
                opportunityApplicationRepository,
                notificationRepository,
                profileService
        );

        ownerProfile = new ProfileEntity();
        ownerProfile.setUserId("owner-1");
        ownerProfile.setEmail("owner@example.com");
        when(profileService.findCurrentProfile("owner@example.com")).thenReturn(ownerProfile);
        when(postRepository.save(any(PostEntity.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));
    }

    @Test
    void savesTextOnlyOpportunity() {
        CreatePostRequest request = new CreatePostRequest();
        request.setType("opportunity");
        request.setTitle("Upcoming Film");
        request.setContent("Hero / Lead · Feature Film");
        request.setOpportunityDetails(Map.of("actingRole", "Hero / Lead"));

        Map<String, Object> created = postService.createPost(request, "owner@example.com");

        assertEquals("opportunity", created.get("type"));
        assertEquals("Upcoming Film", created.get("title"));
        assertEquals(Map.of("actingRole", "Hero / Lead"), created.get("opportunityDetails"));
        assertNull(created.get("media"));
        verify(postRepository).save(any(PostEntity.class));
    }

    @Test
    void preservesOpportunityImageSeparatelyFromDetails() {
        CreatePostRequest request = new CreatePostRequest();
        request.setType("opportunity");
        request.setContent("Casting call");
        request.setMedia(Map.of("url", "/uploads/audition.jpg", "kind", "image"));
        Map<String, Object> details = Map.of(
                "actingRole", "Hero / Lead",
                "languagesKnown", List.of("Telugu", "English"),
                "guardianPermission", false
        );
        request.setOpportunityDetails(details);

        Map<String, Object> created = postService.createPost(request, "owner@example.com");

        assertEquals("/uploads/audition.jpg", ((Map<?, ?>) created.get("media")).get("url"));
        assertEquals(details, created.get("opportunityDetails"));
    }

    @Test
    void updatesOpportunityWithoutAProjectName() {
        PostEntity existing = new PostEntity();
        existing.setId(15L);
        existing.setAuthorId(ownerProfile.getUserId());
        existing.setType("opportunity");
        when(postRepository.findById(15L)).thenReturn(Optional.of(existing));

        CreatePostRequest request = new CreatePostRequest();
        request.setTitle("");
        request.setContent("Feature Film");
        request.setOpportunityDetails(Map.of("projectName", ""));

        Map<String, Object> updated = postService.updateOpportunity("15", request, "owner@example.com");

        assertEquals("", updated.get("title"));
        verify(postRepository).save(existing);
    }

    @Test
    void acceptsImageOnlyPost() {
        CreatePostRequest request = new CreatePostRequest();
        request.setType("post");
        request.setMedia(Map.of("url", "/uploads/photo.jpg", "kind", "image"));

        Map<String, Object> created = postService.createPost(request, "owner@example.com");

        assertEquals("", created.get("content"));
        assertEquals("/uploads/photo.jpg", ((Map<?, ?>) created.get("media")).get("url"));
        verify(postRepository).save(any(PostEntity.class));
    }

    @Test
    void rejectsPostWithoutTextOrMediaUrl() {
        CreatePostRequest request = new CreatePostRequest();
        request.setType("post");
        request.setMedia(Map.of("kind", "image"));

        assertThrows(
                BadRequestException.class,
                () -> postService.createPost(request, "owner@example.com")
        );
    }

    @Test
    void appliesOncePerApplicantAndReturnsPersonalAppliedState() {
        PostEntity opportunity = new PostEntity();
        opportunity.setId(42L);
        opportunity.setType("opportunity");
        opportunity.setApplicationsCount(3);
        when(postRepository.findById(42L)).thenReturn(Optional.of(opportunity));
        when(opportunityApplicationRepository.existsByPostIdAndApplicantIdentity(42L, "applicant@example.com"))
                .thenReturn(false);
        when(opportunityApplicationRepository.save(any(OpportunityApplicationEntity.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));

        Map<String, Object> response = postService.applyToOpportunity("42", " APPLICANT@example.com ");

        assertEquals(true, response.get("applied"));
        assertEquals(4, response.get("applicationsCount"));
        verify(opportunityApplicationRepository).save(any(OpportunityApplicationEntity.class));
    }

    @Test
    void acceptsApplicationsFromMultipleApplicantsForTheSameOpportunity() {
        PostEntity opportunity = new PostEntity();
        opportunity.setId(42L);
        opportunity.setType("opportunity");
        opportunity.setApplicationsCount(0);
        when(postRepository.findById(42L)).thenReturn(Optional.of(opportunity));
        when(opportunityApplicationRepository.existsByPostIdAndApplicantIdentity(42L, "first@example.com"))
                .thenReturn(false);
        when(opportunityApplicationRepository.existsByPostIdAndApplicantIdentity(42L, "second@example.com"))
                .thenReturn(false);
        when(opportunityApplicationRepository.save(any(OpportunityApplicationEntity.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));

        postService.applyToOpportunity("42", "first@example.com");
        postService.applyToOpportunity("42", "second@example.com");

        var applicationCaptor = forClass(OpportunityApplicationEntity.class);
        verify(opportunityApplicationRepository, times(2)).save(applicationCaptor.capture());
        assertEquals(
                List.of("first@example.com", "second@example.com"),
                applicationCaptor.getAllValues().stream()
                        .map(OpportunityApplicationEntity::getApplicantIdentity)
                        .toList()
        );
        assertEquals(2, opportunity.getApplicationsCount());
    }

    @Test
    void notifiesApplicantAndCastingPostOwnerWhenApplicationIsSubmitted() {
        PostEntity opportunity = new PostEntity();
        opportunity.setId(42L);
        opportunity.setType("opportunity");
        opportunity.setTitle("Fashion Model Required");
        opportunity.setAuthorId("owner-profile-1");
        opportunity.setAuthorName("Studio Producer");
        opportunity.setOpportunityDetails(Map.of("projectCampaignName", "Summer Campaign"));
        when(profileService.findCurrentProfile("owner-profile-1")).thenReturn(ownerProfile);
        when(postRepository.findById(42L)).thenReturn(Optional.of(opportunity));
        when(opportunityApplicationRepository.existsByPostIdAndApplicantIdentity(42L, "applicant@example.com"))
                .thenReturn(false);
        when(opportunityApplicationRepository.save(any(OpportunityApplicationEntity.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));
        when(postRepository.save(any(PostEntity.class))).thenAnswer(invocation -> invocation.getArgument(0));

        postService.applyToOpportunity(
                "42",
                "applicant@example.com",
                Map.of("applicantName", "Nia Rao")
        );

        var notificationCaptor = forClass(NotificationEntity.class);
        verify(notificationRepository, times(2)).save(notificationCaptor.capture());
        List<NotificationEntity> notifications = notificationCaptor.getAllValues();
        NotificationEntity applicantNotification = notifications.stream()
                .filter(notification -> "applicant@example.com".equals(notification.getRecipientId()))
                .findFirst()
                .orElseThrow();
        NotificationEntity ownerNotification = notifications.stream()
                .filter(notification -> "owner@example.com".equals(notification.getRecipientId()))
                .findFirst()
                .orElseThrow();
        assertEquals("Application Sent", applicantNotification.getTitle());
        assertEquals(true, applicantNotification.getMessage().contains("Fashion Model Required"));
        assertEquals("New Application Received", ownerNotification.getTitle());
        assertEquals(true, ownerNotification.getMessage().contains("Nia Rao"));
    }

    @Test
    void cancelsOnlyTheMatchingApplicantsApplication() {
        PostEntity opportunity = new PostEntity();
        opportunity.setId(42L);
        opportunity.setType("opportunity");
        opportunity.setApplicationsCount(3);
        OpportunityApplicationEntity application =
                new OpportunityApplicationEntity(42L, "applicant@example.com");
        when(postRepository.findById(42L)).thenReturn(Optional.of(opportunity));
        when(opportunityApplicationRepository.findByPostIdAndApplicantIdentity(42L, "applicant@example.com"))
                .thenReturn(Optional.of(application));

        Map<String, Object> response = postService.cancelOpportunityApplication("42", "APPLICANT@example.com");

        assertEquals(false, response.get("applied"));
        assertEquals(2, response.get("applicationsCount"));
        verify(opportunityApplicationRepository).delete(application);
    }

    @Test
    void ownerCanViewApplicantNameAndApplicationDetails() {
        PostEntity opportunity = new PostEntity();
        opportunity.setId(42L);
        opportunity.setAuthorId("owner@example.com");
        opportunity.setType("opportunity");
        OpportunityApplicationEntity application =
                new OpportunityApplicationEntity(42L, "applicant@example.com");
        application.setId(9L);
        application.setApplicantName("Applicant Name");
        application.setNote("{\"currentLocation\":\"Hyderabad\"}");
        when(postRepository.findById(42L)).thenReturn(Optional.of(opportunity));
        when(opportunityApplicationRepository.findAllByPostIdOrderByAppliedAtDesc(42L))
                .thenReturn(List.of(application));

        List<Map<String, Object>> applications =
                postService.getOpportunityApplications("42", "owner@example.com");

        assertEquals(1, applications.size());
        assertEquals("Applicant Name", applications.get(0).get("applicantName"));
        assertEquals("applicant@example.com", applications.get(0).get("applicantId"));
        assertEquals(
                "Hyderabad",
                ((Map<?, ?>) applications.get(0).get("applicationDetails")).get("currentLocation")
        );
        assertEquals(false, applications.get(0).get("shortlisted"));
        assertEquals(false, applications.get(0).get("shortlistDecisionMade"));
    }

    @Test
    void nonOwnerCannotViewCastingApplications() {
        PostEntity opportunity = new PostEntity();
        opportunity.setId(42L);
        opportunity.setAuthorId("owner@example.com");
        opportunity.setType("opportunity");
        when(postRepository.findById(42L)).thenReturn(Optional.of(opportunity));

        assertThrows(
                UnauthorizedException.class,
                () -> postService.getOpportunityApplications("42", "other@example.com")
        );
    }

    @Test
    void ownerCanSelectShortlistStatusForApplicationOnTheirPost() {
        PostEntity opportunity = new PostEntity();
        opportunity.setId(42L);
        opportunity.setAuthorId("owner@example.com");
        opportunity.setTitle("Summer Campaign");
        opportunity.setType("opportunity");
        OpportunityApplicationEntity application =
                new OpportunityApplicationEntity(42L, "applicant@example.com");
        application.setId(9L);
        when(postRepository.findById(42L)).thenReturn(Optional.of(opportunity));
        when(opportunityApplicationRepository.findByIdAndPostIdForUpdate(9L, 42L))
                .thenReturn(Optional.of(application));
        when(opportunityApplicationRepository.save(any(OpportunityApplicationEntity.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));

        Map<String, Object> response = postService.updateOpportunityApplicationShortlist(
                "42",
                "9",
                true,
                "owner@example.com"
        );

        assertEquals(true, response.get("shortlisted"));
        verify(opportunityApplicationRepository).save(application);
        var notificationCaptor = forClass(NotificationEntity.class);
        verify(notificationRepository).save(notificationCaptor.capture());
        NotificationEntity notification = notificationCaptor.getValue();
        assertEquals("applicant@example.com", notification.getRecipientId());
        assertEquals("Application Shortlisted", notification.getTitle());
        assertEquals(
                "Your application for \"Summer Campaign\" has been shortlisted.",
                notification.getMessage()
        );
    }

    @Test
    void notifiesApplicantOnlyOnceWhenOwnerSelectsNotShortlisted() {
        PostEntity opportunity = new PostEntity();
        opportunity.setId(42L);
        opportunity.setAuthorId("owner@example.com");
        opportunity.setTitle("Summer Campaign");
        opportunity.setType("opportunity");
        OpportunityApplicationEntity application =
                new OpportunityApplicationEntity(42L, "applicant@example.com");
        application.setId(9L);
        when(postRepository.findById(42L)).thenReturn(Optional.of(opportunity));
        when(opportunityApplicationRepository.findByIdAndPostIdForUpdate(9L, 42L))
                .thenReturn(Optional.of(application));
        when(opportunityApplicationRepository.save(any(OpportunityApplicationEntity.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));

        postService.updateOpportunityApplicationShortlist("42", "9", false, "owner@example.com");
        postService.updateOpportunityApplicationShortlist("42", "9", false, "owner@example.com");

        var notificationCaptor = forClass(NotificationEntity.class);
        verify(notificationRepository, times(1)).save(notificationCaptor.capture());
        verify(opportunityApplicationRepository, times(1)).save(application);
        NotificationEntity notification = notificationCaptor.getValue();
        assertEquals("applicant@example.com", notification.getRecipientId());
        assertEquals("Application Not Shortlisted", notification.getTitle());
        assertEquals(
                "Your application for \"Summer Campaign\" was not shortlisted.",
                notification.getMessage()
        );
    }

    @Test
    void rejectsChangingShortlistStatusAfterOwnerHasSelectedIt() {
        PostEntity opportunity = new PostEntity();
        opportunity.setId(42L);
        opportunity.setAuthorId("owner@example.com");
        opportunity.setType("opportunity");
        OpportunityApplicationEntity application =
                new OpportunityApplicationEntity(42L, "applicant@example.com");
        application.setId(9L);
        application.setShortlisted(false);
        application.setShortlistDecisionMade(true);
        when(postRepository.findById(42L)).thenReturn(Optional.of(opportunity));
        when(opportunityApplicationRepository.findByIdAndPostIdForUpdate(9L, 42L))
                .thenReturn(Optional.of(application));

        assertThrows(
                BadRequestException.class,
                () -> postService.updateOpportunityApplicationShortlist(
                        "42",
                        "9",
                        true,
                        "owner@example.com"
                )
        );

        verify(opportunityApplicationRepository, never()).save(any(OpportunityApplicationEntity.class));
        verify(notificationRepository, never()).save(any(NotificationEntity.class));
    }

    @Test
    void opportunityDtoUsesTheCurrentApplicantsApplicationRecord() {
        PostEntity opportunity = new PostEntity();
        opportunity.setId(42L);
        opportunity.setType("opportunity");
        opportunity.setApplied(true);
        when(postRepository.findAllByTypeIgnoreCaseOrderByCreatedAtDesc("opportunity"))
                .thenReturn(List.of(opportunity));
        when(opportunityApplicationRepository.existsByPostIdAndApplicantIdentity(42L, "applicant@example.com"))
                .thenReturn(false);

        List<Map<String, Object>> opportunities = postService.getOpportunities("applicant@example.com");

        assertEquals(false, opportunities.get(0).get("applied"));
    }

    @Test
    void updatesOwnerPostTextAndMedia() {
        PostEntity existing = new PostEntity();
        existing.setId(12L);
        existing.setAuthorId(ownerProfile.getUserId());
        existing.setType("post");
        existing.setTitle("Old title");
        existing.setContent("Old text");
        existing.setMedia(Map.of("url", "/uploads/old.jpg", "kind", "image"));
        when(postRepository.findById(12L)).thenReturn(Optional.of(existing));

        CreatePostRequest request = new CreatePostRequest();
        request.setTitle("New title");
        request.setContent("New text");
        request.setOpportunityDetails(Map.of("fullName", "Updated casting name", "age", "31"));
        request.setMedia(Map.of("url", "/uploads/new.mp4", "kind", "video"));

        Map<String, Object> updated = postService.updatePost("12", request, "owner@example.com");

        assertEquals("New title", updated.get("title"));
        assertEquals("New text", updated.get("content"));
        assertEquals(
                "Updated casting name",
                ((Map<?, ?>) updated.get("opportunityDetails")).get("fullName")
        );
        assertEquals("/uploads/new.mp4", ((Map<?, ?>) updated.get("media")).get("url"));
        assertEquals("video", ((Map<?, ?>) updated.get("media")).get("kind"));
        verify(postRepository).save(existing);
    }

    @Test
    void deletesOpportunityForItsOwner() {
        PostEntity existing = new PostEntity();
        existing.setId(13L);
        existing.setAuthorId(ownerProfile.getUserId());
        existing.setType("opportunity");
        when(postRepository.findById(13L)).thenReturn(Optional.of(existing));

        postService.deletePost("13", "owner@example.com");

        verify(postRepository).delete(existing);
    }

    @Test
    void rejectsDeletingAnotherUsersPost() {
        PostEntity existing = new PostEntity();
        existing.setId(14L);
        existing.setAuthorId("different-owner");
        when(postRepository.findById(14L)).thenReturn(Optional.of(existing));

        assertThrows(
                com.truehunt.social.exception.UnauthorizedException.class,
                () -> postService.deletePost("14", "owner@example.com")
        );

        verify(postRepository, never()).delete(any(PostEntity.class));
    }

    @Test
    void returnsApplicationDetailsWhenApplicantProfileIsMissing() {
        PostEntity opportunity = new PostEntity();
        opportunity.setId(43L);
        opportunity.setAuthorId("owner@example.com");
        opportunity.setType("opportunity");

        OpportunityApplicationEntity application =
                new OpportunityApplicationEntity(43L, "aaaa@gmail.com");
        application.setId(15L);
        application.setNote("{\"fullName\":\"Aaaa Model\",\"profilePhotoUrl\":\"/uploads/model.jpg\",\"experienceLevel\":\"2 Years\",\"currentLocation\":\"Mumbai\"}");

        when(postRepository.findById(43L)).thenReturn(Optional.of(opportunity));
        when(opportunityApplicationRepository.findAllByPostIdOrderByAppliedAtDesc(43L))
                .thenReturn(List.of(application));
        when(profileService.findCurrentProfile("aaaa@gmail.com"))
                .thenThrow(new com.truehunt.social.exception.ResourceNotFoundException("Profile", "id", "aaaa@gmail.com"));

        List<Map<String, Object>> applications =
                postService.getOpportunityApplications("43", "owner@example.com");

        assertEquals(1, applications.size());
        assertEquals("aaaa@gmail.com", applications.get(0).get("applicantId"));
        assertEquals("Aaaa Model", applications.get(0).get("applicantName"));
        assertEquals("/uploads/model.jpg", applications.get(0).get("profileImageUrl"));
        assertEquals("2 Years", applications.get(0).get("experience"));
        assertEquals(
                "Mumbai",
                ((Map<?, ?>) applications.get(0).get("applicationDetails")).get("currentLocation")
        );
    }

    @Test
    void rejectsEmptyOrInvalidModellingContactEmailAndMobileOnCreateAndUpdate() {
        CreatePostRequest missingEmailRequest = new CreatePostRequest();
        missingEmailRequest.setType("opportunity");
        missingEmailRequest.setTitle("Modelling Requirement");
        missingEmailRequest.setContent("Runway shoot");
        missingEmailRequest.setOpportunityDetails(Map.of(
                "modellingCategory", "Fashion",
                "contactEmail", "",
                "contactMobile", "9876543210"
        ));

        com.truehunt.social.exception.BadRequestException missingEmailEx = assertThrows(
                com.truehunt.social.exception.BadRequestException.class,
                () -> postService.createPost(missingEmailRequest, "owner@example.com")
        );
        assertEquals("Contact email is required.", missingEmailEx.getMessage());

        CreatePostRequest missingMobileRequest = new CreatePostRequest();
        missingMobileRequest.setType("opportunity");
        missingMobileRequest.setTitle("Modelling Requirement");
        missingMobileRequest.setContent("Runway shoot");
        missingMobileRequest.setOpportunityDetails(Map.of(
                "modellingCategory", "Fashion",
                "contactEmail", "casting@example.com",
                "contactMobile", ""
        ));

        com.truehunt.social.exception.BadRequestException missingMobileEx = assertThrows(
                com.truehunt.social.exception.BadRequestException.class,
                () -> postService.createPost(missingMobileRequest, "owner@example.com")
        );
        assertEquals("Contact mobile number is required.", missingMobileEx.getMessage());

        CreatePostRequest invalidEmailRequest = new CreatePostRequest();
        invalidEmailRequest.setType("opportunity");
        invalidEmailRequest.setTitle("Modelling Requirement");
        invalidEmailRequest.setContent("Runway shoot");
        invalidEmailRequest.setOpportunityDetails(Map.of(
                "modellingCategory", "Fashion",
                "contactEmail", "invalid-email",
                "contactMobile", "9876543210"
        ));

        com.truehunt.social.exception.BadRequestException emailEx = assertThrows(
                com.truehunt.social.exception.BadRequestException.class,
                () -> postService.createPost(invalidEmailRequest, "owner@example.com")
        );
        assertEquals("Enter a valid contact email address.", emailEx.getMessage());

        CreatePostRequest invalidMobileRequest = new CreatePostRequest();
        invalidMobileRequest.setType("opportunity");
        invalidMobileRequest.setTitle("Modelling Requirement");
        invalidMobileRequest.setContent("Runway shoot");
        invalidMobileRequest.setOpportunityDetails(Map.of(
                "modellingCategory", "Fashion",
                "contactEmail", "casting@example.com",
                "contactMobile", "12345"
        ));

        assertThrows(
                com.truehunt.social.exception.BadRequestException.class,
                () -> postService.createPost(invalidMobileRequest, "owner@example.com")
        );

        PostEntity existing = new PostEntity();
        existing.setId(55L);
        existing.setAuthorId(ownerProfile.getUserId());
        existing.setType("opportunity");
        when(postRepository.findById(55L)).thenReturn(Optional.of(existing));

        CreatePostRequest invalidLettersMobile = new CreatePostRequest();
        invalidLettersMobile.setType("opportunity");
        invalidLettersMobile.setTitle("Modelling Requirement");
        invalidLettersMobile.setContent("Runway shoot");
        invalidLettersMobile.setOpportunityDetails(Map.of(
                "modellingCategory", "Fashion",
                "contactEmail", "casting@example.com",
                "contactMobile", "98765abc10"
        ));

        assertThrows(
                com.truehunt.social.exception.BadRequestException.class,
                () -> postService.updatePost("55", invalidLettersMobile, "owner@example.com")
        );
        verify(postRepository, never()).save(any(PostEntity.class));
    }

    @Test
    void acceptsValidModellingContactEmailAndMobile() {
        CreatePostRequest validRequest = new CreatePostRequest();
        validRequest.setType("opportunity");
        validRequest.setTitle("Modelling Requirement");
        validRequest.setContent("Commercial shoot");
        validRequest.setOpportunityDetails(Map.of(
                "modellingCategory", "Commercial",
                "contactEmail", "casting@studio.com",
                "contactMobile", "+91 98765 43210"
        ));

        Map<String, Object> created = postService.createPost(validRequest, "owner@example.com");
        assertEquals("casting@studio.com", ((Map<?, ?>) created.get("opportunityDetails")).get("contactEmail"));

        CreatePostRequest intlValidRequest = new CreatePostRequest();
        intlValidRequest.setType("opportunity");
        intlValidRequest.setTitle("Modelling Requirement");
        intlValidRequest.setContent("US shoot");
        intlValidRequest.setOpportunityDetails(Map.of(
                "modellingCategory", "Print",
                "contactEmail", "intl@studio.com",
                "contactMobile", "+14155552671"
        ));

        Map<String, Object> intlCreated = postService.createPost(intlValidRequest, "owner@example.com");
        assertEquals("+14155552671", ((Map<?, ?>) intlCreated.get("opportunityDetails")).get("contactMobile"));
    }
}
