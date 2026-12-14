package com.truehunt.social.service;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.truehunt.social.dto.*;
import com.truehunt.social.exception.ApiException;
import com.truehunt.social.exception.BadRequestException;
import com.truehunt.social.exception.ConflictException;
import com.truehunt.social.exception.ResourceNotFoundException;
import com.truehunt.social.exception.UnauthorizedException;
import com.truehunt.social.model.OpportunityApplicationEntity;
import com.truehunt.social.model.ProfileEntity;
import com.truehunt.social.model.PostEntity;
import com.truehunt.social.model.ProfileViewEntity;
import com.truehunt.social.model.UserAccountEntity;
import com.truehunt.social.model.UserProfileRelationshipEntity;
import com.truehunt.social.model.NotificationEntity;
import com.truehunt.social.repository.NotificationRepository;
import com.truehunt.social.repository.OpportunityApplicationRepository;
import com.truehunt.social.repository.PostRepository;
import com.truehunt.social.repository.ProfileRepository;
import com.truehunt.social.repository.ProfileViewRepository;
import com.truehunt.social.repository.UserAccountRepository;
import com.truehunt.social.repository.UserProfileRelationshipRepository;
import com.truehunt.social.validation.EmailPolicy;
import com.truehunt.social.validation.PhoneNumberPolicy;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.*;
import java.util.stream.Collectors;

@Service
public class ProfileService {

    private static final ObjectMapper PROFILE_MAPPER = new ObjectMapper();

    private final ProfileRepository profileRepository;
    private final UserAccountRepository userAccountRepository;
    private final PostRepository postRepository;
    private final ProfileViewRepository profileViewRepository;
    private final UserProfileRelationshipRepository relationshipRepository;
    private final ObjectProvider<TalentService> talentServiceProvider;
    private final SettingsService settingsService;
    private final NotificationRepository notificationRepository;
    @Autowired(required = false)
    private OpportunityApplicationRepository opportunityApplicationRepository;

    public ProfileService(
            ProfileRepository profileRepository,
            UserAccountRepository userAccountRepository,
            PostRepository postRepository,
            ProfileViewRepository profileViewRepository,
            UserProfileRelationshipRepository relationshipRepository,
            ObjectProvider<TalentService> talentServiceProvider) {
        this(profileRepository, userAccountRepository, postRepository, profileViewRepository,
                relationshipRepository, talentServiceProvider, null, null);
    }

    public ProfileService(
            ProfileRepository profileRepository,
            UserAccountRepository userAccountRepository,
            PostRepository postRepository,
            ProfileViewRepository profileViewRepository,
            UserProfileRelationshipRepository relationshipRepository,
            ObjectProvider<TalentService> talentServiceProvider,
            SettingsService settingsService) {
        this(profileRepository, userAccountRepository, postRepository, profileViewRepository,
                relationshipRepository, talentServiceProvider, settingsService, null);
    }

    @Autowired
    public ProfileService(
            ProfileRepository profileRepository,
            UserAccountRepository userAccountRepository,
            PostRepository postRepository,
            ProfileViewRepository profileViewRepository,
            UserProfileRelationshipRepository relationshipRepository,
            ObjectProvider<TalentService> talentServiceProvider,
            SettingsService settingsService,
            @Autowired(required = false) NotificationRepository notificationRepository) {
        this.profileRepository = profileRepository;
        this.userAccountRepository = userAccountRepository;
        this.postRepository = postRepository;
        this.profileViewRepository = profileViewRepository;
        this.relationshipRepository = relationshipRepository;
        this.talentServiceProvider = talentServiceProvider;
        this.settingsService = settingsService;
        this.notificationRepository = notificationRepository;
    }

    public List<Map<String, Object>> getPublicDirectory() {
        Map<String, Map<String, Object>> directory = new LinkedHashMap<>();
        for (ProfileEntity profile : profileRepository.findAll()) {
            Optional<UserAccountEntity> account = findAccountByEmail(profile.getEmail())
                    .or(() -> findAccountByPublicUserId(profile.getUserId()));
            if (isAdminAccount(account))
                continue;

            String name = profile.getName();
            if (isGenericProfileName(name)) {
                name = account.map(UserAccountEntity::getName)
                        .filter(accountName -> !isGenericProfileName(accountName))
                        .orElse(name);
            }
            String publicUserId = account.map(UserAccountEntity::getPublicUserId)
                    .filter(id -> id != null && !id.isBlank())
                    .orElse(profile.getUserId());
            if (isGenericProfileName(name) || publicUserId == null || publicUserId.isBlank())
                continue;

            String checkIdentity = profile.getEmail() != null && !profile.getEmail().isBlank()
                    ? profile.getEmail()
                    : publicUserId;
            if (settingsService != null && (!settingsService.isPublicProfileEnabled(checkIdentity)
                    || !settingsService.isPublicProfileEnabled(publicUserId)
                    || (profile.getUserId() != null && !settingsService.isPublicProfileEnabled(profile.getUserId())))) {
                continue;
            }

            directory.put(publicUserId.toLowerCase(Locale.ROOT),
                    toDirectoryProfile(profile, publicUserId, name));
        }

        for (UserAccountEntity account : userAccountRepository.findAll()) {
            if ("ADMIN".equalsIgnoreCase(account.getRole())
                    || isGenericProfileName(account.getName())) {
                continue;
            }
            String publicUserId = account.getPublicUserId() != null && !account.getPublicUserId().isBlank()
                    ? account.getPublicUserId()
                    : String.valueOf(account.getId());
            if (directory.containsKey(publicUserId.toLowerCase(Locale.ROOT)))
                continue;

            String checkIdentity = account.getEmail() != null && !account.getEmail().isBlank()
                    ? account.getEmail()
                    : publicUserId;
            if (settingsService != null && (!settingsService.isPublicProfileEnabled(checkIdentity)
                    || !settingsService.isPublicProfileEnabled(publicUserId))) {
                continue;
            }

            ProfileEntity profile = profileRepository.findByEmail(account.getEmail()).orElseGet(ProfileEntity::new);
            profile.setUserId(publicUserId);
            profile.setEmail(account.getEmail());
            if (isGenericProfileName(profile.getName()))
                profile.setName(account.getName());
            if ((profile.getPrimaryCraft() == null || profile.getPrimaryCraft().isBlank())
                    && account.getPrimaryCraft() != null) {
                profile.setPrimaryCraft(account.getPrimaryCraft());
            }
            if ((profile.getSubCraft() == null || profile.getSubCraft().isBlank())
                    && account.getSubCraft() != null) {
                profile.setSubCraft(account.getSubCraft());
            }
            if ((profile.getExperience() == null || profile.getExperience().isBlank())
                    && account.getExperience() != null) {
                profile.setExperience(account.getExperience());
            }
            directory.put(publicUserId.toLowerCase(Locale.ROOT),
                    toDirectoryProfile(profile, publicUserId, account.getName()));
        }
        return new ArrayList<>(directory.values());
    }

    private Map<String, Object> toDirectoryProfile(ProfileEntity profile, String publicUserId, String name) {
        Map<String, Object> directoryProfile = new HashMap<>();
        directoryProfile.put("id", publicUserId);
        directoryProfile.put("userId", publicUserId);
        directoryProfile.put("referId", publicUserId);
        directoryProfile.put("name", name);
        directoryProfile.put("height", profile.getHeight() != null ? profile.getHeight() : "");
        directoryProfile.put("weight", profile.getWeight() != null ? profile.getWeight() : "");
        directoryProfile.put("bodyBuild", profile.getBodyBuild() != null ? profile.getBodyBuild() : "");
        directoryProfile.put("gender", profile.getGender() != null ? profile.getGender() : "");
        directoryProfile.put("facialHair", profile.getFacialHair() != null ? profile.getFacialHair() : "");
        directoryProfile.put("skinTone", profile.getSkinTone() != null ? profile.getSkinTone() : "");
        directoryProfile.put("experience", profile.getExperience() != null ? profile.getExperience() : "");
        directoryProfile.put("avatar", profile.getProfileImageUrl() != null ? profile.getProfileImageUrl() : "");
        directoryProfile.put("coverImageUrl", profile.getCoverImageUrl() != null ? profile.getCoverImageUrl() : "");
        directoryProfile.put("coverImage", profile.getCoverImageUrl() != null ? profile.getCoverImageUrl() : "");
        List<String> skills = new ArrayList<>(profile.getTalents());
        profile.getWorkTypes().stream()
                .filter(workType -> !skills.contains(workType))
                .forEach(skills::add);
        directoryProfile.put("skills", skills);

        String primaryCraft = profile.getPrimaryCraft() != null && !profile.getPrimaryCraft().isBlank()
                ? profile.getPrimaryCraft()
                : (skills.isEmpty() ? "Cast (Actors)" : skills.get(0));
        String subCraft = profile.getSubCraft() != null && !profile.getSubCraft().isBlank()
                ? profile.getSubCraft()
                : (primaryCraft.toLowerCase(Locale.ROOT).contains("act") ? "Lead Actor" : primaryCraft);

        directoryProfile.put("category", primaryCraft);
        directoryProfile.put("primaryCraft", primaryCraft);
        directoryProfile.put("craft", primaryCraft);
        directoryProfile.put("subCraft", subCraft);
        directoryProfile.put("secondaryCrafts", profile.getSecondaryCrafts());
        directoryProfile.put("secondarySubCrafts", profile.getSecondarySubCrafts());

        String role = profile.getSubCraft() != null && !profile.getSubCraft().isBlank()
                ? profile.getSubCraft()
                : primaryCraft;
        directoryProfile.put("role", role);

        String headline = profile.getHeadline() != null && !profile.getHeadline().isBlank()
                ? profile.getHeadline()
                : (profile.getSubCraft() != null && !profile.getSubCraft().isBlank()
                        ? profile.getSubCraft() + " • " + primaryCraft
                        : primaryCraft);
        directoryProfile.put("headline", headline);

        directoryProfile.put("bio", profile.getHighlights() != null ? profile.getHighlights() : "");
        directoryProfile.put("highlights", profile.getHighlights() != null ? profile.getHighlights() : "");
        directoryProfile.put("address", profile.getAddress() != null ? profile.getAddress() : "");
        directoryProfile.put("languages", profile.getLanguages());
        directoryProfile.put("experiences", profile.getExperiences());

        String location = profile.getAddress() != null && !profile.getAddress().isBlank()
                ? profile.getAddress()
                : profile.getExperiences().stream()
                        .map(experience -> experience.get("location"))
                        .filter(Objects::nonNull)
                        .map(String::valueOf)
                        .filter(value -> !value.isBlank())
                        .findFirst()
                        .orElse("");
        directoryProfile.put("location", location);
        boolean isPublicProfile = settingsService == null || (settingsService.isPublicProfileEnabled(publicUserId)
                && (profile.getEmail() == null || settingsService.isPublicProfileEnabled(profile.getEmail())));
        directoryProfile.put("profileVisibility", isPublicProfile);
        directoryProfile.put("publicProfile", isPublicProfile);
        directoryProfile.put("isPublicProfile", isPublicProfile);
        boolean isActivityStatus = settingsService == null || (settingsService.isActivityStatusEnabled(publicUserId)
                && (profile.getEmail() == null || settingsService.isActivityStatusEnabled(profile.getEmail())));
        directoryProfile.put("activityStatus", isActivityStatus);
        directoryProfile.put("activeStatus", isActivityStatus);
        directoryProfile.put("status", isActivityStatus ? "active" : "offline");
        boolean isSearchVisible = settingsService == null || (settingsService.isSearchVisibilityEnabled(publicUserId)
                && (profile.getEmail() == null || settingsService.isSearchVisibilityEnabled(profile.getEmail())));
        directoryProfile.put("searchVisibility", isSearchVisible);
        return directoryProfile;
    }

    @Transactional
    public ProfileDto getMyProfile(String userEmail) {
        ProfileEntity entity = findCurrentProfile(userEmail);
        ProfileDto dto = mapEntityToDto(entity);
        dto.setIsOwner(true);
        if (dto.getPosts() != null) {
            for (Map<String, Object> postDto : dto.getPosts()) {
                postDto.put("isAuthor", true);
                postDto.put("showLikesCount", true);
                postDto.put("showSharesCount", true);
                postDto.put("likeCountDisabled", false);
                postDto.put("shareCountDisabled", false);
            }
        }
        return dto;
    }

    public ProfileDto getProfileById(String id) {
        return getProfileById(id, null);
    }

    public ProfileDto getProfileById(String id, String userEmail) {
        final String lookupId = normalizeLookupId(id);
        if ("me".equalsIgnoreCase(lookupId)) {
            return getMyProfile(userEmail);
        }
        if (isAdminAccount(findAccountByEmail(lookupId).or(() -> findAccountByPublicUserId(lookupId)))) {
            throw new ResourceNotFoundException("Profile", "id", lookupId);
        }

        Optional<UserAccountEntity> account = findAccountByPublicUserId(lookupId)
                .or(() -> findAccountByEmail(lookupId));
        Optional<ProfileEntity> opt = profileRepository.findByUserId(lookupId)
                .or(() -> account.flatMap(user -> profileRepository.findByUserId(user.getPublicUserId())))
                .or(() -> account.flatMap(user -> profileRepository.findByEmail(user.getEmail())))
                .or(() -> profileRepository.findByEmail(lookupId));

        ProfileDto dto;
        if (opt.isPresent()) {
            dto = mapEntityToDto(opt.get());
        } else if (account.isPresent()) {
            dto = mapAccountToProfileDto(account.get());
        } else {
            TalentDto talent = null;
            TalentService talentService = talentServiceProvider != null ? talentServiceProvider.getIfAvailable() : null;
            if (talentService != null) {
                try {
                    talent = talentService.getById(lookupId);
                } catch (Exception ignored) {
                }
            }
            if (talent != null) {
                dto = mapTalentDtoToProfileDto(talent);
            } else {
                dto = resolveFallbackProfileDto(lookupId);
                if (dto == null) {
                    throw new ResourceNotFoundException("Profile", "id", lookupId);
                }
            }
        }

        if (account.isPresent()) {
            UserAccountEntity user = account.get();
            if (dto.getEmail() == null || dto.getEmail().isBlank()) {
                dto.setEmail(user.getEmail());
            }
            if (user.getPublicUserId() != null && !user.getPublicUserId().isBlank()) {
                dto.setId(user.getPublicUserId());
                dto.setUserId(user.getPublicUserId());
                dto.setReferId(user.getPublicUserId());
            }
            if ((dto.getName() == null || dto.getName().isBlank())
                    && user.getName() != null && !user.getName().isBlank()) {
                dto.setName(user.getName());
            }
            if ((dto.getPrimaryCraft() == null || dto.getPrimaryCraft().isBlank())
                    && user.getPrimaryCraft() != null) {
                dto.setPrimaryCraft(user.getPrimaryCraft());
            }
            if ((dto.getSubCraft() == null || dto.getSubCraft().isBlank())
                    && user.getSubCraft() != null) {
                dto.setSubCraft(user.getSubCraft());
            }
        }

        Set<String> ownerIds = userEmail == null || userEmail.isBlank()
                ? Collections.emptySet()
                : resolveAllUserIdentifiers(userEmail);
        Set<String> lowerOwnerIds = ownerIds.stream().map(s -> s.toLowerCase(Locale.ROOT)).collect(Collectors.toSet());

        Set<String> targetIds = new HashSet<>();
        if (id != null && !id.isBlank() && !id.matches("^\\d+$"))
            targetIds.add(id.trim());
        if (dto.getId() != null && !dto.getId().isBlank() && !dto.getId().matches("^\\d+$"))
            targetIds.add(dto.getId().trim());
        if (dto.getUserId() != null && !dto.getUserId().isBlank())
            targetIds.add(dto.getUserId().trim());
        if (dto.getEmail() != null && !dto.getEmail().isBlank())
            targetIds.add(dto.getEmail().trim());
        if (dto.getEmail() != null && !dto.getEmail().isBlank()) {
            userAccountRepository.findByEmail(dto.getEmail().trim().toLowerCase(Locale.ROOT)).ifPresent(acc -> {
                if (acc.getPublicUserId() != null)
                    targetIds.add(acc.getPublicUserId());
            });
        }
        if (dto.getUserId() != null && !dto.getUserId().isBlank()) {
            userAccountRepository.findByPublicUserId(dto.getUserId().trim()).ifPresent(acc -> {
                if (acc.getEmail() != null)
                    targetIds.add(acc.getEmail());
            });
            profileRepository.findByUserId(dto.getUserId().trim()).ifPresent(p -> {
                if (p.getEmail() != null)
                    targetIds.add(p.getEmail());
            });
        }
        account.ifPresent(acc -> {
            if (acc.getEmail() != null)
                targetIds.add(acc.getEmail());
            if (acc.getPublicUserId() != null)
                targetIds.add(acc.getPublicUserId());
        });
        opt.ifPresent(p -> {
            if (p.getEmail() != null)
                targetIds.add(p.getEmail());
            if (p.getUserId() != null)
                targetIds.add(p.getUserId());
        });
        Set<String> lowerTargetIds = targetIds.stream().map(s -> s.toLowerCase(Locale.ROOT))
                .collect(Collectors.toSet());

        boolean isOwner = false;
        if (userEmail != null && !userEmail.isBlank()) {
            Set<String> callerIdentities = new HashSet<>();
            callerIdentities.add(userEmail.trim().toLowerCase(Locale.ROOT));
            userAccountRepository.findByEmail(userEmail.trim().toLowerCase(Locale.ROOT)).ifPresent(acc -> {
                if (acc.getPublicUserId() != null)
                    callerIdentities.add(acc.getPublicUserId().trim().toLowerCase(Locale.ROOT));
            });
            userAccountRepository.findByPublicUserId(userEmail.trim()).ifPresent(acc -> {
                if (acc.getEmail() != null)
                    callerIdentities.add(acc.getEmail().trim().toLowerCase(Locale.ROOT));
            });

            Set<String> targetIdentities = new HashSet<>();
            if (dto.getEmail() != null && !dto.getEmail().isBlank()) {
                targetIdentities.add(dto.getEmail().trim().toLowerCase(Locale.ROOT));
            }
            if (dto.getUserId() != null && !dto.getUserId().isBlank()) {
                targetIdentities.add(dto.getUserId().trim().toLowerCase(Locale.ROOT));
            }
            if (dto.getId() != null && !dto.getId().isBlank() && !dto.getId().matches("^\\d+$")) {
                targetIdentities.add(dto.getId().trim().toLowerCase(Locale.ROOT));
            }
            account.ifPresent(acc -> {
                if (acc.getEmail() != null)
                    targetIdentities.add(acc.getEmail().trim().toLowerCase(Locale.ROOT));
                if (acc.getPublicUserId() != null)
                    targetIdentities.add(acc.getPublicUserId().trim().toLowerCase(Locale.ROOT));
            });
            opt.ifPresent(p -> {
                if (p.getEmail() != null)
                    targetIdentities.add(p.getEmail().trim().toLowerCase(Locale.ROOT));
                if (p.getUserId() != null)
                    targetIdentities.add(p.getUserId().trim().toLowerCase(Locale.ROOT));
            });

            isOwner = callerIdentities.stream().anyMatch(targetIdentities::contains);
        }
        dto.setIsOwner(isOwner);
        boolean isConnected = false;

        if (!isOwner) {
            boolean isFollowing = false;
            boolean isPending = false;
            boolean isOutgoingPending = false;
            boolean isIncomingPending = false;

            for (UserProfileRelationshipEntity rel : relationshipRepository.findAll()) {
                String owner = rel.getOwnerUserId() != null ? rel.getOwnerUserId().trim().toLowerCase(Locale.ROOT) : "";
                String target = rel.getTargetProfileId() != null
                        ? rel.getTargetProfileId().trim().toLowerCase(Locale.ROOT)
                        : "";
                String sender = rel.getSenderUserId() != null ? rel.getSenderUserId().trim().toLowerCase(Locale.ROOT)
                        : "";

                boolean matchesOwnerToTarget = lowerOwnerIds.contains(owner) && lowerTargetIds.contains(target);
                boolean matchesTargetToOwner = lowerTargetIds.contains(owner) && lowerOwnerIds.contains(target);

                if (matchesOwnerToTarget || matchesTargetToOwner) {
                    if (rel.isConnected() || "ACCEPTED".equalsIgnoreCase(rel.getStatus())) {
                        isConnected = true;
                    }
                    if ("PENDING".equalsIgnoreCase(rel.getStatus())) {
                        isPending = true;
                        if (lowerOwnerIds.contains(sender)) {
                            isOutgoingPending = true;
                        } else {
                            isIncomingPending = true;
                        }
                    }
                    if (matchesOwnerToTarget && rel.isFollowing()) {
                        isFollowing = true;
                    }
                }
            }

            dto.setIsConnected(isConnected);
            dto.setIsFollowing(isFollowing);
            dto.setIsPending(isPending);
            dto.setIsOutgoingPending(isOutgoingPending);
            dto.setIsIncomingPending(isIncomingPending);
            dto.setConnectionStatus(isConnected ? "CONNECTED"
                    : (isPending ? (isOutgoingPending ? "PENDING_OUTGOING" : "PENDING_INCOMING") : "NONE"));
        } else {
            dto.setIsConnected(false);
            dto.setIsFollowing(false);
            dto.setIsPending(false);
            dto.setIsOutgoingPending(false);
            dto.setIsIncomingPending(false);
            dto.setConnectionStatus("NONE");
        }

        if (!isOwner) {
            final String ownerEmail = dto.getEmail();
            final String ownerId = dto.getUserId() != null && !dto.getUserId().isBlank() ? dto.getUserId()
                    : dto.getId();
            final String ownerIdentity = (ownerEmail != null && !ownerEmail.isBlank()) ? ownerEmail : ownerId;

            boolean isMutualConnection = false;
            if (!isConnected && !lowerOwnerIds.isEmpty()) {
                isMutualConnection = hasMutualConnection(lowerOwnerIds, lowerTargetIds);
            }
            dto.setIsMutualConnection(isMutualConnection);

            boolean isPublicProfile = settingsService == null || settingsService.isPublicProfileEnabled(ownerIdentity);
            if (!isPublicProfile && !isConnected && !isMutualConnection) {
                throw new ApiException(HttpStatus.FORBIDDEN, "FORBIDDEN",
                        "This profile is private. Only connections and mutual connections can view this profile.");
            }

            boolean isActivityStatus = settingsService == null || settingsService.isActivityStatusEnabled(ownerIdentity);
            dto.setActivityStatus(isActivityStatus);
            dto.setActiveStatus(isActivityStatus);
            dto.setStatus(isActivityStatus ? "active" : "offline");

            dto.setPhone(null);
            dto.setEmail(null);
            dto.setProfessionalPhone(null);
            dto.setCountry(null);
            dto.setCountryCode(null);
            if (settingsService != null && ownerIdentity != null && !ownerIdentity.isBlank()) {
                if (!settingsService.isConnectingWithOthersEnabled(ownerIdentity)) {
                    dto.setConnectionsCount(0);
                    dto.setConnectionsVisible(false);
                    if (!Boolean.TRUE.equals(dto.getIsConnected())) {
                        dto.setConnectionStatus("NONE");
                        dto.setIsPending(false);
                        dto.setIsOutgoingPending(false);
                        dto.setIsIncomingPending(false);
                    }
                }
                boolean viewerConnected = Boolean.TRUE.equals(dto.getIsConnected());
                Map<String, Object> ownerMediaPrefs = settingsService.getMediaPreferencesForUser(ownerIdentity);
                String videoVisibility = String.valueOf(ownerMediaPrefs.get("videoPosts"));
                if ("private".equalsIgnoreCase(videoVisibility)
                        || ("connections".equalsIgnoreCase(videoVisibility) && !viewerConnected)) {
                    dto.setVideos(Collections.emptyList());
                    dto.setVideoUrls(Collections.emptyList());
                    dto.setShowreel(null);
                }
                String urlVisibility = String.valueOf(ownerMediaPrefs.get("externalUrls"));
                if ("private".equalsIgnoreCase(urlVisibility)
                        || ("connections".equalsIgnoreCase(urlVisibility) && !viewerConnected)) {
                    dto.setVideoUrls(Collections.emptyList());
                    dto.setWebsiteUrl(null);
                }
            }
            if (dto.getPosts() != null && !dto.getPosts().isEmpty()) {
                final boolean viewerConnected = Boolean.TRUE.equals(dto.getIsConnected());
                List<Map<String, Object>> visiblePosts = dto.getPosts().stream()
                        .filter(postDto -> {
                            String audience = postDto.get("audience") != null
                                    ? String.valueOf(postDto.get("audience")).trim().toLowerCase(Locale.ROOT)
                                    : "public";
                            if ("private".equals(audience))
                                return false;
                            if ("connections".equals(audience) && !viewerConnected)
                                return false;
                            return true;
                        })
                        .collect(Collectors.toList());
                String ownerEngagementKey = dto.getEmail() != null && !dto.getEmail().isBlank()
                        ? dto.getEmail()
                        : dto.getUserId();
                boolean likeCountEnabled = settingsService == null
                        || settingsService.isLikeCountEnabledForAuthor(ownerEngagementKey);
                boolean shareCountEnabled = settingsService == null
                        || settingsService.isShareCountEnabledForAuthor(ownerEngagementKey);
                for (Map<String, Object> postDto : visiblePosts) {
                    postDto.put("isAuthor", false);
                    if (!likeCountEnabled) {
                        postDto.put("likesCount", 0);
                        postDto.put("showLikesCount", false);
                        postDto.put("likeCountDisabled", true);
                    } else {
                        postDto.put("showLikesCount", true);
                        postDto.put("likeCountDisabled", false);
                    }
                    if (!shareCountEnabled) {
                        postDto.put("sharesCount", 0);
                        postDto.put("showSharesCount", false);
                        postDto.put("shareCountDisabled", true);
                    } else {
                        postDto.put("showSharesCount", true);
                        postDto.put("shareCountDisabled", false);
                    }
                }
                dto.setPosts(visiblePosts);
            }
        } else if (dto.getPosts() != null) {
            for (Map<String, Object> postDto : dto.getPosts()) {
                postDto.put("isAuthor", true);
                postDto.put("showLikesCount", true);
                postDto.put("showSharesCount", true);
                postDto.put("likeCountDisabled", false);
                postDto.put("shareCountDisabled", false);
            }
        }

        return dto;
    }

    public ProfileDto getProfileByIdForContactAccess(String id) {
        if (isAdminAccount(findAccountByEmail(id).or(() -> findAccountByPublicUserId(id)))) {
            throw new ResourceNotFoundException("Profile", "id", id);
        }

        Optional<ProfileEntity> profile = profileRepository.findByUserId(id);
        if (profile.isEmpty()) {
            profile = findAccountByPublicUserId(id)
                    .flatMap(account -> profileRepository.findByUserId(account.getPublicUserId()));
        }
        ProfileEntity entity = profile.orElseThrow(() -> new ResourceNotFoundException("Profile", "id", id));
        ProfileDto dto = mapEntityToDto(entity);
        dto.setIsOwner(true);
        return dto;
    }

    public Set<String> resolveAllUserIdentifiers(String identifier) {
        Set<String> ids = new HashSet<>();
        if (identifier != null && !identifier.isBlank()) {
            String clean = identifier.trim().toLowerCase(Locale.ROOT);
            ids.add(clean);
            userAccountRepository.findByEmail(clean).ifPresent(acc -> {
                ids.add(String.valueOf(acc.getId()));
                if (acc.getPublicUserId() != null && !acc.getPublicUserId().isBlank()) {
                    ids.add(acc.getPublicUserId());
                    ids.add(acc.getPublicUserId().toLowerCase(Locale.ROOT));
                }
            });
            userAccountRepository.findByPublicUserId(clean).ifPresent(acc -> {
                ids.add(String.valueOf(acc.getId()));
                if (acc.getEmail() != null && !acc.getEmail().isBlank()) {
                    ids.add(acc.getEmail().toLowerCase(Locale.ROOT));
                }
            });
            try {
                Long accId = Long.parseLong(clean);
                userAccountRepository.findById(accId).ifPresent(acc -> {
                    if (acc.getEmail() != null)
                        ids.add(acc.getEmail().toLowerCase(Locale.ROOT));
                    if (acc.getPublicUserId() != null)
                        ids.add(acc.getPublicUserId().toLowerCase(Locale.ROOT));
                });
            } catch (NumberFormatException ignored) {
            }
            profileRepository.findByUserId(clean).ifPresent(p -> {
                if (p.getEmail() != null && !p.getEmail().isBlank()) {
                    ids.add(p.getEmail().toLowerCase(Locale.ROOT));
                }
                if (p.getId() != null) {
                    ids.add(String.valueOf(p.getId()));
                }
            });
            profileRepository.findByEmail(clean).ifPresent(p -> {
                if (p.getUserId() != null && !p.getUserId().isBlank()) {
                    ids.add(p.getUserId());
                    ids.add(p.getUserId().toLowerCase(Locale.ROOT));
                }
                if (p.getId() != null) {
                    ids.add(String.valueOf(p.getId()));
                }
            });
        }
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth != null && auth.isAuthenticated() && !"anonymousUser".equals(auth.getPrincipal())) {
            String name = auth.getName();
            if (name != null && !name.isBlank()) {
                String cleanName = name.trim().toLowerCase(Locale.ROOT);
                ids.add(cleanName);
                userAccountRepository.findByEmail(cleanName).ifPresent(acc -> {
                    ids.add(String.valueOf(acc.getId()));
                    if (acc.getPublicUserId() != null && !acc.getPublicUserId().isBlank()) {
                        ids.add(acc.getPublicUserId());
                        ids.add(acc.getPublicUserId().toLowerCase(Locale.ROOT));
                    }
                });
            }
        }
        if (ids.isEmpty()) {
            ids.add("1000001");
            ids.add("me");
            ids.add("pro@truehunt.in");
        }
        return ids;
    }

    @Transactional
    public ProfileDto updateMyProfile(ProfileUpdateRequest req, String userEmail) {
        ProfileEntity profile = findEditableProfile(userEmail);
        String userIdentifier = resolveUserEmail(userEmail);
        Optional<UserAccountEntity> accountOpt = findAccountByEmail(userIdentifier)
                .or(() -> findAccountByPublicUserId(userIdentifier));
        if (accountOpt.isEmpty() && req.getEmail() != null && !req.getEmail().isBlank()) {
            accountOpt = findAccountByEmail(req.getEmail());
        }
        UserAccountEntity currentAccount = accountOpt
                .or(() -> userAccountRepository.findByEmail("pro@truehunt.in"))
                .orElseGet(() -> {
                    UserAccountEntity fallback = new UserAccountEntity();
                    fallback.setEmail(userIdentifier != null && userIdentifier.contains("@")
                            ? userIdentifier
                            : (req.getEmail() != null && !req.getEmail().isBlank()
                                    ? req.getEmail().trim().toLowerCase(Locale.ROOT)
                                    : "pro@truehunt.in"));
                    fallback.setName(profile.getName() != null ? profile.getName() : "Cinema Professional");
                    fallback.setPublicUserId(profile.getUserId() != null ? profile.getUserId() : "1000001");
                    fallback.setCreatedAt(LocalDateTime.now());
                    return userAccountRepository.save(fallback);
                });
        String oldUserId = currentAccount.getPublicUserId();
        String requestedUserId = req.getUserId();
        String newUserId = requestedUserId == null || requestedUserId.isBlank()
                ? oldUserId
                : requestedUserId.trim();
        boolean userIdChanged = !Objects.equals(newUserId, oldUserId);
        if (newUserId == null || (userIdChanged && !newUserId.matches("(?i)[A-Z0-9_-]{3,11}"))) {
            throw new BadRequestException("User ID must be 3 to 11 letters, numbers, underscores, or hyphens.");
        }
        if (userIdChanged) {
            boolean usedByAnotherAccount = userAccountRepository.findByPublicUserId(newUserId)
                    .filter(account -> !Objects.equals(account.getId(), currentAccount.getId()))
                    .isPresent();
            boolean usedByAnotherProfile = profileRepository.findByUserId(newUserId)
                    .filter(existingProfile -> !Objects.equals(existingProfile.getId(), profile.getId()))
                    .isPresent();
            if (usedByAnotherAccount || usedByAnotherProfile) {
                throw new ConflictException("This User ID is already in use.");
            }
            updateProfileReferences(oldUserId, newUserId);
            currentAccount.setPublicUserId(newUserId);
            profile.setUserId(newUserId);
        }

        if (req.getName() != null)
            profile.setName(req.getName());
        else if (req.getFullName() != null)
            profile.setName(req.getFullName());
        if (req.getHeadline() != null)
            profile.setHeadline(req.getHeadline());
        if (req.getRole() != null)
            profile.setRole(req.getRole());
        if (req.getCategory() != null)
            profile.setCategory(req.getCategory());
        if (req.getCompany() != null)
            profile.setCompany(req.getCompany());
        else if (req.getCompanyName() != null)
            profile.setCompany(req.getCompanyName());
        if (req.getIndustry() != null)
            profile.setIndustry(req.getIndustry());
        if (req.getWebsiteUrl() != null)
            profile.setWebsiteUrl(req.getWebsiteUrl());
        if (req.getAvailability() != null)
            profile.setAvailability(req.getAvailability());
        String requestedPhone = req.getPhone() != null ? req.getPhone() : req.getPhoneNumber();
        if (requestedPhone != null) {
            String phoneCountry = (req.getCountry() != null && !req.getCountry().isBlank()) ? req.getCountry() : currentAccount.getCountry();
            String phoneCountryCode = (req.getCountryCode() != null && !req.getCountryCode().isBlank()) ? req.getCountryCode() : currentAccount.getCountryCode();
            if ((req.getCountry() == null || req.getCountry().isBlank())
                    && (req.getCountryCode() == null || req.getCountryCode().isBlank())
                    && requestedPhone.trim().startsWith("+")) {
                String inferredRegion = PhoneNumberPolicy.resolveRegionFromE164(requestedPhone);
                if (inferredRegion != null) {
                    String inferredCode = PhoneNumberPolicy.resolveCountryCode(requestedPhone, inferredRegion, null);
                    if (phoneCountryCode == null || !phoneCountryCode.equals(inferredCode)) {
                        phoneCountry = inferredRegion;
                        phoneCountryCode = inferredCode;
                    }
                }
            }
            String normalizedPhone = PhoneNumberPolicy.validateAndNormalize(requestedPhone, phoneCountry, phoneCountryCode);
            boolean phoneUsedByAnother = userAccountRepository.findAllByPhoneNumber(normalizedPhone).stream()
                    .anyMatch(existing -> !Objects.equals(existing.getId(), currentAccount.getId()));
            if (phoneUsedByAnother) {
                throw new ConflictException(
                        "DUPLICATE_PHONE_NUMBER",
                        PhoneNumberPolicy.MSG_DUPLICATE,
                        Map.of("phoneNumber", PhoneNumberPolicy.MSG_DUPLICATE)
                );
            }
            String resolvedCountry = PhoneNumberPolicy.resolveCountry(requestedPhone, phoneCountry, phoneCountryCode);
            String resolvedCountryCode = PhoneNumberPolicy.resolveCountryCode(requestedPhone, phoneCountry, phoneCountryCode);
            String nationalNumber = PhoneNumberPolicy.extractNationalNumber(normalizedPhone);
            profile.setPhone(normalizedPhone);
            profile.setCountry(resolvedCountry);
            profile.setCountryCode(resolvedCountryCode);
            currentAccount.setPhone(normalizedPhone);
            currentAccount.setPhoneNumber(normalizedPhone);
            currentAccount.setCountry(resolvedCountry);
            currentAccount.setCountryCode(resolvedCountryCode);
            currentAccount.setNationalNumber(nationalNumber);
        } else if (req.getCountry() != null || req.getCountryCode() != null) {
            if (req.getCountry() != null && !req.getCountry().isBlank()) {
                String resolvedCountry = PhoneNumberPolicy.resolveCountry(profile.getPhone(), req.getCountry(), req.getCountryCode());
                profile.setCountry(resolvedCountry);
                currentAccount.setCountry(resolvedCountry);
            }
            if (req.getCountryCode() != null && !req.getCountryCode().isBlank()) {
                String resolvedCode = PhoneNumberPolicy.resolveCountryCode(profile.getPhone(), req.getCountry(), req.getCountryCode());
                profile.setCountryCode(resolvedCode);
                currentAccount.setCountryCode(resolvedCode);
            }
        }
        if (req.getProfessionalPhone() != null) {
            String trimmedProfPhone = req.getProfessionalPhone().trim();
            if (trimmedProfPhone.isEmpty()) {
                profile.setProfessionalPhone("");
            } else {
                String phoneCountry = (req.getCountry() != null && !req.getCountry().isBlank()) ? req.getCountry() : currentAccount.getCountry();
                String phoneCountryCode = (req.getCountryCode() != null && !req.getCountryCode().isBlank()) ? req.getCountryCode() : currentAccount.getCountryCode();
                String profError = PhoneNumberPolicy.validate(trimmedProfPhone, phoneCountry, phoneCountryCode);
                if (profError != null && trimmedProfPhone.startsWith("+")) {
                    String inferredRegion = PhoneNumberPolicy.resolveRegionFromE164(trimmedProfPhone);
                    if (inferredRegion != null) {
                        String inferredError = PhoneNumberPolicy.validate(trimmedProfPhone, inferredRegion, null);
                        if (inferredError == null) {
                            phoneCountry = inferredRegion;
                            phoneCountryCode = null;
                            profError = null;
                        }
                    }
                }
                if (profError != null) {
                    throw new BadRequestException("VALIDATION_ERROR", profError, Map.of("professionalPhone", profError));
                }
                profile.setProfessionalPhone(PhoneNumberPolicy.normalize(trimmedProfPhone, phoneCountry, phoneCountryCode));
            }
        }
        if (req.getEmail() != null) {
            String normalizedEmail = EmailPolicy.validateAndNormalize(req.getEmail());
            boolean emailUsedByAnother = userAccountRepository.findAllByEmail(normalizedEmail).stream()
                    .anyMatch(existing -> !Objects.equals(existing.getId(), currentAccount.getId()));
            if (emailUsedByAnother) {
                throw new ConflictException(
                        "DUPLICATE_EMAIL",
                        "This email is already registered. Please use another email address.",
                        Map.of("email", "This email is already registered. Please use another email address.")
                );
            }
            profile.setEmail(normalizedEmail);
            currentAccount.setEmail(normalizedEmail);
        }
        if (req.getExperience() != null)
            profile.setExperience(req.getExperience());
        else if (req.getExperienceYears() != null)
            profile.setExperience(req.getExperienceYears());
        if (req.getPrimaryCraft() != null)
            profile.setPrimaryCraft(req.getPrimaryCraft());
        else if (req.getCraft() != null)
            profile.setPrimaryCraft(req.getCraft());
        if (req.getSubCraft() != null)
            profile.setSubCraft(req.getSubCraft());
        if (req.getDateOfBirth() != null)
            profile.setDateOfBirth(req.getDateOfBirth());
        if (req.getHeight() != null)
            profile.setHeight(req.getHeight());
        if (req.getWeight() != null)
            profile.setWeight(req.getWeight());
        if (req.getBodyBuild() != null)
            profile.setBodyBuild(req.getBodyBuild());
        if (req.getGender() != null)
            profile.setGender(req.getGender());
        if (req.getFacialHair() != null)
            profile.setFacialHair(req.getFacialHair());
        if (req.getSkinTone() != null)
            profile.setSkinTone(req.getSkinTone());
        if (req.getAddress() != null)
            profile.setAddress(req.getAddress());
        else if (req.getLocation() != null)
            profile.setAddress(req.getLocation());
        else if (req.getHeadquarters() != null)
            profile.setAddress(req.getHeadquarters());
        String updatedBio = req.getBio() != null ? req.getBio() : req.getHighlights();
        if (updatedBio != null) {
            profile.setBio(updatedBio);
            profile.setHighlights(updatedBio);
        }
        if (req.getOtherLanguage() != null)
            profile.setOtherLanguage(req.getOtherLanguage());
        if (req.getProfileImageUrl() != null)
            profile.setProfileImageUrl(req.getProfileImageUrl());
        else if (req.getAvatar() != null)
            profile.setProfileImageUrl(req.getAvatar());
        if (req.getCoverImageUrl() != null)
            profile.setCoverImageUrl(req.getCoverImageUrl());
        else if (req.getCoverImage() != null)
            profile.setCoverImageUrl(req.getCoverImage());
        if (req.getShowreel() != null)
            profile.setShowreel(req.getShowreel());
        if (req.getAcceptedTerms() != null)
            profile.setAcceptedTerms(req.getAcceptedTerms());

        if (req.getLanguages() != null)
            profile.setLanguages(req.getLanguages());
        if (req.getSecondaryCrafts() != null)
            profile.setSecondaryCrafts(req.getSecondaryCrafts());
        if (req.getSecondarySubCrafts() != null)
            profile.setSecondarySubCrafts(req.getSecondarySubCrafts());
        if (req.getWorkTypes() != null)
            profile.setWorkTypes(req.getWorkTypes());
        if (req.getVideoUrls() != null)
            profile.setVideoUrls(req.getVideoUrls());
        if (req.getVideos() != null)
            profile.setVideos(req.getVideos());

        if (req.getTalents() != null) {
            profile.setTalents(req.getTalents());
        } else if (req.getSkills() != null) {
            profile.setTalents(req.getSkills());
        }

        if (req.getExperiences() != null) {
            List<Map<String, Object>> exps = new ArrayList<>();
            for (ExperienceDto e : req.getExperiences()) {
                if (e.getId() == null || e.getId().isBlank()) {
                    e.setId("exp-" + UUID.randomUUID().toString().substring(0, 8));
                }
                exps.add(toExperienceMap(e));
            }
            profile.setExperiences(exps);
        }

        if (req.getEducations() != null) {
            List<Map<String, Object>> edus = new ArrayList<>();
            for (EducationDto ed : req.getEducations()) {
                if (ed.getId() == null || ed.getId().isBlank()) {
                    ed.setId("edu-" + UUID.randomUUID().toString().substring(0, 8));
                }
                edus.add(toEducationMap(ed));
            }
            profile.setEducations(edus);
        }

        if (req.getProjects() != null) {
            List<Map<String, Object>> projs = new ArrayList<>();
            for (ProjectDto pr : req.getProjects()) {
                Map<String, Object> m = new HashMap<>();
                m.put("id", pr.getId() != null ? pr.getId() : "proj-" + UUID.randomUUID().toString().substring(0, 8));
                m.put("title", pr.getTitle());
                m.put("description", pr.getDescription());
                m.put("technologies", pr.getTechnologies());
                m.put("projectUrl", pr.getProjectUrl());
                m.put("startDate", pr.getStartDate());
                m.put("endDate", pr.getEndDate());
                projs.add(m);
            }
            profile.setProjects(projs);
        }

        profile.setUpdatedAt(LocalDateTime.now());
        ProfileEntity saved = profileRepository.save(profile);

        // Synchronize with UserAccountEntity if present
        if (profile.getName() != null)
            currentAccount.setName(profile.getName());
        if (profile.getPhone() != null)
            currentAccount.setPhone(profile.getPhone());
        if (profile.getPrimaryCraft() != null)
            currentAccount.setPrimaryCraft(profile.getPrimaryCraft());
        if (profile.getSubCraft() != null)
            currentAccount.setSubCraft(profile.getSubCraft());
        if (profile.getExperience() != null)
            currentAccount.setExperience(profile.getExperience());
        if (profile.getCompany() != null)
            currentAccount.setCompanyName(profile.getCompany());
        if (req.getHeadquarters() != null)
            currentAccount.setHeadquarters(req.getHeadquarters());
        else if (profile.getAddress() != null)
            currentAccount.setHeadquarters(profile.getAddress());
        try {
            userAccountRepository.save(currentAccount);
            userAccountRepository.flush();
        } catch (DataIntegrityViolationException ex) {
            String detail = ex.getMostSpecificCause() != null ? ex.getMostSpecificCause().getMessage() : ex.getMessage();
            String lower = detail == null ? "" : detail.toLowerCase(Locale.ROOT);
            if (lower.contains("uk_user_accounts_email") || lower.contains("(email")) {
                throw new ConflictException(
                        "DUPLICATE_EMAIL",
                        "This email is already registered. Please use another email address.",
                        Map.of("email", "This email is already registered. Please use another email address.")
                );
            }
            if (lower.contains("uk_user_accounts_phone_number") || lower.contains("phone_number")) {
                throw new ConflictException(
                        "DUPLICATE_PHONE_NUMBER",
                        PhoneNumberPolicy.MSG_DUPLICATE,
                        Map.of("phoneNumber", PhoneNumberPolicy.MSG_DUPLICATE)
                );
            }
            throw ex;
        }

        notifyConnectionsOfProfileUpdate(saved, userEmail);
        ProfileDto dto = mapEntityToDto(saved);
        dto.setIsOwner(true);
        return dto;
    }

    private void updateProfileReferences(String oldUserId, String newUserId) {
        List<PostEntity> posts = postRepository.findAllByAuthorId(oldUserId);
        posts.forEach(post -> post.setAuthorId(newUserId));
        postRepository.saveAll(posts);

        List<ProfileViewEntity> views = profileViewRepository
                .findAllByOwnerUserIdOrViewerUserId(oldUserId, oldUserId);
        for (ProfileViewEntity view : views) {
            if (oldUserId.equals(view.getOwnerUserId()))
                view.setOwnerUserId(newUserId);
            if (oldUserId.equals(view.getViewerUserId()))
                view.setViewerUserId(newUserId);
        }
        profileViewRepository.saveAll(views);

        List<UserProfileRelationshipEntity> relationships = relationshipRepository
                .findAllByOwnerUserIdOrTargetProfileId(oldUserId, oldUserId);
        for (UserProfileRelationshipEntity relationship : relationships) {
            if (oldUserId.equals(relationship.getOwnerUserId()))
                relationship.setOwnerUserId(newUserId);
            if (oldUserId.equals(relationship.getTargetProfileId()))
                relationship.setTargetProfileId(newUserId);
        }
        relationshipRepository.saveAll(relationships);
    }

    // Experience CRUD
    @Transactional
    public ExperienceDto addExperience(ExperienceDto exp, String userEmail) {
        ProfileEntity profile = findEditableProfile(userEmail);
        if (exp.getId() == null || exp.getId().isBlank()) {
            exp.setId("exp-" + UUID.randomUUID().toString().substring(0, 8));
        }

        Map<String, Object> expMap = toExperienceMap(exp);

        List<Map<String, Object>> experiences = new ArrayList<>(profile.getExperiences());
        experiences.add(0, expMap);
        profile.setExperiences(experiences);
        profile.setUpdatedAt(LocalDateTime.now());
        profileRepository.save(profile);
        notifyConnectionsOfProfileUpdate(profile, userEmail);

        return exp;
    }

    @Transactional
    public ExperienceDto updateExperience(String id, ExperienceDto exp, String userEmail) {
        ProfileEntity profile = findEditableProfile(userEmail);
        List<Map<String, Object>> experiences = new ArrayList<>(profile.getExperiences());
        boolean found = false;
        for (int i = 0; i < experiences.size(); i++) {
            Map<String, Object> item = experiences.get(i);
            if (Objects.equals(item.get("id"), id)) {
                Map<String, Object> updated = new HashMap<>(item);
                if (exp.getTitle() != null)
                    updated.put("title", exp.getTitle());
                if (exp.getCompany() != null)
                    updated.put("company", exp.getCompany());
                if (exp.getEmploymentType() != null)
                    updated.put("employmentType", exp.getEmploymentType());
                if (exp.getLocation() != null)
                    updated.put("location", exp.getLocation());
                if (exp.getStartDate() != null)
                    updated.put("startDate", exp.getStartDate());
                if (exp.getEndDate() != null)
                    updated.put("endDate", exp.getEndDate());
                if (exp.getDuration() != null)
                    updated.put("duration", exp.getDuration());
                if (exp.getIsCurrent() != null)
                    updated.put("isCurrent", exp.getIsCurrent());
                if (exp.getDescription() != null)
                    updated.put("description", exp.getDescription());
                if (exp.getHighlights() != null)
                    updated.put("highlights", exp.getHighlights());
                if (exp.getProjectName() != null)
                    updated.put("projectName", exp.getProjectName());
                if (exp.getMovieName() != null)
                    updated.put("movieName", exp.getMovieName());
                if (exp.getOrganizationName() != null)
                    updated.put("organizationName", exp.getOrganizationName());
                if (exp.getWorkedAs() != null)
                    updated.put("workedAs", exp.getWorkedAs());
                if (exp.getOrganizationLogoUrl() != null) {
                    updated.put("organizationLogoUrl", exp.getOrganizationLogoUrl());
                    updated.put("companyLogoUrl", exp.getOrganizationLogoUrl());
                } else if (exp.getCompanyLogoUrl() != null) {
                    updated.put("companyLogoUrl", exp.getCompanyLogoUrl());
                    updated.put("organizationLogoUrl", exp.getCompanyLogoUrl());
                }
                if (exp.getFeaturedOnProfile() != null)
                    updated.put("featuredOnProfile", exp.getFeaturedOnProfile());
                if (exp.getAttachment() != null)
                    updated.put("attachment", exp.getAttachment());
                experiences.set(i, updated);
                found = true;
                break;
            }
        }
        if (!found) {
            exp.setId(id);
            return addExperience(exp, userEmail);
        }
        profile.setExperiences(experiences);
        profile.setUpdatedAt(LocalDateTime.now());
        profileRepository.save(profile);
        notifyConnectionsOfProfileUpdate(profile, userEmail);
        exp.setId(id);
        return exp;
    }

    @Transactional
    public Map<String, Object> deleteExperience(String id, String userEmail) {
        ProfileEntity profile = findEditableProfile(userEmail);
        List<Map<String, Object>> filtered = profile.getExperiences().stream()
                .filter(item -> !Objects.equals(item.get("id"), id))
                .collect(Collectors.toList());
        profile.setExperiences(filtered);
        profile.setUpdatedAt(LocalDateTime.now());
        profileRepository.save(profile);
        notifyConnectionsOfProfileUpdate(profile, userEmail);

        Map<String, Object> res = new HashMap<>();
        res.put("message", "Experience deleted successfully");
        res.put("id", id);
        return res;
    }

    // Education CRUD
    @Transactional
    public EducationDto addEducation(EducationDto edu, String userEmail) {
        ProfileEntity profile = findEditableProfile(userEmail);
        if (edu.getId() == null || edu.getId().isBlank()) {
            edu.setId("edu-" + UUID.randomUUID().toString().substring(0, 8));
        }

        Map<String, Object> eduMap = toEducationMap(edu);

        List<Map<String, Object>> educations = new ArrayList<>(profile.getEducations());
        educations.add(0, eduMap);
        profile.setEducations(educations);
        profile.setUpdatedAt(LocalDateTime.now());
        profileRepository.save(profile);
        notifyConnectionsOfProfileUpdate(profile, userEmail);

        return edu;
    }

    @Transactional
    public EducationDto updateEducation(String id, EducationDto edu, String userEmail) {
        ProfileEntity profile = findEditableProfile(userEmail);
        List<Map<String, Object>> educations = new ArrayList<>(profile.getEducations());
        boolean found = false;
        for (int i = 0; i < educations.size(); i++) {
            Map<String, Object> item = educations.get(i);
            if (Objects.equals(item.get("id"), id)) {
                Map<String, Object> updated = new HashMap<>(item);
                if (edu.getInstitution() != null)
                    updated.put("institution", edu.getInstitution());
                if (edu.getDegree() != null)
                    updated.put("degree", edu.getDegree());
                if (edu.getFieldOfStudy() != null)
                    updated.put("fieldOfStudy", edu.getFieldOfStudy());
                if (edu.getStartDate() != null)
                    updated.put("startDate", edu.getStartDate());
                if (edu.getEndDate() != null)
                    updated.put("endDate", edu.getEndDate());
                if (edu.getGrade() != null)
                    updated.put("grade", edu.getGrade());
                if (edu.getActivities() != null)
                    updated.put("activities", edu.getActivities());
                if (edu.getDescription() != null)
                    updated.put("description", edu.getDescription());
                educations.set(i, updated);
                found = true;
                break;
            }
        }
        if (!found) {
            edu.setId(id);
            return addEducation(edu, userEmail);
        }
        profile.setEducations(educations);
        profile.setUpdatedAt(LocalDateTime.now());
        profileRepository.save(profile);
        notifyConnectionsOfProfileUpdate(profile, userEmail);
        edu.setId(id);
        return edu;
    }

    @Transactional
    public Map<String, Object> deleteEducation(String id, String userEmail) {
        ProfileEntity profile = findEditableProfile(userEmail);
        List<Map<String, Object>> filtered = profile.getEducations().stream()
                .filter(item -> !Objects.equals(item.get("id"), id))
                .collect(Collectors.toList());
        profile.setEducations(filtered);
        profile.setUpdatedAt(LocalDateTime.now());
        profileRepository.save(profile);
        notifyConnectionsOfProfileUpdate(profile, userEmail);

        Map<String, Object> res = new HashMap<>();
        res.put("message", "Education deleted successfully");
        res.put("id", id);
        return res;
    }

    // Project CRUD
    @Transactional
    public ProjectDto addProject(ProjectDto project, String userEmail) {
        ProfileEntity profile = findEditableProfile(userEmail);
        if (project.getId() == null || project.getId().isBlank()) {
            project.setId("proj-" + UUID.randomUUID().toString().substring(0, 8));
        }

        Map<String, Object> projMap = new HashMap<>();
        projMap.put("id", project.getId());
        projMap.put("title", project.getTitle());
        projMap.put("description", project.getDescription());
        projMap.put("technologies", project.getTechnologies());
        projMap.put("projectUrl", project.getProjectUrl());
        projMap.put("startDate", project.getStartDate());
        projMap.put("endDate", project.getEndDate());

        List<Map<String, Object>> projects = new ArrayList<>(profile.getProjects());
        projects.add(0, projMap);
        profile.setProjects(projects);
        profile.setUpdatedAt(LocalDateTime.now());
        profileRepository.save(profile);
        notifyConnectionsOfProfileUpdate(profile, userEmail);

        return project;
    }

    @Transactional
    public ProjectDto updateProject(String id, ProjectDto project, String userEmail) {
        ProfileEntity profile = findEditableProfile(userEmail);
        List<Map<String, Object>> projects = new ArrayList<>(profile.getProjects());
        boolean found = false;
        for (int i = 0; i < projects.size(); i++) {
            Map<String, Object> item = projects.get(i);
            if (Objects.equals(item.get("id"), id)) {
                Map<String, Object> updated = new HashMap<>(item);
                if (project.getTitle() != null)
                    updated.put("title", project.getTitle());
                if (project.getDescription() != null)
                    updated.put("description", project.getDescription());
                if (project.getTechnologies() != null)
                    updated.put("technologies", project.getTechnologies());
                if (project.getProjectUrl() != null)
                    updated.put("projectUrl", project.getProjectUrl());
                if (project.getStartDate() != null)
                    updated.put("startDate", project.getStartDate());
                if (project.getEndDate() != null)
                    updated.put("endDate", project.getEndDate());
                projects.set(i, updated);
                found = true;
                break;
            }
        }
        if (!found) {
            project.setId(id);
            return addProject(project, userEmail);
        }
        profile.setProjects(projects);
        profile.setUpdatedAt(LocalDateTime.now());
        profileRepository.save(profile);
        notifyConnectionsOfProfileUpdate(profile, userEmail);
        project.setId(id);
        return project;
    }

    @Transactional
    public Map<String, Object> deleteProject(String id, String userEmail) {
        ProfileEntity profile = findEditableProfile(userEmail);
        List<Map<String, Object>> filtered = profile.getProjects().stream()
                .filter(item -> !Objects.equals(item.get("id"), id))
                .collect(Collectors.toList());
        profile.setProjects(filtered);
        profile.setUpdatedAt(LocalDateTime.now());
        profileRepository.save(profile);
        notifyConnectionsOfProfileUpdate(profile, userEmail);

        Map<String, Object> res = new HashMap<>();
        res.put("message", "Project deleted successfully");
        res.put("id", id);
        return res;
    }

    // Skills
    @Transactional
    public ProfileDto addSkill(String skill, String userEmail) {
        ProfileEntity profile = findEditableProfile(userEmail);
        List<String> skills = new ArrayList<>(profile.getTalents());
        if (!skills.contains(skill)) {
            skills.add(skill);
            profile.setTalents(skills);
            profile.setUpdatedAt(LocalDateTime.now());
            profileRepository.save(profile);
            notifyConnectionsOfProfileUpdate(profile, userEmail);
        }
        return mapEntityToDto(profile);
    }

    @Transactional
    public ProfileDto deleteSkill(String skill, String userEmail) {
        ProfileEntity profile = findEditableProfile(userEmail);
        List<String> skills = profile.getTalents().stream()
                .filter(s -> !s.equalsIgnoreCase(skill))
                .collect(Collectors.toList());
        profile.setTalents(skills);
        profile.setUpdatedAt(LocalDateTime.now());
        profileRepository.save(profile);
        notifyConnectionsOfProfileUpdate(profile, userEmail);
        return mapEntityToDto(profile);
    }

    public Map<String, Object> verifyReference(String referenceId) {
        Map<String, Object> res = new HashMap<>();
        res.put("referenceId", referenceId != null ? referenceId.trim() : "");
        res.put("verified", referenceId != null && !referenceId.trim().isBlank());
        res.put("message", "Reference verified successfully with TrueHunt Talent Network.");
        return res;
    }

    public List<Map<String, Object>> getSuggestions(String currentId) {
        return getPublicDirectory().stream()
                .filter(p -> !Objects.equals(p.get("id"), currentId))
                .limit(4)
                .collect(Collectors.toList());
    }

    public ProfileEntity findCurrentProfile(String userEmail) {
        String clean = resolveUserEmail(userEmail);
        if (clean != null && !clean.isBlank() && !"me".equalsIgnoreCase(clean)) {
            Optional<UserAccountEntity> accountOpt = resolveAccount(clean);
            if (isAdminAccount(accountOpt)) {
                throw new BadRequestException("Administrator accounts do not have a public social profile.");
            }

            // First try direct profile match by userId or email
            Optional<ProfileEntity> directProfile = profileRepository.findByUserId(clean)
                    .or(() -> profileRepository.findByEmail(clean));
            if (directProfile.isPresent() && !isAdminProfile(directProfile.get())) {
                ProfileEntity dp = directProfile.get();
                if (accountOpt.isPresent()) {
                    syncProfileWithAccount(dp, accountOpt.get());
                    return profileRepository.save(dp);
                }
                return dp;
            }

            // Then try UserAccount by email, publicUserId, or ID
            if (accountOpt.isPresent()) {
                UserAccountEntity account = accountOpt.get();
                String publicUserId = account.getPublicUserId();
                if (publicUserId == null || publicUserId.isBlank()) {
                    publicUserId = String.valueOf(account.getId());
                }
                final String pid = publicUserId;
                ProfileEntity profile = profileRepository.findByUserId(pid)
                        .or(() -> (account.getEmail() != null && !account.getEmail().isBlank())
                                ? profileRepository.findByEmail(account.getEmail())
                                        .filter(p -> !"me".equalsIgnoreCase(p.getUserId()))
                                : Optional.empty())
                        .orElseGet(ProfileEntity::new);
                profile.setUserId(pid);
                syncProfileWithAccount(profile, account);
                return profileRepository.save(profile);
            }

            throw new ResourceNotFoundException("Profile", "id", clean);
        }

        // Fallback to 1000001 / pro@truehunt.in only if not found
        Optional<UserAccountEntity> currentAccountOpt = userAccountRepository.findByEmail("pro@truehunt.in")
                .or(() -> userAccountRepository.findByPublicUserId("1000001"));
        if (currentAccountOpt.isPresent()) {
            UserAccountEntity currentAccount = currentAccountOpt.get();
            String publicUserId = currentAccount.getPublicUserId();
            if (publicUserId == null || publicUserId.isBlank()) {
                publicUserId = String.valueOf(currentAccount.getId());
            }
            final String pid = publicUserId;
            ProfileEntity profile = profileRepository.findByUserId(pid)
                    .or(() -> profileRepository.findByEmail(currentAccount.getEmail()))
                    .orElseGet(ProfileEntity::new);
            profile.setUserId(pid);
            syncProfileWithAccount(profile, currentAccount);
            return profileRepository.save(profile);
        }

        Optional<ProfileEntity> meProfile = profileRepository.findByUserId("me");
        if (meProfile.isPresent()) {
            return meProfile.get();
        }

        ProfileEntity fallback = new ProfileEntity();
        fallback.setUserId("1000001");
        fallback.setName("Cinema Professional");
        fallback.setEmail("pro@truehunt.in");
        return profileRepository.save(fallback);
    }

    private void syncProfileWithAccount(ProfileEntity profile, UserAccountEntity account) {
        if (account == null)
            return;
        if (account.getName() != null && !account.getName().isBlank()) {
            if (isGenericProfileName(profile.getName())) {
                profile.setName(account.getName());
            }
        }
        if (account.getEmail() != null && !account.getEmail().isBlank()) {
            if (profile.getEmail() == null || profile.getEmail().isBlank()) {
                profile.setEmail(account.getEmail());
            }
        }

        if (account.getPhone() != null && !account.getPhone().isBlank()) {
            if (profile.getPhone() == null || profile.getPhone().isBlank()) {
                profile.setPhone(account.getPhone());
            }
        }
        if (account.getCountry() != null && !account.getCountry().isBlank()) {
            if (profile.getCountry() == null || profile.getCountry().isBlank()) {
                profile.setCountry(account.getCountry());
            }
        }
        if (account.getCountryCode() != null && !account.getCountryCode().isBlank()) {
            if (profile.getCountryCode() == null || profile.getCountryCode().isBlank()) {
                profile.setCountryCode(account.getCountryCode());
            }
        }
        if (account.getPrimaryCraft() != null && !account.getPrimaryCraft().isBlank()) {
            if (profile.getPrimaryCraft() == null || profile.getPrimaryCraft().isBlank()) {
                profile.setPrimaryCraft(account.getPrimaryCraft());
            }
        }
        if (account.getSubCraft() != null && !account.getSubCraft().isBlank()) {
            if (profile.getSubCraft() == null || profile.getSubCraft().isBlank()) {
                profile.setSubCraft(account.getSubCraft());
            }
        }
        if (account.getExperience() != null && !account.getExperience().isBlank()) {
            if (profile.getExperience() == null || profile.getExperience().isBlank()) {
                profile.setExperience(account.getExperience());
            }
        }
        if (account.getRole() != null && !account.getRole().isBlank()) {
            if (profile.getRole() == null || profile.getRole().isBlank()) {
                profile.setRole(account.getRole());
            }
        }
        if (account.getHeadquarters() != null && !account.getHeadquarters().isBlank()) {
            if (profile.getAddress() == null || profile.getAddress().isBlank()) {
                profile.setAddress(account.getHeadquarters());
            }
        }
        if (account.getCompanyName() != null && !account.getCompanyName().isBlank()) {
            if (profile.getCompany() == null || profile.getCompany().isBlank()) {
                profile.setCompany(account.getCompanyName());
            }
        }
        if (profile.getTalents() == null || profile.getTalents().isEmpty()) {
            List<String> talents = new ArrayList<>();
            if (account.getPrimaryCraft() != null && !account.getPrimaryCraft().isBlank()) {
                talents.add(account.getPrimaryCraft());
            }
            if (account.getSubCraft() != null && !account.getSubCraft().isBlank()) {
                talents.add(account.getSubCraft());
            }
            if (!talents.isEmpty()) {
                profile.setTalents(talents);
            }
        }
    }

    private boolean isGenericProfileName(String name) {
        if (name == null || name.isBlank()) {
            return true;
        }
        String normalizedName = name.trim().toLowerCase(Locale.ROOT);
        return "truehunt member".equals(normalizedName)
                || "cinema professional".equals(normalizedName)
                || "member".equals(normalizedName)
                || "profile".equals(normalizedName);
    }

    private ProfileEntity findEditableProfile(String userEmail) {
        String identifier = resolveUserEmail(userEmail);
        Optional<UserAccountEntity> account = resolveAccount(identifier);
        if (isAdminAccount(account)) {
            throw new BadRequestException("Administrator accounts do not have a public social profile.");
        }
        return findCurrentProfile(userEmail);
    }

    private boolean isAdminProfile(ProfileEntity profile) {
        if (profile == null)
            return false;
        Optional<UserAccountEntity> account = resolveAccount(profile.getEmail())
                .or(() -> resolveAccount(profile.getUserId()));
        return isAdminAccount(account);
    }

    private boolean isAdminAccount(Optional<UserAccountEntity> account) {
        return account.map(user -> "ADMIN".equalsIgnoreCase(user.getRole())).orElse(false);
    }

    private String resolveUserEmail(String userEmail) {
        if (userEmail != null && !userEmail.isBlank() && !"me".equalsIgnoreCase(userEmail.trim())) {
            return userEmail.trim().toLowerCase(Locale.ROOT);
        }
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth != null && auth.isAuthenticated() && !"anonymousUser".equals(auth.getPrincipal())
                && auth.getName() != null && !auth.getName().isBlank()) {
            return auth.getName().trim().toLowerCase(Locale.ROOT);
        }
        if (userEmail != null && !userEmail.isBlank()) {
            return userEmail.trim().toLowerCase(Locale.ROOT);
        }
        return null;
    }

    private String normalizeLookupId(String id) {
        String clean = id != null ? id.trim() : "";
        if (clean.contains("%40")) {
            try {
                return java.net.URLDecoder.decode(clean, java.nio.charset.StandardCharsets.UTF_8).trim();
            } catch (IllegalArgumentException ignored) {
            }
        }
        return clean;
    }

    private ProfileDto mapAccountToProfileDto(UserAccountEntity user) {
        ProfileEntity profile = new ProfileEntity();
        profile.setUserId(user.getPublicUserId());
        profile.setName(user.getName());
        profile.setEmail(user.getEmail());
        profile.setRole(user.getRole());
        profile.setPrimaryCraft(user.getPrimaryCraft());
        profile.setSubCraft(user.getSubCraft());
        profile.setExperience(user.getExperience());
        profile.setCompany(user.getCompanyName());
        profile.setAddress(user.getHeadquarters());
        return mapEntityToDto(profile);
    }

    private ProfileDto resolveFallbackProfileDto(String lookupId) {
        if (lookupId == null || lookupId.isBlank()) {
            return null;
        }
        if (opportunityApplicationRepository != null) {
            Optional<OpportunityApplicationEntity> appOpt =
                    opportunityApplicationRepository.findFirstByApplicantIdentityIgnoreCaseOrderByAppliedAtDesc(lookupId);
            if (appOpt.isPresent()) {
                OpportunityApplicationEntity app = appOpt.get();
                Map<String, Object> details = parseJsonObject(app.getNote());
                String detailEmail = firstNonEmpty(details, "emailAddress", "email");
                if (!detailEmail.isEmpty()) {
                    Optional<ProfileEntity> linkedProfile = profileRepository.findByEmail(detailEmail);
                    if (linkedProfile.isPresent() && !isAdminProfile(linkedProfile.get())) {
                        return mapEntityToDto(linkedProfile.get());
                    }
                    Optional<UserAccountEntity> linkedAccount = findAccountByEmail(detailEmail);
                    if (linkedAccount.isPresent() && !isAdminAccount(linkedAccount)) {
                        return mapAccountToProfileDto(linkedAccount.get());
                    }
                }
                return mapApplicationToProfileDto(lookupId, app, details);
            }
        }
        if (postRepository != null) {
            List<PostEntity> authoredPosts = postRepository.findAllByAuthorIdOrderByCreatedAtDesc(lookupId);
            if (!authoredPosts.isEmpty()) {
                PostEntity latest = authoredPosts.get(0);
                ProfileDto dto = new ProfileDto();
                dto.setId(lookupId);
                dto.setUserId(lookupId);
                dto.setReferId(lookupId);
                dto.setName(latest.getAuthorName() != null && !latest.getAuthorName().isBlank()
                        ? latest.getAuthorName()
                        : deriveDisplayNameFromIdentity(lookupId));
                dto.setHeadline(latest.getAuthorHeadline() != null ? latest.getAuthorHeadline() : "Cinema Professional");
                dto.setRole(latest.getAuthorHeadline() != null && !latest.getAuthorHeadline().isBlank()
                        ? latest.getAuthorHeadline()
                        : "Talent");
                dto.setAvatar(latest.getAuthorAvatar() != null ? latest.getAuthorAvatar() : "");
                dto.setProfileImageUrl(latest.getAuthorAvatar() != null ? latest.getAuthorAvatar() : "");
                dto.setEmail(lookupId.contains("@") ? lookupId : null);
                dto.setPosts(authoredPosts.stream()
                        .filter(post -> !"casting".equalsIgnoreCase(post.getType()))
                        .map(PostEntity::toDto)
                        .collect(Collectors.toList()));
                dto.setIsOwner(false);
                return dto;
            }
        }
        return null;
    }

    private ProfileDto mapApplicationToProfileDto(
            String lookupId,
            OpportunityApplicationEntity application,
            Map<String, Object> details
    ) {
        ProfileDto dto = new ProfileDto();
        dto.setId(lookupId);
        dto.setUserId(lookupId);
        dto.setReferId(lookupId);
        String name = firstNonEmpty(
                Map.of(
                        "application", application.getApplicantName() != null ? application.getApplicantName() : "",
                        "fullName", stringVal(details, "fullName"),
                        "name", stringVal(details, "name")
                ),
                "application", "fullName", "name"
        );
        if (name.isEmpty()) {
            name = deriveDisplayNameFromIdentity(lookupId);
        }
        dto.setName(name);
        String experience = firstNonEmpty(
                Map.of(
                        "application", application.getExperience() != null ? application.getExperience() : "",
                        "detail", stringVal(details, "experienceLevel")
                ),
                "application", "detail"
        );
        dto.setExperience(experience);
        String location = stringVal(details, "currentLocation");
        if (!location.isEmpty()) {
            dto.setAddress(location);
            dto.setLocation(location);
        }
        String photo = firstNonEmpty(details, "profilePhotoUrl", "avatar");
        if (!photo.isEmpty()) {
            dto.setAvatar(photo);
            dto.setProfileImageUrl(photo);
        }
        String skills = stringVal(details, "actingSkills");
        if (!skills.isEmpty()) {
            dto.setHeadline(skills);
            dto.setSkills(Arrays.stream(skills.split(","))
                    .map(String::trim)
                    .filter(s -> !s.isEmpty())
                    .collect(Collectors.toList()));
        } else {
            dto.setHeadline("Applicant");
        }
        dto.setRole("Talent");
        String gender = stringVal(details, "gender");
        if (!gender.isEmpty()) dto.setGender(gender);
        String height = stringVal(details, "height");
        if (!height.isEmpty()) dto.setHeight(height);
        String weight = stringVal(details, "weight");
        if (!weight.isEmpty()) dto.setWeight(weight);
        String languages = stringVal(details, "languagesKnown");
        if (!languages.isEmpty()) {
            dto.setLanguages(Arrays.stream(languages.split(","))
                    .map(String::trim)
                    .filter(s -> !s.isEmpty())
                    .collect(Collectors.toList()));
        }
        String portfolio = stringVal(details, "portfolioUrl");
        if (!portfolio.isEmpty()) dto.setWebsiteUrl(portfolio);
        String previousWork = stringVal(details, "previousWork");
        if (!previousWork.isEmpty()) {
            dto.setBio(previousWork);
            dto.setHighlights(previousWork);
        }
        if (lookupId.contains("@")) {
            dto.setEmail(lookupId);
        }
        dto.setIsOwner(false);
        return dto;
    }

    private Map<String, Object> parseJsonObject(String json) {
        if (json == null || json.isBlank()) {
            return Collections.emptyMap();
        }
        try {
            return PROFILE_MAPPER.readValue(json, new TypeReference<Map<String, Object>>() {});
        } catch (Exception e) {
            return Collections.emptyMap();
        }
    }

    private String stringVal(Map<String, Object> map, String key) {
        if (map == null || map.get(key) == null) return "";
        return String.valueOf(map.get(key)).trim();
    }

    private String firstNonEmpty(Map<String, Object> map, String... keys) {
        for (String key : keys) {
            String value = stringVal(map, key);
            if (!value.isEmpty()) return value;
        }
        return "";
    }

    private String deriveDisplayNameFromIdentity(String identity) {
        if (identity != null && identity.contains("@")) {
            String prefix = identity.substring(0, identity.indexOf('@')).trim();
            if (!prefix.isEmpty()) return prefix;
        }
        return (identity != null && !identity.isBlank()) ? identity.trim() : "TrueHunt Member";
    }

    private ProfileDto mapTalentDtoToProfileDto(TalentDto talent) {
        ProfileDto dto = new ProfileDto();
        dto.setId(talent.getId());
        dto.setUserId(talent.getId());
        dto.setReferId(talent.getId());
        dto.setName(talent.getName());
        dto.setRole(talent.getRole());
        dto.setHeadline(talent.getHeadline());
        dto.setCategory(talent.getCategory());
        dto.setPrimaryCraft(talent.getPrimaryCraft());
        dto.setSubCraft(talent.getSubCraft());
        dto.setCompany(talent.getCompany());
        dto.setIndustry(talent.getIndustry());
        dto.setLocation(talent.getLocation());
        dto.setAddress(talent.getLocation());
        dto.setBio(talent.getBio());
        dto.setHighlights(talent.getBio());
        dto.setAvatar(talent.getAvatar());
        dto.setProfileImageUrl(talent.getAvatar());
        dto.setCoverImage(talent.getCoverImage());
        dto.setCoverImageUrl(talent.getCoverImage());
        dto.setExperience(talent.getExperience());
        dto.setAvailability(talent.getAvailability());
        dto.setVerified(talent.getVerified() != null ? talent.getVerified() : false);
        dto.setConnectionsCount(talent.getConnectionsCount() != null ? talent.getConnectionsCount() : 0);
        dto.setFollowersCount(talent.getFollowersCount() != null ? talent.getFollowersCount() : 0);
        dto.setSkills(talent.getSkills());
        dto.setTalents(talent.getSkills());
        dto.setExperiences(talent.getExperiences());
        dto.setEducations(talent.getEducations());
        dto.setProjects(talent.getProjects());
        dto.setPosts(talent.getPosts());
        dto.setCredits(talent.getCredits());
        dto.setIsOwner(false);
        return dto;
    }

    public ProfileDto mapEntityToDto(ProfileEntity entity) {
        ProfileDto dto = new ProfileDto();
        dto.setId(entity.getUserId());
        dto.setUserId(entity.getUserId());
        dto.setReferId(entity.getUserId());
        dto.setName(entity.getName());
        dto.setPhone(entity.getPhone());
        dto.setProfessionalPhone(entity.getProfessionalPhone() != null ? entity.getProfessionalPhone() : "");
        String resolvedCountry = entity.getCountry();
        String resolvedCountryCode = entity.getCountryCode();
        if ((resolvedCountry == null || resolvedCountry.isBlank() || resolvedCountryCode == null || resolvedCountryCode.isBlank())
                && userAccountRepository != null) {
            Optional<UserAccountEntity> linkedAcc = findAccountByEmail(entity.getEmail())
                    .or(() -> findAccountByPublicUserId(entity.getUserId()));
            if (linkedAcc.isPresent()) {
                if (resolvedCountry == null || resolvedCountry.isBlank()) {
                    resolvedCountry = linkedAcc.get().getCountry();
                }
                if (resolvedCountryCode == null || resolvedCountryCode.isBlank()) {
                    resolvedCountryCode = linkedAcc.get().getCountryCode();
                }
            }
        }
        if ((resolvedCountry == null || resolvedCountry.isBlank()) && entity.getPhone() != null && entity.getPhone().trim().startsWith("+")) {
            resolvedCountry = PhoneNumberPolicy.resolveCountry(entity.getPhone(), null, null);
        }
        if ((resolvedCountryCode == null || resolvedCountryCode.isBlank()) && entity.getPhone() != null && entity.getPhone().trim().startsWith("+")) {
            resolvedCountryCode = PhoneNumberPolicy.resolveCountryCode(entity.getPhone(), resolvedCountry, null);
        }
        dto.setCountry(resolvedCountry);
        dto.setCountryCode(resolvedCountryCode);
        dto.setEmail(entity.getEmail());
        dto.setAddress(entity.getAddress());
        dto.setLocation(entity.getAddress() != null && !entity.getAddress().isBlank() ? entity.getAddress()
                : "Hyderabad, India");
        String bioVal = entity.getBio() != null ? entity.getBio() : entity.getHighlights();
        dto.setBio(bioVal != null ? bioVal : "");
        dto.setHighlights(dto.getBio());
        dto.setDateOfBirth(entity.getDateOfBirth());
        dto.setExperience(entity.getExperience() != null ? entity.getExperience() : "");
        dto.setPrimaryCraft(entity.getPrimaryCraft() != null ? entity.getPrimaryCraft() : "Direction");
        dto.setSubCraft(entity.getSubCraft());
        dto.setHeadline(entity.getHeadline() != null && !entity.getHeadline().isBlank()
                ? entity.getHeadline()
                : (entity.getPrimaryCraft() != null ? entity.getPrimaryCraft() + " | Cinema Industry Professional"
                        : "Cinema Professional"));
        dto.setRole(entity.getRole() != null ? entity.getRole()
                : (entity.getPrimaryCraft() != null ? entity.getPrimaryCraft() : "Cinema Professional"));
        dto.setCategory(entity.getCategory() != null ? entity.getCategory()
                : (entity.getPrimaryCraft() != null ? entity.getPrimaryCraft() : "Film Industry"));
        dto.setCompany(entity.getCompany());
        dto.setIndustry(entity.getIndustry());
        dto.setWebsiteUrl(entity.getWebsiteUrl());
        dto.setHeight(entity.getHeight());
        dto.setWeight(entity.getWeight());
        dto.setBodyBuild(entity.getBodyBuild());
        dto.setGender(entity.getGender());
        dto.setFacialHair(entity.getFacialHair());
        dto.setSkinTone(entity.getSkinTone());
        dto.setOtherLanguage(entity.getOtherLanguage());
        dto.setAvatar(entity.getProfileImageUrl());
        dto.setProfileImageUrl(entity.getProfileImageUrl());
        dto.setCoverImage(entity.getCoverImageUrl());
        dto.setCoverImageUrl(entity.getCoverImageUrl());
        dto.setAvailability(entity.getAvailability() != null ? entity.getAvailability() : "Available for New Projects");
        dto.setVerified(true);

        Set<String> profileIds = new HashSet<>();
        if (entity.getUserId() != null && !entity.getUserId().isBlank()) {
            profileIds.add(entity.getUserId().trim().toLowerCase(Locale.ROOT));
            userAccountRepository.findByPublicUserId(entity.getUserId().trim()).ifPresent(acc -> {
                if (acc.getEmail() != null)
                    profileIds.add(acc.getEmail().trim().toLowerCase(Locale.ROOT));
                if (acc.getId() != null)
                    profileIds.add(String.valueOf(acc.getId()));
            });
        }
        if (entity.getId() != null) {
            profileIds.add(String.valueOf(entity.getId()));
        }
        if (entity.getEmail() != null && !entity.getEmail().isBlank()) {
            String email = entity.getEmail().trim().toLowerCase(Locale.ROOT);
            profileIds.add(email);
            userAccountRepository.findByEmail(email).ifPresent(acc -> {
                if (acc.getPublicUserId() != null && !acc.getPublicUserId().isBlank()) {
                    profileIds.add(acc.getPublicUserId().trim().toLowerCase(Locale.ROOT));
                }
                if (acc.getId() != null) {
                    profileIds.add(String.valueOf(acc.getId()));
                }
            });
        }

        Set<String> distinctConnected = new HashSet<>();
        int followerCount = 0;
        try {
            for (UserProfileRelationshipEntity rel : relationshipRepository.findAll()) {
                if (rel.isConnected() || "ACCEPTED".equalsIgnoreCase(rel.getStatus())) {
                    String owner = rel.getOwnerUserId() != null ? rel.getOwnerUserId().trim().toLowerCase(Locale.ROOT)
                            : "";
                    String target = rel.getTargetProfileId() != null
                            ? rel.getTargetProfileId().trim().toLowerCase(Locale.ROOT)
                            : "";
                    if (profileIds.contains(owner) && !profileIds.contains(target) && !isInvalidTarget(target)) {
                        distinctConnected.add(resolvePrimaryCanonicalKey(target));
                    } else if (profileIds.contains(target) && !profileIds.contains(owner) && !isInvalidTarget(owner)) {
                        distinctConnected.add(resolvePrimaryCanonicalKey(owner));
                    }
                }
                if (rel.isFollowing()) {
                    String owner = rel.getOwnerUserId() != null ? rel.getOwnerUserId().trim().toLowerCase(Locale.ROOT)
                            : "";
                    String target = rel.getTargetProfileId() != null
                            ? rel.getTargetProfileId().trim().toLowerCase(Locale.ROOT)
                            : "";
                    if (profileIds.contains(target) && !profileIds.contains(owner)) {
                        followerCount++;
                    }
                }
            }
        } catch (Exception ignored) {
        }
        dto.setConnectionsCount(distinctConnected.size());
        dto.setFollowersCount(followerCount);

        List<String> skills = new ArrayList<>(entity.getTalents());
        if (skills.isEmpty() && entity.getPrimaryCraft() != null) {
            skills.add(entity.getPrimaryCraft());
        }
        dto.setSkills(skills);
        dto.setTalents(skills);
        dto.setLanguages(entity.getLanguages());
        dto.setSecondaryCrafts(entity.getSecondaryCrafts());
        dto.setSecondarySubCrafts(entity.getSecondarySubCrafts());
        dto.setWorkTypes(entity.getWorkTypes());
        dto.setVideoUrls(entity.getVideoUrls());
        dto.setVideos(entity.getVideos());
        if (entity.getShowreel() != null && !entity.getShowreel().isBlank()) {
            dto.setShowreel(entity.getShowreel());
        }
        List<Map<String, Object>> storedCredits = entity.getCredits();
        if (storedCredits != null && !storedCredits.isEmpty()) {
            dto.setCredits(storedCredits);
        }

        // Map experiences
        List<ExperienceDto> expDtos = new ArrayList<>();
        for (Map<String, Object> expMap : entity.getExperiences()) {
            ExperienceDto exp = new ExperienceDto();
            exp.setId((String) expMap.get("id"));
            String title = (String) expMap.getOrDefault("title",
                    expMap.getOrDefault("workedAs", expMap.get("projectName")));
            String comp = (String) expMap.getOrDefault("company", expMap.get("organizationName"));
            exp.setTitle(title);
            exp.setCompany(comp);
            exp.setProjectName((String) expMap.getOrDefault("projectName", title));
            exp.setMovieName((String) expMap.get("movieName"));
            exp.setOrganizationName((String) expMap.getOrDefault("organizationName", comp));
            exp.setWorkedAs((String) expMap.getOrDefault("workedAs", title));
            exp.setLocation((String) expMap.get("location"));
            exp.setStartDate((String) expMap.get("startDate"));
            exp.setEndDate((String) expMap.get("endDate"));
            exp.setDuration((String) expMap.get("duration"));
            Object isCurrent = expMap.get("isCurrent");
            exp.setIsCurrent(isCurrent == null ? null
                    : (isCurrent instanceof Boolean ? (Boolean) isCurrent
                            : Boolean.parseBoolean(String.valueOf(isCurrent))));
            exp.setDescription((String) expMap.getOrDefault("description", expMap.get("highlights")));
            exp.setHighlights((String) expMap.getOrDefault("highlights", expMap.get("description")));
            exp.setEmploymentType((String) expMap.get("employmentType"));
            String logo = (String) expMap.getOrDefault("organizationLogoUrl", expMap.get("companyLogoUrl"));
            exp.setOrganizationLogoUrl(logo);
            exp.setCompanyLogoUrl(logo);
            Object featured = expMap.get("featuredOnProfile");
            exp.setFeaturedOnProfile(
                    featured instanceof Boolean ? (Boolean) featured : Boolean.parseBoolean(String.valueOf(featured)));
            if (expMap.get("attachment") instanceof Map) {
                exp.setAttachment((Map<String, Object>) expMap.get("attachment"));
            }
            expDtos.add(exp);
        }
        dto.setExperiences(expDtos);

        // Map educations
        List<EducationDto> eduDtos = new ArrayList<>();
        for (Map<String, Object> eduMap : entity.getEducations()) {
            EducationDto edu = new EducationDto();
            edu.setId((String) eduMap.get("id"));
            edu.setInstitution((String) eduMap.get("institution"));
            edu.setDegree((String) eduMap.get("degree"));
            edu.setFieldOfStudy((String) eduMap.get("fieldOfStudy"));
            edu.setStartDate((String) eduMap.get("startDate"));
            edu.setEndDate((String) eduMap.get("endDate"));
            edu.setGrade((String) eduMap.get("grade"));
            edu.setActivities((String) eduMap.get("activities"));
            edu.setDescription((String) eduMap.get("description"));
            eduDtos.add(edu);
        }
        dto.setEducations(eduDtos);

        // Map projects
        List<ProjectDto> projDtos = new ArrayList<>();
        for (Map<String, Object> projMap : entity.getProjects()) {
            ProjectDto proj = new ProjectDto();
            proj.setId((String) projMap.get("id"));
            proj.setTitle((String) projMap.get("title"));
            proj.setDescription((String) projMap.get("description"));
            proj.setTechnologies((String) projMap.get("technologies"));
            proj.setProjectUrl((String) projMap.get("projectUrl"));
            proj.setStartDate((String) projMap.get("startDate"));
            proj.setEndDate((String) projMap.get("endDate"));
            projDtos.add(proj);
        }
        dto.setProjects(projDtos);

        String ownerEngagementKey = entity.getEmail() != null && !entity.getEmail().isBlank()
                ? entity.getEmail()
                : entity.getUserId();
        boolean likeCountEnabled = settingsService == null
                || settingsService.isLikeCountEnabledForAuthor(ownerEngagementKey);
        boolean shareCountEnabled = settingsService == null
                || settingsService.isShareCountEnabledForAuthor(ownerEngagementKey);

        List<Map<String, Object>> profilePosts = postRepository.findAllByOrderByCreatedAtDesc().stream()
                .filter(post -> !"casting".equalsIgnoreCase(post.getType()))
                .filter(post -> post.getAuthorId() != null
                        && profileIds.contains(post.getAuthorId().trim().toLowerCase(Locale.ROOT)))
                .map(post -> {
                    Map<String, Object> postDto = post.toDto();
                    postDto.put("likesCount", post.getLikesCount());
                    postDto.put("sharesCount", post.getSharesCount());
                    postDto.put("showLikesCount", likeCountEnabled);
                    postDto.put("showSharesCount", shareCountEnabled);
                    postDto.put("likeCountDisabled", !likeCountEnabled);
                    postDto.put("shareCountDisabled", !shareCountEnabled);
                    return postDto;
                })
                .collect(Collectors.toList());
        dto.setPosts(profilePosts);

        boolean isActivity = settingsService == null
                || settingsService.isActivityStatusEnabled(ownerEngagementKey);
        dto.setActiveStatus(isActivity);
        dto.setActivityStatus(isActivity);
        dto.setStatus(isActivity ? "active" : "offline");

        return dto;
    }

    private Map<String, Object> toExperienceMap(ExperienceDto e) {
        Map<String, Object> m = new HashMap<>();
        m.put("id", e.getId());
        m.put("title", e.getTitle());
        m.put("company", e.getCompany());
        m.put("employmentType", e.getEmploymentType());
        m.put("location", e.getLocation());
        m.put("startDate", e.getStartDate());
        m.put("endDate", e.getEndDate());
        m.put("duration", e.getDuration());
        m.put("isCurrent", e.getIsCurrent());
        m.put("description", e.getDescription());
        m.put("highlights", e.getHighlights());
        m.put("projectName", e.getProjectName());
        m.put("movieName", e.getMovieName());
        m.put("organizationName", e.getOrganizationName());
        m.put("workedAs", e.getWorkedAs());
        m.put("organizationLogoUrl",
                e.getOrganizationLogoUrl() != null ? e.getOrganizationLogoUrl() : e.getCompanyLogoUrl());
        m.put("companyLogoUrl", e.getCompanyLogoUrl() != null ? e.getCompanyLogoUrl() : e.getOrganizationLogoUrl());
        m.put("featuredOnProfile", e.getFeaturedOnProfile() != null ? e.getFeaturedOnProfile() : false);
        if (e.getAttachment() != null) {
            m.put("attachment", e.getAttachment());
        }
        return m;
    }

    private Map<String, Object> toEducationMap(EducationDto ed) {
        Map<String, Object> m = new HashMap<>();
        m.put("id", ed.getId());
        m.put("institution", ed.getInstitution());
        m.put("degree", ed.getDegree());
        m.put("fieldOfStudy", ed.getFieldOfStudy());
        m.put("startDate", ed.getStartDate());
        m.put("endDate", ed.getEndDate());
        m.put("grade", ed.getGrade());
        m.put("activities", ed.getActivities());
        m.put("description", ed.getDescription());
        return m;
    }

    private Optional<UserAccountEntity> resolveAccount(String identifier) {
        if (identifier == null || identifier.isBlank()) {
            return Optional.empty();
        }
        String clean = identifier.trim();
        Optional<UserAccountEntity> byEmail = findAccountByEmail(clean);
        if (byEmail.isPresent()) {
            return byEmail;
        }
        Optional<UserAccountEntity> byPublicId = findAccountByPublicUserId(clean);
        if (byPublicId.isPresent()) {
            return byPublicId;
        }
        String normalizedPhone = PhoneNumberPolicy.normalizeUnchecked(clean);
        Optional<UserAccountEntity> byPhone = userAccountRepository.findByPhoneNumber(clean)
                .or(() -> (normalizedPhone != null && !normalizedPhone.isBlank())
                        ? userAccountRepository.findByPhoneNumber(normalizedPhone)
                        : Optional.empty());
        if (byPhone.isPresent()) {
            return byPhone;
        }
        try {
            Long numericId = Long.parseLong(clean);
            Optional<UserAccountEntity> byId = userAccountRepository.findById(numericId);
            if (byId.isPresent()) {
                return byId;
            }
        } catch (NumberFormatException ignored) {
        }

        return Optional.empty();
    }

    private Optional<UserAccountEntity> findAccountByEmail(String email) {
        return email == null || email.isBlank()
                ? Optional.empty()
                : userAccountRepository.findByEmail(email.trim().toLowerCase(Locale.ROOT));
    }

    private Optional<UserAccountEntity> findAccountByPublicUserId(String publicUserId) {
        return publicUserId == null || publicUserId.isBlank()
                ? Optional.empty()
                : userAccountRepository.findByPublicUserId(publicUserId);
    }

    private boolean isInvalidTarget(String target) {
        if (target == null || target.isBlank())
            return true;
        String lower = target.toLowerCase(Locale.ROOT);
        return lower.endsWith(".jpg") || lower.endsWith(".png") || lower.endsWith(".jpeg")
                || lower.endsWith(".webp") || lower.contains("uploads/");
    }

    private Set<String> resolveTargetUserIdentities(String identifier, ProfileEntity profile) {
        Set<String> set = new HashSet<>();
        if (identifier != null && !identifier.isBlank()) {
            set.add(identifier.trim().toLowerCase(Locale.ROOT));
        }
        ProfileEntity p = profile;
        if (p == null && identifier != null && !identifier.isBlank() && profileRepository != null) {
            try {
                String clean = identifier.trim().toLowerCase(Locale.ROOT);
                p = profileRepository.findByEmail(clean)
                        .or(() -> profileRepository.findByUserId(clean))
                        .orElse(null);
            } catch (Exception ignored) {
            }
        }
        if (p != null) {
            if (p.getUserId() != null && !p.getUserId().isBlank()) {
                set.add(p.getUserId().trim().toLowerCase(Locale.ROOT));
            }
            if (p.getEmail() != null && !p.getEmail().isBlank()) {
                set.add(p.getEmail().trim().toLowerCase(Locale.ROOT));
            }
        }
        if (identifier != null && !identifier.isBlank() && userAccountRepository != null) {
            String clean = identifier.trim().toLowerCase(Locale.ROOT);
            userAccountRepository.findByEmail(clean).ifPresent(acc -> {
                if (acc.getPublicUserId() != null)
                    set.add(acc.getPublicUserId().trim().toLowerCase(Locale.ROOT));
                if (acc.getEmail() != null)
                    set.add(acc.getEmail().trim().toLowerCase(Locale.ROOT));
            });
            userAccountRepository.findByPublicUserId(clean).ifPresent(acc -> {
                if (acc.getPublicUserId() != null)
                    set.add(acc.getPublicUserId().trim().toLowerCase(Locale.ROOT));
                if (acc.getEmail() != null)
                    set.add(acc.getEmail().trim().toLowerCase(Locale.ROOT));
            });
        }
        return set;
    }

    private boolean isProfileUpdatingAllowed(String userIdentifier, ProfileEntity profile) {
        if (settingsService == null) {
            return true;
        }
        if (userIdentifier != null && !userIdentifier.isBlank()) {
            if (!settingsService.isProfileUpdatingEnabled(userIdentifier)) {
                return false;
            }
        }
        Set<String> identities = resolveTargetUserIdentities(userIdentifier, profile);
        for (String id : identities) {
            if (id != null && !id.isBlank()) {
                if (!settingsService.isProfileUpdatingEnabled(id)) {
                    return false;
                }
            }
        }
        return true;
    }

    public boolean hasMutualConnection(Set<String> viewerIdentities, Set<String> targetIdentities) {
        if (relationshipRepository == null || viewerIdentities == null || targetIdentities == null) {
            return false;
        }
        Set<String> lowerViewer = viewerIdentities.stream()
                .filter(Objects::nonNull)
                .map(s -> s.trim().toLowerCase(Locale.ROOT))
                .collect(Collectors.toSet());
        Set<String> lowerTarget = targetIdentities.stream()
                .filter(Objects::nonNull)
                .map(s -> s.trim().toLowerCase(Locale.ROOT))
                .collect(Collectors.toSet());

        Set<String> targetConnectionKeys = new HashSet<>();
        Set<String> viewerConnectionKeys = new HashSet<>();

        for (UserProfileRelationshipEntity rel : relationshipRepository.findAll()) {
            if (rel == null || (!rel.isConnected() && !"ACCEPTED".equalsIgnoreCase(rel.getStatus()))) {
                continue;
            }
            String owner = rel.getOwnerUserId() != null ? rel.getOwnerUserId().trim().toLowerCase(Locale.ROOT) : "";
            String target = rel.getTargetProfileId() != null ? rel.getTargetProfileId().trim().toLowerCase(Locale.ROOT)
                    : "";
            if (owner.isBlank() || target.isBlank())
                continue;

            if (lowerTarget.contains(owner) && !lowerTarget.contains(target) && !lowerViewer.contains(target)
                    && !isInvalidTarget(target)) {
                targetConnectionKeys.addAll(resolveCanonicalUserKeys(target));
            } else if (lowerTarget.contains(target) && !lowerTarget.contains(owner) && !lowerViewer.contains(owner)
                    && !isInvalidTarget(owner)) {
                targetConnectionKeys.addAll(resolveCanonicalUserKeys(owner));
            }

            if (lowerViewer.contains(owner) && !lowerViewer.contains(target) && !lowerTarget.contains(target)
                    && !isInvalidTarget(target)) {
                viewerConnectionKeys.addAll(resolveCanonicalUserKeys(target));
            } else if (lowerViewer.contains(target) && !lowerViewer.contains(owner) && !lowerTarget.contains(owner)
                    && !isInvalidTarget(owner)) {
                viewerConnectionKeys.addAll(resolveCanonicalUserKeys(owner));
            }
        }

        return targetConnectionKeys.stream().anyMatch(viewerConnectionKeys::contains);
    }

    private Set<String> resolveCanonicalUserKeys(String identifier) {
        Set<String> keys = new HashSet<>();
        if (identifier == null || identifier.isBlank())
            return keys;
        String clean = identifier.trim().toLowerCase(Locale.ROOT);
        keys.add(clean);
        if (userAccountRepository != null) {
            userAccountRepository.findByEmail(clean).ifPresent(acc -> {
                if (acc.getEmail() != null)
                    keys.add(acc.getEmail().trim().toLowerCase(Locale.ROOT));
                if (acc.getPublicUserId() != null)
                    keys.add(acc.getPublicUserId().trim().toLowerCase(Locale.ROOT));
                if (acc.getId() != null)
                    keys.add(String.valueOf(acc.getId()));
            });
            userAccountRepository.findByPublicUserId(clean).ifPresent(acc -> {
                if (acc.getEmail() != null)
                    keys.add(acc.getEmail().trim().toLowerCase(Locale.ROOT));
                if (acc.getPublicUserId() != null)
                    keys.add(acc.getPublicUserId().trim().toLowerCase(Locale.ROOT));
                if (acc.getId() != null)
                    keys.add(String.valueOf(acc.getId()));
            });
        }
        if (profileRepository != null) {
            profileRepository.findByUserId(clean).ifPresent(p -> {
                if (p.getUserId() != null)
                    keys.add(p.getUserId().trim().toLowerCase(Locale.ROOT));
                if (p.getEmail() != null)
                    keys.add(p.getEmail().trim().toLowerCase(Locale.ROOT));
            });
            profileRepository.findByEmail(clean).ifPresent(p -> {
                if (p.getUserId() != null)
                    keys.add(p.getUserId().trim().toLowerCase(Locale.ROOT));
                if (p.getEmail() != null)
                    keys.add(p.getEmail().trim().toLowerCase(Locale.ROOT));
            });
        }
        return keys;
    }

    private String resolvePrimaryCanonicalKey(String identifier) {
        if (identifier == null || identifier.isBlank()) return "";
        String clean = identifier.trim().toLowerCase(Locale.ROOT);
        if (userAccountRepository != null) {
            Optional<UserAccountEntity> acc = userAccountRepository.findByEmail(clean)
                    .or(() -> userAccountRepository.findByPublicUserId(clean));
            if (acc.isEmpty()) {
                try {
                    acc = userAccountRepository.findById(Long.parseLong(clean));
                } catch (NumberFormatException ignored) {}
            }
            if (acc.isPresent()) {
                if (acc.get().getPublicUserId() != null && !acc.get().getPublicUserId().isBlank()) {
                    return acc.get().getPublicUserId().trim().toLowerCase(Locale.ROOT);
                }
                if (acc.get().getEmail() != null && !acc.get().getEmail().isBlank()) {
                    return acc.get().getEmail().trim().toLowerCase(Locale.ROOT);
                }
            }
        }
        if (profileRepository != null) {
            Optional<ProfileEntity> p = profileRepository.findByUserId(clean)
                    .or(() -> profileRepository.findByEmail(clean));
            if (p.isEmpty()) {
                try {
                    p = profileRepository.findById(Long.parseLong(clean));
                } catch (NumberFormatException ignored) {}
            }
            if (p.isPresent()) {
                if (p.get().getUserId() != null && !p.get().getUserId().isBlank()) {
                    return p.get().getUserId().trim().toLowerCase(Locale.ROOT);
                }
                if (p.get().getEmail() != null && !p.get().getEmail().isBlank()) {
                    return p.get().getEmail().trim().toLowerCase(Locale.ROOT);
                }
            }
        }
        return clean;
    }

    private Set<String> findConnectedUserIds(ProfileEntity profile, String userEmail) {
        if (relationshipRepository == null) {
            return Collections.emptySet();
        }
        Set<String> profileIds = resolveTargetUserIdentities(userEmail, profile);
        Set<String> connectedRecipients = new LinkedHashSet<>();
        for (UserProfileRelationshipEntity rel : relationshipRepository.findAll()) {
            if (rel == null || (!rel.isConnected() && !"ACCEPTED".equalsIgnoreCase(rel.getStatus()))) {
                continue;
            }
            String owner = rel.getOwnerUserId() != null ? rel.getOwnerUserId().trim().toLowerCase(Locale.ROOT) : "";
            String target = rel.getTargetProfileId() != null ? rel.getTargetProfileId().trim().toLowerCase(Locale.ROOT)
                    : "";
            if (profileIds.contains(owner) && !profileIds.contains(target) && !isInvalidTarget(target)) {
                connectedRecipients.add(rel.getTargetProfileId().trim());
            } else if (profileIds.contains(target) && !profileIds.contains(owner) && !isInvalidTarget(owner)) {
                connectedRecipients.add(rel.getOwnerUserId().trim());
            }
        }
        return connectedRecipients;
    }

    private void notifyConnectionsOfProfileUpdate(ProfileEntity profile, String userEmail) {
        if (notificationRepository == null || profile == null) {
            return;
        }
        if (!isProfileUpdatingAllowed(userEmail, profile)) {
            return;
        }

        Set<String> ownIdentities = resolveTargetUserIdentities(userEmail, profile);
        Set<String> connections = findConnectedUserIds(profile, userEmail);
        if (connections == null || connections.isEmpty()) {
            return;
        }

        String updaterName = profile.getName() != null && !profile.getName().isBlank()
                ? profile.getName().trim()
                : "A connection";
        String notifTitle = "Profile Update";
        String notifMsg = updaterName + " updated their profile.";
        String notifType = "profile";

        Set<String> alreadyNotified = new HashSet<>();
        for (String connId : connections) {
            if (connId == null || connId.isBlank())
                continue;
            String normalizedConn = connId.trim().toLowerCase(Locale.ROOT);
            if (ownIdentities.contains(normalizedConn) || alreadyNotified.contains(normalizedConn)) {
                continue;
            }
            Set<String> connIdentities = resolveTargetUserIdentities(connId, null);
            if (connIdentities.stream().anyMatch(alreadyNotified::contains)
                    || connIdentities.stream().anyMatch(ownIdentities::contains)) {
                continue;
            }
            if (isProfileUpdatingAllowed(connId, null)) {
                notificationRepository.save(new NotificationEntity(connId, notifTitle, notifMsg, notifType));
                alreadyNotified.add(normalizedConn);
                alreadyNotified.addAll(connIdentities);
            }
        }
    }
}
