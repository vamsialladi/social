package com.truehunt.social.service;

import com.truehunt.social.dto.ChatMessageDto;
import com.truehunt.social.dto.ConnectionRequestDto;
import com.truehunt.social.dto.TalentDto;
import com.truehunt.social.exception.BadRequestException;
import com.truehunt.social.model.ConnectionGroupEntity;
import com.truehunt.social.model.NetworkProfileEntity;
import com.truehunt.social.model.NotificationEntity;
import com.truehunt.social.model.PostEntity;
import com.truehunt.social.model.ProfileEntity;
import com.truehunt.social.model.UserAccountEntity;
import com.truehunt.social.model.UserProfileRelationshipEntity;
import com.truehunt.social.repository.ConnectionGroupRepository;
import com.truehunt.social.repository.NetworkProfileRepository;
import com.truehunt.social.repository.NotificationRepository;
import com.truehunt.social.repository.PostRepository;
import com.truehunt.social.repository.ProfileRepository;
import com.truehunt.social.repository.UserAccountRepository;
import com.truehunt.social.repository.UserProfileRelationshipRepository;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.util.*;
import java.util.stream.Collectors;

@Service
public class ConnectionService {

    private static final int MAX_CONNECTION_NOTE_LENGTH = 500;

    private final NetworkProfileRepository networkProfileRepository;
    private final NotificationRepository notificationRepository;
    private final ProfileRepository profileRepository;
    private final UserAccountRepository userAccountRepository;
    private final UserProfileRelationshipRepository relationshipRepository;
    private final MessageService messageService;
    private final ObjectProvider<TalentService> talentServiceProvider;
    private final ObjectProvider<SimpMessagingTemplate> messagingTemplateProvider;
    private final PostRepository postRepository;
    private final SettingsService settingsService;
    private final ObjectProvider<ConnectionGroupRepository> connectionGroupRepositoryProvider;

    public ConnectionService(NetworkProfileRepository networkProfileRepository,
            NotificationRepository notificationRepository,
            ProfileRepository profileRepository,
            UserAccountRepository userAccountRepository,
            UserProfileRelationshipRepository relationshipRepository,
            MessageService messageService,
            ObjectProvider<TalentService> talentServiceProvider,
            ObjectProvider<SimpMessagingTemplate> messagingTemplateProvider) {
        this(networkProfileRepository, notificationRepository, profileRepository, userAccountRepository,
                relationshipRepository, messageService, talentServiceProvider, messagingTemplateProvider, null, null, null);
    }

    public ConnectionService(NetworkProfileRepository networkProfileRepository,
            NotificationRepository notificationRepository,
            ProfileRepository profileRepository,
            UserAccountRepository userAccountRepository,
            UserProfileRelationshipRepository relationshipRepository,
            MessageService messageService,
            ObjectProvider<TalentService> talentServiceProvider,
            ObjectProvider<SimpMessagingTemplate> messagingTemplateProvider,
            PostRepository postRepository,
            SettingsService settingsService) {
        this(networkProfileRepository, notificationRepository, profileRepository, userAccountRepository,
                relationshipRepository, messageService, talentServiceProvider, messagingTemplateProvider,
                postRepository, settingsService, null);
    }

    @Autowired
    public ConnectionService(NetworkProfileRepository networkProfileRepository,
            NotificationRepository notificationRepository,
            ProfileRepository profileRepository,
            UserAccountRepository userAccountRepository,
            UserProfileRelationshipRepository relationshipRepository,
            MessageService messageService,
            ObjectProvider<TalentService> talentServiceProvider,
            ObjectProvider<SimpMessagingTemplate> messagingTemplateProvider,
            PostRepository postRepository,
            SettingsService settingsService,
            ObjectProvider<ConnectionGroupRepository> connectionGroupRepositoryProvider) {
        this.networkProfileRepository = networkProfileRepository;
        this.notificationRepository = notificationRepository;
        this.profileRepository = profileRepository;
        this.userAccountRepository = userAccountRepository;
        this.relationshipRepository = relationshipRepository;
        this.messageService = messageService;
        this.talentServiceProvider = talentServiceProvider;
        this.messagingTemplateProvider = messagingTemplateProvider;
        this.postRepository = postRepository;
        this.settingsService = settingsService;
        this.connectionGroupRepositoryProvider = connectionGroupRepositoryProvider;
    }

    private void broadcastConnectionEvent(String action, String senderId, String receiverId, boolean isConnected, boolean isPending) {
        Runnable publishEvent = () -> {
            try {
                SimpMessagingTemplate template = messagingTemplateProvider != null ? messagingTemplateProvider.getIfAvailable() : null;
                if (template != null) {
                    Map<String, Object> payload = new HashMap<>();
                    payload.put("type", "CONNECTION_UPDATED");
                    payload.put("action", action);
                    payload.put("senderId", senderId);
                    payload.put("receiverId", receiverId);
                    payload.put("connected", isConnected);
                    payload.put("isConnected", isConnected);
                    payload.put("pending", isPending);
                    payload.put("isPending", isPending);
                    payload.put("timestamp", java.time.LocalDateTime.now().toString());

                    if (senderId != null && !senderId.isBlank()) {
                        payload.put("senderProfile", getProfileDto(senderId, isConnected, false));
                    }
                    if (receiverId != null && !receiverId.isBlank()) {
                        payload.put("receiverProfile", getProfileDto(receiverId, isConnected, false));
                    }

                    template.convertAndSend("/topic/connections", payload);
                    if (senderId != null && !senderId.isBlank()) {
                        Set<String> allSenderIds = resolveAllUserIdentifiers(senderId);
                        for (String sId : allSenderIds) {
                            template.convertAndSend("/topic/user." + sId.trim().toLowerCase(Locale.ROOT) + ".connections", payload);
                        }
                    }
                    if (receiverId != null && !receiverId.isBlank()) {
                        Set<String> allReceiverIds = resolveAllUserIdentifiers(receiverId);
                        for (String rId : allReceiverIds) {
                            template.convertAndSend("/topic/user." + rId.trim().toLowerCase(Locale.ROOT) + ".connections", payload);
                        }
                    }
                }
            } catch (Exception ignored) {
            }
        };

        if (TransactionSynchronizationManager.isActualTransactionActive()
                && TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    publishEvent.run();
                }
            });
        } else {
            publishEvent.run();
        }
    }

    public Set<String> resolveAllUserIdentifiers(String identifier) {
        Set<String> ids = new LinkedHashSet<>();
        if (identifier == null || identifier.isBlank()) {
            return ids;
        }
        String rawClean = identifier.trim();
        ids.add(rawClean);
        ids.add(rawClean.toLowerCase(Locale.ROOT));
        ids.add(rawClean.toUpperCase(Locale.ROOT));
        String decodedClean = rawClean;
        if (rawClean.contains("%")) {
            try {
                String decoded = java.net.URLDecoder.decode(rawClean, java.nio.charset.StandardCharsets.UTF_8).trim();
                if (!decoded.isEmpty() && !decoded.equals(rawClean)) {
                    decodedClean = decoded;
                    ids.add(decodedClean);
                    ids.add(decodedClean.toLowerCase(Locale.ROOT));
                    ids.add(decodedClean.toUpperCase(Locale.ROOT));
                }
            } catch (Exception ignored) {
            }
        }
        final String clean = decodedClean;
        try {
            String lowerClean = clean.toLowerCase(Locale.ROOT);
            String upperClean = clean.toUpperCase(Locale.ROOT);
            Optional<UserAccountEntity> account = userAccountRepository.findByEmail(clean)
                    .or(() -> userAccountRepository.findByEmail(lowerClean))
                    .or(() -> userAccountRepository.findByPublicUserId(clean))
                    .or(() -> userAccountRepository.findByPublicUserId(upperClean))
                    .or(() -> userAccountRepository.findByPublicUserId(lowerClean));
            if (account.isEmpty()) {
                try {
                    account = userAccountRepository.findById(Long.parseLong(clean));
                } catch (NumberFormatException ignored) {}
            }
            account.ifPresent(acc -> addAccountIdentifiers(ids, acc));

            List<ProfileEntity> matchedProfiles = new ArrayList<>();
            List<ProfileEntity> byEmail = profileRepository.findAllByEmail(clean);
            if (byEmail != null) matchedProfiles.addAll(byEmail);
            List<ProfileEntity> byUserId = profileRepository.findAllByUserId(clean);
            if (byUserId != null) matchedProfiles.addAll(byUserId);
            if (matchedProfiles.isEmpty()) {
                profileRepository.findByEmail(clean).ifPresent(matchedProfiles::add);
                profileRepository.findByEmail(lowerClean).ifPresent(matchedProfiles::add);
                profileRepository.findByUserId(clean).ifPresent(matchedProfiles::add);
                profileRepository.findByUserId(upperClean).ifPresent(matchedProfiles::add);
            }
            if (matchedProfiles.isEmpty() && account.isEmpty()) {
                try {
                    profileRepository.findById(Long.parseLong(clean)).ifPresent(matchedProfiles::add);
                } catch (NumberFormatException ignored) {}
            }
            if (matchedProfiles.isEmpty() && account.isPresent()) {
                UserAccountEntity acc = account.get();
                if (acc.getEmail() != null) {
                    List<ProfileEntity> accProfiles = profileRepository.findAllByEmail(acc.getEmail());
                    if (accProfiles != null) matchedProfiles.addAll(accProfiles);
                    if (matchedProfiles.isEmpty()) {
                        profileRepository.findByEmail(acc.getEmail()).ifPresent(matchedProfiles::add);
                    }
                }
                if (acc.getPublicUserId() != null) {
                    List<ProfileEntity> accProfiles = profileRepository.findAllByUserId(acc.getPublicUserId());
                    if (accProfiles != null) matchedProfiles.addAll(accProfiles);
                    if (matchedProfiles.isEmpty()) {
                        profileRepository.findByUserId(acc.getPublicUserId()).ifPresent(matchedProfiles::add);
                    }
                }
            }
            for (ProfileEntity p : matchedProfiles) {
                if (p == null) continue;
                addProfileIdentifiers(ids, p);
                if (account.isEmpty()) {
                    account = userAccountRepository.findByEmail(p.getEmail())
                            .or(() -> userAccountRepository.findByPublicUserId(p.getUserId()));
                    account.ifPresent(acc -> addAccountIdentifiers(ids, acc));
                }
            }
            if (account.isPresent()) {
                UserAccountEntity acc = account.get();
                if (acc.getEmail() != null) {
                    List<ProfileEntity> extra = profileRepository.findAllByEmail(acc.getEmail());
                    if (extra != null) extra.forEach(p -> addProfileIdentifiers(ids, p));
                }
                if (acc.getPublicUserId() != null) {
                    List<ProfileEntity> extra = profileRepository.findAllByUserId(acc.getPublicUserId());
                    if (extra != null) extra.forEach(p -> addProfileIdentifiers(ids, p));
                }
            }
        } catch (Exception ignored) {
        }
        return ids;
    }

    private void addAccountIdentifiers(Set<String> ids, UserAccountEntity acc) {
        if (acc == null) return;
        if (acc.getPublicUserId() != null && !acc.getPublicUserId().isBlank()) {
            ids.add(acc.getPublicUserId().trim());
            ids.add(acc.getPublicUserId().trim().toLowerCase(Locale.ROOT));
        }
        if (acc.getEmail() != null && !acc.getEmail().isBlank()) {
            ids.add(acc.getEmail().trim());
            ids.add(acc.getEmail().trim().toLowerCase(Locale.ROOT));
        }
        if (acc.getId() != null) {
            ids.add(String.valueOf(acc.getId()));
        }
    }

    private void addProfileIdentifiers(Set<String> ids, ProfileEntity p) {
        if (p == null) return;
        boolean hasUserId = p.getUserId() != null && !p.getUserId().isBlank();
        boolean hasEmail = p.getEmail() != null && !p.getEmail().isBlank();
        if (hasUserId) {
            ids.add(p.getUserId().trim());
            ids.add(p.getUserId().trim().toLowerCase(Locale.ROOT));
        }
        if (hasEmail) {
            ids.add(p.getEmail().trim());
            ids.add(p.getEmail().trim().toLowerCase(Locale.ROOT));
        }
        if (!hasUserId && !hasEmail && p.getId() != null) {
            ids.add(String.valueOf(p.getId()));
        }
    }

    private Set<String> resolveAllUserIdentifiersCached(String identifier, Map<String, Set<String>> cache) {
        if (identifier == null || identifier.isBlank()) {
            return Set.of();
        }
        String cacheKey = identifier.trim().toLowerCase(Locale.ROOT);
        return cache.computeIfAbsent(cacheKey, ignored -> resolveAllUserIdentifiers(identifier));
    }

    private boolean isOwnerFollowingTarget(
            Set<String> ownerIds,
            Set<String> targetIds,
            List<UserProfileRelationshipEntity> allRels) {
        if (ownerIds == null || targetIds == null || allRels == null) {
            return false;
        }
        Set<String> lowerOwner = ownerIds.stream()
                .filter(Objects::nonNull)
                .map(s -> s.trim().toLowerCase(Locale.ROOT))
                .collect(Collectors.toSet());
        Set<String> lowerTarget = targetIds.stream()
                .filter(Objects::nonNull)
                .map(s -> s.trim().toLowerCase(Locale.ROOT))
                .collect(Collectors.toSet());
        for (UserProfileRelationshipEntity rel : allRels) {
            if (rel == null || !rel.isFollowing()) continue;
            String owner = rel.getOwnerUserId() != null ? rel.getOwnerUserId().trim().toLowerCase(Locale.ROOT) : "";
            String target = rel.getTargetProfileId() != null ? rel.getTargetProfileId().trim().toLowerCase(Locale.ROOT) : "";
            if (lowerOwner.contains(owner) && lowerTarget.contains(target)) {
                return true;
            }
        }
        return false;
    }

    private UserProfileRelationshipEntity findRelationshipBetween(Set<String> user1Ids, Set<String> user2Ids, List<UserProfileRelationshipEntity> allRels) {
        Set<String> lower1 = user1Ids.stream().map(s -> s.toLowerCase(Locale.ROOT)).collect(Collectors.toSet());
        Set<String> lower2 = user2Ids.stream().map(s -> s.toLowerCase(Locale.ROOT)).collect(Collectors.toSet());
        for (UserProfileRelationshipEntity rel : allRels) {
            if (rel == null) continue;
            String owner = rel.getOwnerUserId() != null ? rel.getOwnerUserId().trim().toLowerCase(Locale.ROOT) : "";
            String target = rel.getTargetProfileId() != null ? rel.getTargetProfileId().trim().toLowerCase(Locale.ROOT) : "";
            if ((lower1.contains(owner) && lower2.contains(target)) || (lower2.contains(owner) && lower1.contains(target))) {
                return rel;
            }
        }
        return null;
    }

    private void updateAllRelationshipsBetween(Set<String> user1Ids, Set<String> user2Ids, Boolean connected, String status, String senderUserId, List<UserProfileRelationshipEntity> allRels) {
        updateAllRelationshipsBetween(user1Ids, user2Ids, connected, status, senderUserId, allRels, null);
    }

    private void updateAllRelationshipsBetween(Set<String> user1Ids, Set<String> user2Ids, Boolean connected, String status, String senderUserId, List<UserProfileRelationshipEntity> allRels, String connectionNote) {
        Set<String> lower1 = user1Ids.stream().map(s -> s.toLowerCase(Locale.ROOT)).collect(Collectors.toSet());
        Set<String> lower2 = user2Ids.stream().map(s -> s.toLowerCase(Locale.ROOT)).collect(Collectors.toSet());
        String canonicalUser1Id = user1Ids.iterator().next();
        String canonicalUser2Id = user2Ids.iterator().next();
        boolean foundAny = false;
        java.time.LocalDateTime now = java.time.LocalDateTime.now();
        for (UserProfileRelationshipEntity rel : allRels) {
            if (rel == null) continue;
            String owner = rel.getOwnerUserId() != null ? rel.getOwnerUserId().trim().toLowerCase(Locale.ROOT) : "";
            String target = rel.getTargetProfileId() != null ? rel.getTargetProfileId().trim().toLowerCase(Locale.ROOT) : "";
            boolean user1IsOwner = lower1.contains(owner) && lower2.contains(target);
            boolean user2IsOwner = lower2.contains(owner) && lower1.contains(target);
            if (user1IsOwner || user2IsOwner) {
                rel.setOwnerUserId(user1IsOwner ? canonicalUser1Id : canonicalUser2Id);
                rel.setTargetProfileId(user1IsOwner ? canonicalUser2Id : canonicalUser1Id);
                if (connected != null) rel.setConnected(connected);
                rel.setStatus(status);
                rel.setSenderUserId(senderUserId);
                if (connectionNote != null) rel.setConnectionNote(connectionNote);
                rel.setUpdatedAt(now);
                relationshipRepository.save(rel);
                foundAny = true;
            }
        }
        if (!foundAny && !user1Ids.isEmpty() && !user2Ids.isEmpty()) {
            String p1 = user1Ids.iterator().next();
            String p2 = user2Ids.iterator().next();
            UserProfileRelationshipEntity r1 = new UserProfileRelationshipEntity();
            r1.setOwnerUserId(p1);
            r1.setTargetProfileId(p2);
            r1.setConnected(connected != null ? connected : false);
            r1.setStatus(status);
            r1.setSenderUserId(senderUserId);
            if (connectionNote != null) r1.setConnectionNote(connectionNote);
            r1.setCreatedAt(now);
            r1.setUpdatedAt(now);
            relationshipRepository.save(r1);

            UserProfileRelationshipEntity r2 = new UserProfileRelationshipEntity();
            r2.setOwnerUserId(p2);
            r2.setTargetProfileId(p1);
            r2.setConnected(connected != null ? connected : false);
            r2.setStatus(status);
            r2.setSenderUserId(senderUserId);
            if (connectionNote != null) r2.setConnectionNote(connectionNote);
            r2.setCreatedAt(now);
            r2.setUpdatedAt(now);
            relationshipRepository.save(r2);
        }
    }

    public List<Map<String, Object>> getSuggestions(String userEmail) {
        if (settingsService != null && !settingsService.isConnectingWithOthersEnabled(userEmail)) {
            return Collections.emptyList();
        }
        Set<String> ownerIds = getOwnerUserIdentifiers(userEmail);
        Set<String> lowerOwnerIds = ownerIds.stream().map(s -> s.toLowerCase(Locale.ROOT)).collect(Collectors.toSet());
        List<UserProfileRelationshipEntity> allRels = relationshipRepository.findAll();

        Map<String, Map<String, Object>> profiles = new LinkedHashMap<>();
        for (NetworkProfileEntity profile : networkProfileRepository.findAll()) {
            if (profile.getId() != null && lowerOwnerIds.contains(profile.getId().toLowerCase(Locale.ROOT))) {
                continue;
            }
            String profileId = profile.getId();
            if (settingsService != null && (!settingsService.isConnectingWithOthersEnabled(profileId) || !settingsService.isPublicProfileEnabled(profileId))) {
                continue;
            }
            Map<String, Object> dto = profile.toDto();
            Set<String> targetIds = resolveAllUserIdentifiers(profileId);
            UserProfileRelationshipEntity relationship = findRelationshipBetween(ownerIds, targetIds, allRels);
            boolean isConnected = relationship != null && (relationship.isConnected() || "ACCEPTED".equalsIgnoreCase(relationship.getStatus()));
            boolean isFollowing = isOwnerFollowingTarget(ownerIds, targetIds, allRels);
            boolean isPending = relationship != null && !isConnected && "PENDING".equalsIgnoreCase(relationship.getStatus());
            String sender = relationship != null && relationship.getSenderUserId() != null
                    ? relationship.getSenderUserId().toLowerCase(Locale.ROOT)
                    : "";
            boolean isOutgoingPending = isPending && lowerOwnerIds.contains(sender);
            boolean isIncomingPending = isPending && !isOutgoingPending;

            dto.put("isConnected", isConnected);
            dto.put("connected", isConnected);
            dto.put("isFollowing", isFollowing);
            dto.put("following", isFollowing);
            dto.put("isPending", isPending);
            dto.put("isOutgoingPending", isOutgoingPending);
            dto.put("isIncomingPending", isIncomingPending);
            dto.put("connectionStatus", isConnected ? "CONNECTED"
                    : (isPending ? (isOutgoingPending ? "PENDING_OUTGOING" : "PENDING_INCOMING") : "NONE"));
            boolean isActivity = settingsService == null || settingsService.isActivityStatusEnabled(profileId);
            dto.put("activityStatus", isActivity);
            dto.put("activeStatus", isActivity);
            dto.put("status", isActivity ? "active" : "offline");
            profiles.put(profileId, dto);
        }

        for (UserProfileRelationshipEntity relationship : allRels) {
            String targetId = relationship.getTargetProfileId();
            String owner = relationship.getOwnerUserId();
            String candidateId = null;
            if (targetId != null && !lowerOwnerIds.contains(targetId.toLowerCase(Locale.ROOT)) && !isInvalidTarget(targetId)) {
                candidateId = targetId;
            } else if (owner != null && !lowerOwnerIds.contains(owner.toLowerCase(Locale.ROOT)) && !isInvalidTarget(owner)) {
                candidateId = owner;
            }
            if (candidateId != null) {
                if (settingsService != null && (!settingsService.isConnectingWithOthersEnabled(candidateId) || !settingsService.isPublicProfileEnabled(candidateId))) {
                    continue;
                }
                final String finalCandidateId = candidateId;
                profiles.computeIfAbsent(
                        finalCandidateId,
                        profileId -> {
                            Set<String> targetIds = resolveAllUserIdentifiers(finalCandidateId);
                            UserProfileRelationshipEntity rel = findRelationshipBetween(ownerIds, targetIds, allRels);
                            boolean isConn = rel != null && (rel.isConnected() || "ACCEPTED".equalsIgnoreCase(rel.getStatus()));
                            boolean isFollow = isOwnerFollowingTarget(ownerIds, targetIds, allRels);
                            Map<String, Object> dto = getProfileDto(finalCandidateId, isConn, isFollow);
                            boolean isPend = rel != null && !isConn && "PENDING".equalsIgnoreCase(rel.getStatus());
                            String sender = rel != null && rel.getSenderUserId() != null
                                    ? rel.getSenderUserId().toLowerCase(Locale.ROOT)
                                    : "";
                            boolean isOutPending = isPend && lowerOwnerIds.contains(sender);
                            boolean isInPending = isPend && !isOutPending;
                            dto.put("isConnected", isConn);
                            dto.put("connected", isConn);
                            dto.put("isFollowing", isFollow);
                            dto.put("following", isFollow);
                            dto.put("isPending", isPend);
                            dto.put("isOutgoingPending", isOutPending);
                            dto.put("isIncomingPending", isInPending);
                            dto.put("connectionStatus", isConn ? "CONNECTED"
                                    : (isPend ? (isOutPending ? "PENDING_OUTGOING" : "PENDING_INCOMING") : "NONE"));
                            return dto;
                        });
            }
        }

        for (ProfileEntity p : profileRepository.findAll()) {
            if (p == null) continue;
            String candidateId = p.getUserId();
            if (candidateId == null || candidateId.isBlank() || isInvalidTarget(candidateId)
                    || lowerOwnerIds.contains(candidateId.toLowerCase(Locale.ROOT))) {
                continue;
            }
            if (settingsService != null && (!settingsService.isConnectingWithOthersEnabled(candidateId)
                    || !settingsService.isPublicProfileEnabled(candidateId)
                    || (p.getEmail() != null && !settingsService.isPublicProfileEnabled(p.getEmail())))) {
                continue;
            }
            final String finalCandidateId = candidateId;
            profiles.computeIfAbsent(
                    finalCandidateId,
                    profileId -> {
                        Set<String> targetIds = resolveAllUserIdentifiers(finalCandidateId);
                        UserProfileRelationshipEntity rel = findRelationshipBetween(ownerIds, targetIds, allRels);
                        boolean isConn = rel != null && (rel.isConnected() || "ACCEPTED".equalsIgnoreCase(rel.getStatus()));
                        boolean isFollow = isOwnerFollowingTarget(ownerIds, targetIds, allRels);
                        Map<String, Object> dto = getProfileDto(finalCandidateId, isConn, isFollow);
                        boolean isPend = rel != null && !isConn && "PENDING".equalsIgnoreCase(rel.getStatus());
                        String sender = rel != null && rel.getSenderUserId() != null
                                ? rel.getSenderUserId().toLowerCase(Locale.ROOT)
                                : "";
                        boolean isOutPending = isPend && lowerOwnerIds.contains(sender);
                        boolean isInPending = isPend && !isOutPending;
                        dto.put("isConnected", isConn);
                        dto.put("connected", isConn);
                        dto.put("isFollowing", isFollow);
                        dto.put("following", isFollow);
                        dto.put("isPending", isPend);
                        dto.put("isOutgoingPending", isOutPending);
                        dto.put("isIncomingPending", isInPending);
                        dto.put("connectionStatus", isConn ? "CONNECTED"
                                : (isPend ? (isOutPending ? "PENDING_OUTGOING" : "PENDING_INCOMING") : "NONE"));
                        return dto;
                    });
        }

        for (UserAccountEntity acc : userAccountRepository.findAll()) {
            if (acc == null || "ADMIN".equalsIgnoreCase(acc.getRole())) continue;
            String candidateId = acc.getPublicUserId() != null && !acc.getPublicUserId().isBlank()
                    ? acc.getPublicUserId() : String.valueOf(acc.getId());
            if (candidateId == null || candidateId.isBlank() || isInvalidTarget(candidateId)
                    || lowerOwnerIds.contains(candidateId.toLowerCase(Locale.ROOT))) {
                continue;
            }
            if (settingsService != null && (!settingsService.isConnectingWithOthersEnabled(candidateId)
                    || !settingsService.isPublicProfileEnabled(candidateId)
                    || (acc.getEmail() != null && !settingsService.isPublicProfileEnabled(acc.getEmail())))) {
                continue;
            }
            final String finalCandidateId = candidateId;
            profiles.computeIfAbsent(
                    finalCandidateId,
                    profileId -> {
                        Set<String> targetIds = resolveAllUserIdentifiers(finalCandidateId);
                        UserProfileRelationshipEntity rel = findRelationshipBetween(ownerIds, targetIds, allRels);
                        boolean isConn = rel != null && (rel.isConnected() || "ACCEPTED".equalsIgnoreCase(rel.getStatus()));
                        boolean isFollow = isOwnerFollowingTarget(ownerIds, targetIds, allRels);
                        Map<String, Object> dto = getProfileDto(finalCandidateId, isConn, isFollow);
                        boolean isPend = rel != null && !isConn && "PENDING".equalsIgnoreCase(rel.getStatus());
                        String sender = rel != null && rel.getSenderUserId() != null
                                ? rel.getSenderUserId().toLowerCase(Locale.ROOT)
                                : "";
                        boolean isOutPending = isPend && lowerOwnerIds.contains(sender);
                        boolean isInPending = isPend && !isOutPending;
                        dto.put("isConnected", isConn);
                        dto.put("connected", isConn);
                        dto.put("isFollowing", isFollow);
                        dto.put("following", isFollow);
                        dto.put("isPending", isPend);
                        dto.put("isOutgoingPending", isOutPending);
                        dto.put("isIncomingPending", isInPending);
                        dto.put("connectionStatus", isConn ? "CONNECTED"
                                : (isPend ? (isOutPending ? "PENDING_OUTGOING" : "PENDING_INCOMING") : "NONE"));
                        return dto;
                    });
        }
        return new ArrayList<>(profiles.values());
    }

    public List<Map<String, Object>> getInvitations(String userEmail) {
        if (settingsService != null && !settingsService.isConnectingWithOthersEnabled(userEmail)) {
            return Collections.emptyList();
        }
        Set<String> ownerIds = getOwnerUserIdentifiers(userEmail);
        Set<String> lowerOwnerIds = ownerIds.stream().map(s -> s.toLowerCase(Locale.ROOT)).collect(Collectors.toSet());

        List<UserProfileRelationshipEntity> allRels = relationshipRepository.findAll();
        Map<String, Map<String, Object>> invitationMap = new LinkedHashMap<>();

        for (UserProfileRelationshipEntity rel : allRels) {
            if (rel == null || rel.isConnected() || !"PENDING".equalsIgnoreCase(rel.getStatus())) {
                continue;
            }
            String owner = rel.getOwnerUserId() != null ? rel.getOwnerUserId().trim().toLowerCase(Locale.ROOT) : "";
            String target = rel.getTargetProfileId() != null ? rel.getTargetProfileId().trim().toLowerCase(Locale.ROOT) : "";
            String sender = rel.getSenderUserId() != null ? rel.getSenderUserId().trim().toLowerCase(Locale.ROOT) : "";

            // Check if current user is the recipient of this invitation
            boolean isRecipient = (lowerOwnerIds.contains(owner) && !lowerOwnerIds.contains(sender))
                    || (lowerOwnerIds.contains(target) && !lowerOwnerIds.contains(sender));

            if (!isRecipient) {
                continue;
            }

            // The sender profile ID is the one that is NOT the current user
            String senderProfileId = !lowerOwnerIds.contains(sender) && !sender.isBlank()
                    ? rel.getSenderUserId().trim()
                    : (lowerOwnerIds.contains(owner) ? rel.getTargetProfileId().trim() : rel.getOwnerUserId().trim());

            if (isInvalidTarget(senderProfileId) || lowerOwnerIds.contains(senderProfileId.toLowerCase(Locale.ROOT))) {
                continue;
            }

            if (settingsService != null && !settingsService.isConnectingWithOthersEnabled(senderProfileId)) {
                continue;
            }

            String key = senderProfileId.toLowerCase(Locale.ROOT);
            if (!invitationMap.containsKey(key)) {
                Map<String, Object> senderDto = getProfileDto(senderProfileId, false, false);
                Map<String, Object> inv = new LinkedHashMap<>();
                inv.put("id", rel.getId());
                inv.put("invitationId", rel.getId());
                inv.put("profileId", senderProfileId);
                inv.put("senderId", senderProfileId);
                inv.put("name", senderDto.get("name"));
                inv.put("role", senderDto.get("role"));
                inv.put("location", senderDto.get("location"));
                inv.put("avatar", senderDto.get("avatar"));
                inv.put("profileImageUrl", senderDto.get("profileImageUrl"));
                inv.put("initials", senderDto.get("initials"));
                inv.put("mutualConnections", "Cinema Industry member");
                inv.put("message", rel.getConnectionNote() == null ? "" : rel.getConnectionNote());
                inv.put("createdAt", rel.getCreatedAt() != null ? rel.getCreatedAt().toString() : "");
                inv.put("profile", senderDto);
                invitationMap.put(key, inv);
            }
        }

        return new ArrayList<>(invitationMap.values());
    }

    public List<Map<String, Object>> getConnectedProfiles(String userEmail) {
        Set<String> ownerIds = getOwnerUserIdentifiers(userEmail);
        Set<String> lowerOwnerIds = ownerIds.stream().map(s -> s.toLowerCase(Locale.ROOT)).collect(Collectors.toSet());

        List<UserProfileRelationshipEntity> allRels = relationshipRepository.findAll();
        Map<String, Map<String, Object>> connectedMap = new LinkedHashMap<>();

        for (UserProfileRelationshipEntity rel : allRels) {
            if (!rel.isConnected() && !"ACCEPTED".equalsIgnoreCase(rel.getStatus()))
                continue;
            String owner = rel.getOwnerUserId() != null ? rel.getOwnerUserId().trim() : "";
            String target = rel.getTargetProfileId() != null ? rel.getTargetProfileId().trim() : "";

            if (lowerOwnerIds.contains(owner.toLowerCase(Locale.ROOT))) {
                if (!lowerOwnerIds.contains(target.toLowerCase(Locale.ROOT)) && !isInvalidTarget(target)) {
                    boolean viewerFollowingTarget = rel.isFollowing()
                            || isOwnerFollowingTarget(ownerIds, resolveAllUserIdentifiers(target), allRels);
                    Map<String, Object> dto = getProfileDto(target, true, viewerFollowingTarget);
                    String canonicalKey = resolveCanonicalUserKey(target, dto);
                    connectedMap.putIfAbsent(canonicalKey, dto);
                }
            } else if (lowerOwnerIds.contains(target.toLowerCase(Locale.ROOT))) {
                if (!lowerOwnerIds.contains(owner.toLowerCase(Locale.ROOT)) && !isInvalidTarget(owner)) {
                    boolean viewerFollowingOwner = isOwnerFollowingTarget(ownerIds, resolveAllUserIdentifiers(owner), allRels);
                    Map<String, Object> dto = getProfileDto(owner, true, viewerFollowingOwner);
                    String canonicalKey = resolveCanonicalUserKey(owner, dto);
                    connectedMap.putIfAbsent(canonicalKey, dto);
                }
            }
        }
        return new ArrayList<>(connectedMap.values());
    }

    public Map<String, Object> getMutualConnectionsCount(String profileId, String userEmail) {
        return Map.of("count", getProfileMutualConnections(profileId, userEmail).size());
    }

    @Transactional(readOnly = true)
    public List<Map<String, Object>> getProfileFollowers(String profileId) {
        Set<String> profileIds = resolveAllUserIdentifiers(requireProfileId(profileId));
        Set<String> lowerProfileIds = profileIds.stream()
                .map(id -> id.toLowerCase(Locale.ROOT))
                .collect(Collectors.toSet());
        Map<String, Map<String, Object>> followers = new LinkedHashMap<>();
        Map<String, Set<String>> resolvedIdsCache = new HashMap<>();

        for (UserProfileRelationshipEntity relationship : relationshipRepository.findAll()) {
            if (relationship == null || !relationship.isFollowing()) continue;
            String owner = relationship.getOwnerUserId() == null
                    ? ""
                    : relationship.getOwnerUserId().trim();
            String rawTarget = relationship.getTargetProfileId() == null
                    ? ""
                    : relationship.getTargetProfileId().trim();
            String target = rawTarget.toLowerCase(Locale.ROOT);
            if (owner.isBlank() || rawTarget.isBlank() || lowerProfileIds.contains(owner.toLowerCase(Locale.ROOT))) {
                continue;
            }
            boolean targetMatches = lowerProfileIds.contains(target)
                    || resolveAllUserIdentifiersCached(rawTarget, resolvedIdsCache).stream()
                            .anyMatch(id -> lowerProfileIds.contains(id.toLowerCase(Locale.ROOT)));
            if (!targetMatches) {
                continue;
            }
            Set<String> ownerResolvedIds = resolveAllUserIdentifiersCached(owner, resolvedIdsCache);
            if (ownerResolvedIds.stream().anyMatch(id -> lowerProfileIds.contains(id.toLowerCase(Locale.ROOT)))) {
                continue;
            }

            Map<String, Object> follower = getProfileDto(owner, false, false);
            String key = resolveCanonicalUserKey(owner, follower);
            follower.put("isFollower", true);
            followers.putIfAbsent(key, follower);
        }
        return new ArrayList<>(followers.values());
    }

    @Transactional(readOnly = true)
    public List<Map<String, Object>> getProfileMutualConnections(String profileId, String userEmail) {
        Set<String> viewerIds = getOwnerUserIdentifiers(userEmail);
        Set<String> targetIds = resolveAllUserIdentifiers(requireProfileId(profileId));
        Map<String, Map<String, Object>> viewerConnections = getConnectedProfilesFor(viewerIds);
        Map<String, Map<String, Object>> targetConnections = getConnectedProfilesFor(targetIds);
        List<Map<String, Object>> mutualConnections = new ArrayList<>();

        viewerConnections.forEach((key, profile) -> {
            if (targetConnections.containsKey(key)) {
                mutualConnections.add(profile);
            }
        });
        return mutualConnections;
    }

    private Map<String, Map<String, Object>> getConnectedProfilesFor(Set<String> ownerIds) {
        Set<String> lowerOwnerIds = ownerIds.stream()
                .map(id -> id.toLowerCase(Locale.ROOT))
                .collect(Collectors.toSet());
        Map<String, Map<String, Object>> connectedProfiles = new LinkedHashMap<>();
        List<UserProfileRelationshipEntity> allRels = relationshipRepository.findAll();

        for (UserProfileRelationshipEntity relationship : allRels) {
            if (relationship == null
                    || (!relationship.isConnected() && !"ACCEPTED".equalsIgnoreCase(relationship.getStatus()))) {
                continue;
            }
            String owner = relationship.getOwnerUserId() == null
                    ? ""
                    : relationship.getOwnerUserId().trim();
            String target = relationship.getTargetProfileId() == null
                    ? ""
                    : relationship.getTargetProfileId().trim();
            String otherProfileId;
            if (lowerOwnerIds.contains(owner.toLowerCase(Locale.ROOT))) {
                otherProfileId = target;
            } else if (lowerOwnerIds.contains(target.toLowerCase(Locale.ROOT))) {
                otherProfileId = owner;
            } else {
                continue;
            }
            String lowerOtherId = otherProfileId.toLowerCase(Locale.ROOT);
            if (otherProfileId.isBlank()
                    || lowerOwnerIds.contains(lowerOtherId)
                    || isInvalidTarget(otherProfileId)) {
                continue;
            }

            boolean isFollowing = isOwnerFollowingTarget(ownerIds, resolveAllUserIdentifiers(otherProfileId), allRels);
            Map<String, Object> profile = getProfileDto(otherProfileId, true, isFollowing);
            connectedProfiles.putIfAbsent(resolveCanonicalUserKey(otherProfileId, profile), profile);
        }
        return connectedProfiles;
    }

    private String resolveCanonicalUserKey(String identifier, Map<String, Object> dto) {
        if (dto != null) {
            Object publicUserId = dto.get("publicUserId");
            if (publicUserId != null && !String.valueOf(publicUserId).isBlank()) {
                return String.valueOf(publicUserId).trim().toLowerCase(Locale.ROOT);
            }
            Object userId = dto.get("userId");
            if (userId != null && !String.valueOf(userId).isBlank()) {
                return String.valueOf(userId).trim().toLowerCase(Locale.ROOT);
            }
            Object email = dto.get("email");
            if (email != null && !String.valueOf(email).isBlank()) {
                return String.valueOf(email).trim().toLowerCase(Locale.ROOT);
            }
            Object id = dto.get("id");
            if (id != null && !String.valueOf(id).isBlank()) {
                return String.valueOf(id).trim().toLowerCase(Locale.ROOT);
            }
        }
        if (identifier != null && !identifier.isBlank()) {
            return identifier.trim().toLowerCase(Locale.ROOT);
        }
        return "";
    }

    @Transactional
    public Map<String, Object> sendConnectionRequest(String profileId, String message, String userEmail) {
        String targetProfileId = requireProfileId(profileId);
        String connectionNote = message == null ? "" : message.trim();
        if (connectionNote.length() > MAX_CONNECTION_NOTE_LENGTH) {
            throw new BadRequestException("Connection notes cannot exceed 500 characters.");
        }
        Set<String> ownerIds = getOwnerUserIdentifiers(userEmail);
        Set<String> lowerOwnerIds = ownerIds.stream().map(s -> s.toLowerCase(Locale.ROOT)).collect(Collectors.toSet());
        Set<String> targetIds = resolveAllUserIdentifiers(targetProfileId);

        if (lowerOwnerIds.contains(targetProfileId.toLowerCase(Locale.ROOT))) {
            throw new BadRequestException("You cannot connect with your own profile");
        }

        if (settingsService != null) {
            if (!settingsService.isConnectingWithOthersEnabled(userEmail)) {
                throw new BadRequestException("You have turned off connecting with others in your settings.");
            }
            if (!settingsService.isConnectingWithOthersEnabled(targetProfileId)) {
                throw new BadRequestException("This user is not accepting connection requests at this time.");
            }
        }

        String primaryOwnerId = getPrimaryOwnerUserId(userEmail);
        List<UserProfileRelationshipEntity> allRels = relationshipRepository.findAll();
        UserProfileRelationshipEntity existingRel = findRelationshipBetween(ownerIds, targetIds, allRels);

        if (existingRel != null && (existingRel.isConnected() || "ACCEPTED".equalsIgnoreCase(existingRel.getStatus()))) {
            Map<String, Object> res = new HashMap<>();
            res.put("id", targetProfileId);
            res.put("profileId", targetProfileId);
            res.put("connected", true);
            res.put("isConnected", true);
            res.put("isPending", false);
            res.put("status", "ACCEPTED");
            res.put("message", "Already connected with " + getProfileName(targetProfileId));
            return res;
        }

        // If target already sent us an invitation, sending connect is accepting it!
        if (existingRel != null && "PENDING".equalsIgnoreCase(existingRel.getStatus())
                && existingRel.getSenderUserId() != null
                && !lowerOwnerIds.contains(existingRel.getSenderUserId().toLowerCase(Locale.ROOT))) {
            return acceptConnection(targetProfileId, userEmail);
        }

        updateAllRelationshipsBetween(ownerIds, targetIds, false, "PENDING", primaryOwnerId, allRels, connectionNote);

        String targetName = getProfileName(targetProfileId);
        String ownerName = getProfileName(primaryOwnerId);

        if (settingsService == null || settingsService.isConnectingWithOthersEnabled(targetProfileId)) {
            notificationRepository.save(new NotificationEntity(
                    targetProfileId,
                    "New Connection Request",
                    ownerName + " sent you an invitation to connect on TrueHunt.",
                    "connection_request"));
        }

        if (settingsService == null || settingsService.isConnectingWithOthersEnabled(primaryOwnerId)) {
            notificationRepository.save(new NotificationEntity(
                    primaryOwnerId,
                    "Invitation Sent",
                    "You sent a connection invitation to " + targetName + ".",
                    "connection_request"));
        }

        broadcastConnectionEvent("REQUEST_SENT", primaryOwnerId, targetProfileId, false, true);

        Map<String, Object> res = new HashMap<>();
        res.put("id", targetProfileId);
        res.put("profileId", targetProfileId);
        res.put("connected", false);
        res.put("isConnected", false);
        res.put("isPending", true);
        res.put("isOutgoingPending", true);
        res.put("status", "PENDING");
        res.put("message", "Connection request sent to " + targetName);
        return res;
    }

    @Transactional
    public Map<String, Object> acceptConnection(String profileId, String userEmail) {
        String requesterProfileId = requireProfileId(profileId);
        Set<String> ownerIds = getOwnerUserIdentifiers(userEmail);
        Set<String> lowerOwnerIds = ownerIds.stream().map(s -> s.toLowerCase(Locale.ROOT)).collect(Collectors.toSet());
        Set<String> requesterIds = resolveAllUserIdentifiers(requesterProfileId);

        if (lowerOwnerIds.contains(requesterProfileId.toLowerCase(Locale.ROOT))) {
            throw new BadRequestException("You cannot connect with your own profile");
        }

        if (settingsService != null) {
            if (!settingsService.isConnectingWithOthersEnabled(userEmail)) {
                throw new BadRequestException("You have turned off connecting with others in your settings.");
            }
            if (!settingsService.isConnectingWithOthersEnabled(requesterProfileId)) {
                throw new BadRequestException("This user is not accepting connection requests at this time.");
            }
        }

        String primaryOwnerId = getPrimaryOwnerUserId(userEmail);
        List<UserProfileRelationshipEntity> allRels = relationshipRepository.findAll();
        UserProfileRelationshipEntity invitation = findRelationshipBetween(ownerIds, requesterIds, allRels);
        String connectionNote = invitation == null || invitation.getConnectionNote() == null
                ? ""
                : invitation.getConnectionNote().trim();
        String invitationSenderId = invitation == null ? requesterProfileId : invitation.getSenderUserId();
        updateAllRelationshipsBetween(ownerIds, requesterIds, true, "ACCEPTED", requesterProfileId, allRels);

        String requesterName = getProfileName(requesterProfileId);
        String ownerName = getProfileName(primaryOwnerId);

        if (!connectionNote.isEmpty()) {
            ChatMessageDto invitationMessage = new ChatMessageDto();
            invitationMessage.setContent(connectionNote);
            invitationMessage.setReceiverId(primaryOwnerId);
            invitationMessage.setReceiverName(ownerName);
            invitationMessage.setDirection("outgoing");
            String senderId = invitationSenderId == null || invitationSenderId.isBlank()
                    ? requesterProfileId
                    : invitationSenderId;
            messageService.processAndSendMessage(invitationMessage, () -> senderId);
        }

        if (settingsService == null || settingsService.isConnectingWithOthersEnabled(requesterProfileId)) {
            notificationRepository.save(new NotificationEntity(
                    requesterProfileId,
                    "Connection Request Accepted",
                    ownerName + " accepted your connection request on TrueHunt.",
                    "connection_accepted"));
        }

        if (settingsService == null || settingsService.isConnectingWithOthersEnabled(primaryOwnerId)) {
            notificationRepository.save(new NotificationEntity(
                    primaryOwnerId,
                    "New Connection Established",
                    "You are now connected with " + requesterName + " on TrueHunt.",
                    "connection"));
        }

        broadcastConnectionEvent("REQUEST_ACCEPTED", requesterProfileId, primaryOwnerId, true, false);

        Map<String, Object> res = new HashMap<>();
        res.put("id", requesterProfileId);
        res.put("profileId", requesterProfileId);
        res.put("connected", true);
        res.put("isConnected", true);
        res.put("isPending", false);
        res.put("status", "ACCEPTED");
        res.put("message", "Connected with " + requesterName);
        return res;
    }

    @Transactional
    public Map<String, Object> rejectConnection(String profileId, String userEmail) {
        String requesterProfileId = requireProfileId(profileId);
        String primaryOwnerId = getPrimaryOwnerUserId(userEmail);
        Set<String> ownerIds = getOwnerUserIdentifiers(userEmail);
        Set<String> requesterIds = resolveAllUserIdentifiers(requesterProfileId);

        List<UserProfileRelationshipEntity> allRels = relationshipRepository.findAll();
        updateAllRelationshipsBetween(ownerIds, requesterIds, false, "REJECTED", null, allRels);

        String ownerName = getProfileName(primaryOwnerId);
        if (settingsService == null || settingsService.isConnectingWithOthersEnabled(requesterProfileId)) {
            notificationRepository.save(new NotificationEntity(
                    requesterProfileId,
                    "Connection Request Rejected",
                    ownerName + " rejected your connection request on TrueHunt.",
                    "connection_rejected"));
        }

        broadcastConnectionEvent("REQUEST_REJECTED", requesterProfileId, primaryOwnerId, false, false);

        Map<String, Object> res = new HashMap<>();
        res.put("id", requesterProfileId);
        res.put("profileId", requesterProfileId);
        res.put("connected", false);
        res.put("isConnected", false);
        res.put("isPending", false);
        res.put("status", "REJECTED");
        res.put("message", "Invitation ignored");
        return res;
    }

    @Transactional
    public Map<String, Object> cancelConnectionRequest(String profileId, String userEmail) {
        String targetProfileId = requireProfileId(profileId);
        String primaryOwnerId = getPrimaryOwnerUserId(userEmail);
        Set<String> ownerIds = getOwnerUserIdentifiers(userEmail);
        Set<String> targetIds = resolveAllUserIdentifiers(targetProfileId);

        List<UserProfileRelationshipEntity> allRels = relationshipRepository.findAll();
        Set<String> lowerOwnerIds = ownerIds.stream()
                .map(id -> id.toLowerCase(Locale.ROOT))
                .collect(Collectors.toSet());
        Set<String> lowerTargetIds = targetIds.stream()
                .map(id -> id.toLowerCase(Locale.ROOT))
                .collect(Collectors.toSet());
        List<UserProfileRelationshipEntity> relationshipsBetween = allRels.stream()
                .filter(Objects::nonNull)
                .filter(relationship -> {
                    String owner = relationship.getOwnerUserId() == null
                            ? ""
                            : relationship.getOwnerUserId().trim().toLowerCase(Locale.ROOT);
                    String target = relationship.getTargetProfileId() == null
                            ? ""
                            : relationship.getTargetProfileId().trim().toLowerCase(Locale.ROOT);
                    return (lowerOwnerIds.contains(owner) && lowerTargetIds.contains(target))
                            || (lowerTargetIds.contains(owner) && lowerOwnerIds.contains(target));
                })
                .toList();
        boolean hasConnectedRelationship = relationshipsBetween.stream().anyMatch(relationship ->
                relationship.isConnected() || "ACCEPTED".equalsIgnoreCase(relationship.getStatus()));
        boolean hasOutgoingPendingRequest = relationshipsBetween.stream().anyMatch(relationship ->
                !relationship.isConnected()
                        && "PENDING".equalsIgnoreCase(relationship.getStatus())
                        && relationship.getSenderUserId() != null
                        && lowerOwnerIds.contains(relationship.getSenderUserId().trim().toLowerCase(Locale.ROOT)));
        boolean hasIncomingPendingRequest = relationshipsBetween.stream().anyMatch(relationship ->
                !relationship.isConnected()
                        && "PENDING".equalsIgnoreCase(relationship.getStatus())
                        && (relationship.getSenderUserId() == null
                        || !lowerOwnerIds.contains(relationship.getSenderUserId().trim().toLowerCase(Locale.ROOT))));
        if (hasConnectedRelationship || hasIncomingPendingRequest || !hasOutgoingPendingRequest) {
            throw new BadRequestException("Only a pending connection request you sent can be withdrawn.");
        }

        updateAllRelationshipsBetween(ownerIds, targetIds, false, null, null, allRels);

        String targetName = getProfileName(targetProfileId);
        String ownerName = getProfileName(primaryOwnerId);
        deleteLatestConnectionRequestNotification(
                targetIds,
                "New Connection Request",
                ownerName + " sent you an invitation to connect on TrueHunt.");
        deleteLatestConnectionRequestNotification(
                ownerIds,
                "Invitation Sent",
                "You sent a connection invitation to " + targetName + ".");

        broadcastConnectionEvent("REQUEST_CANCELLED", primaryOwnerId, targetProfileId, false, false);

        Map<String, Object> res = new HashMap<>();
        res.put("id", targetProfileId);
        res.put("profileId", targetProfileId);
        res.put("connected", false);
        res.put("isConnected", false);
        res.put("isPending", false);
        res.put("isOutgoingPending", false);
        res.put("status", null);
        res.put("message", "Connection request withdrawn");
        return res;
    }

    private void deleteLatestConnectionRequestNotification(Set<String> recipientIds, String title, String message) {
        if (recipientIds.isEmpty()) return;

        notificationRepository
                .findAllByRecipientIdInAndTypeOrderByCreatedAtDesc(new ArrayList<>(recipientIds), "connection_request")
                .stream()
                .filter(notification -> title.equals(notification.getTitle())
                        && message.equals(notification.getMessage()))
                .findFirst()
                .ifPresent(notificationRepository::delete);
    }

    @Transactional
    public Map<String, Object> toggleConnection(String profileId, String userEmail) {
        String targetProfileId = requireProfileId(profileId);
        Set<String> ownerIds = getOwnerUserIdentifiers(userEmail);
        Set<String> lowerOwnerIds = ownerIds.stream().map(s -> s.toLowerCase(Locale.ROOT)).collect(Collectors.toSet());
        Set<String> targetIds = resolveAllUserIdentifiers(targetProfileId);

        if (lowerOwnerIds.contains(targetProfileId.toLowerCase(Locale.ROOT))) {
            throw new BadRequestException("You cannot connect with your own profile");
        }

        String primaryOwnerId = getPrimaryOwnerUserId(userEmail);
        List<UserProfileRelationshipEntity> allRels = relationshipRepository.findAll();
        UserProfileRelationshipEntity relationship = findRelationshipBetween(ownerIds, targetIds, allRels);

        // 1. If currently connected -> disconnect
        if (relationship != null && (relationship.isConnected() || "ACCEPTED".equalsIgnoreCase(relationship.getStatus()))) {
            updateAllRelationshipsBetween(ownerIds, targetIds, false, null, null, allRels);
            broadcastConnectionEvent("DISCONNECTED", primaryOwnerId, targetProfileId, false, false);

            String targetName = getProfileName(targetProfileId);
            Map<String, Object> res = new HashMap<>();
            res.put("id", targetProfileId);
            res.put("profileId", targetProfileId);
            res.put("connected", false);
            res.put("isConnected", false);
            res.put("isPending", false);
            res.put("status", null);
            res.put("message", "Disconnected from " + targetName);
            return res;
        }

        // 2. If currently pending:
        if (relationship != null && "PENDING".equalsIgnoreCase(relationship.getStatus())) {
            String sender = relationship.getSenderUserId() != null
                    ? relationship.getSenderUserId().toLowerCase(Locale.ROOT)
                    : "";
            if (lowerOwnerIds.contains(sender)) {
                // Sent by current user -> cancel request
                return cancelConnectionRequest(targetProfileId, userEmail);
            } else {
                // Sent by other user -> accept invitation
                return acceptConnection(targetProfileId, userEmail);
            }
        }

        // 3. Otherwise, send connection request!
        return sendConnectionRequest(targetProfileId, null, userEmail);
    }

    @Transactional
    public Map<String, Object> toggleFollow(String profileId, String userEmail) {
        String targetProfileId = requireProfileId(profileId);
        Set<String> ownerIds = getOwnerUserIdentifiers(userEmail);
        Set<String> lowerOwnerIds = ownerIds.stream().map(s -> s.toLowerCase(Locale.ROOT)).collect(Collectors.toSet());
        Set<String> targetIds = resolveAllUserIdentifiers(targetProfileId);
        Set<String> lowerTargetIds = targetIds.stream().map(s -> s.toLowerCase(Locale.ROOT)).collect(Collectors.toSet());

        if (lowerOwnerIds.contains(targetProfileId.toLowerCase(Locale.ROOT))
                || lowerTargetIds.stream().anyMatch(lowerOwnerIds::contains)) {
            throw new BadRequestException("You cannot follow your own profile");
        }

        String primaryOwnerId = getPrimaryOwnerUserId(userEmail);
        List<UserProfileRelationshipEntity> matchingDirectional = new ArrayList<>();
        for (UserProfileRelationshipEntity rel : relationshipRepository.findAll()) {
            if (rel == null) continue;
            String owner = rel.getOwnerUserId() != null ? rel.getOwnerUserId().trim().toLowerCase(Locale.ROOT) : "";
            String target = rel.getTargetProfileId() != null ? rel.getTargetProfileId().trim().toLowerCase(Locale.ROOT) : "";
            if (lowerOwnerIds.contains(owner) && lowerTargetIds.contains(target)) {
                matchingDirectional.add(rel);
            }
        }

        boolean newStatus;
        if (!matchingDirectional.isEmpty()) {
            boolean currentlyFollowing = matchingDirectional.stream().anyMatch(UserProfileRelationshipEntity::isFollowing);
            newStatus = !currentlyFollowing;
            for (UserProfileRelationshipEntity rel : matchingDirectional) {
                rel.setFollowing(newStatus);
                relationshipRepository.save(rel);
            }
        } else {
            UserProfileRelationshipEntity relationship = getOrCreateRelationship(primaryOwnerId, targetProfileId);
            newStatus = !relationship.isFollowing();
            relationship.setFollowing(newStatus);
            relationshipRepository.save(relationship);
        }

        Map<String, Object> res = new HashMap<>();
        res.put("id", targetProfileId);
        res.put("profileId", targetProfileId);
        res.put("following", newStatus);
        res.put("isFollowing", newStatus);
        res.put("message", newStatus
                ? "Following " + getProfileName(targetProfileId)
                : "Unfollowed " + getProfileName(targetProfileId));
        return res;
    }

    private boolean isInvalidTarget(String target) {
        if (target == null || target.isBlank())
            return true;
        String lower = target.toLowerCase(Locale.ROOT);
        return lower.endsWith(".jpg") || lower.endsWith(".png") || lower.endsWith(".jpeg")
                || lower.endsWith(".webp") || lower.contains("uploads/");
    }

    private String requireProfileId(String profileId) {
        if (profileId == null || profileId.isBlank() || isInvalidTarget(profileId)) {
            throw new BadRequestException("A valid profileId is required");
        }
        return profileId.trim();
    }

    private Set<String> getOwnerUserIdentifiers(String userEmail) {
        Set<String> ids = new LinkedHashSet<>();
        if (userEmail != null && !userEmail.isBlank()) {
            ids.addAll(resolveAllUserIdentifiers(userEmail));
        }
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth != null && auth.isAuthenticated() && !"anonymousUser".equals(auth.getPrincipal())) {
            ids.addAll(resolveAllUserIdentifiers(auth.getName()));
        }
        String primaryId = getPrimaryOwnerUserId(userEmail);
        if (primaryId != null && !primaryId.isBlank()) {
            ids.addAll(resolveAllUserIdentifiers(primaryId));
        }
        if (ids.isEmpty()) {
            ids.addAll(resolveAllUserIdentifiers("pro@truehunt.in"));
        }
        return ids;
    }

    private String getPrimaryOwnerUserId(String userEmail) {
        String email = userEmail;
        if (email == null || email.isBlank()) {
            Authentication auth = SecurityContextHolder.getContext().getAuthentication();
            if (auth != null && auth.isAuthenticated() && !"anonymousUser".equals(auth.getPrincipal())) {
                email = auth.getName();
            }
        }
        if (email == null || email.isBlank()) {
            email = "pro@truehunt.in";
        }
        String cleanEmail = email.trim();
        String lowerEmail = cleanEmail.toLowerCase(Locale.ROOT);
        String upperEmail = cleanEmail.toUpperCase(Locale.ROOT);

        UserAccountEntity account = userAccountRepository.findByEmail(cleanEmail)
                .or(() -> userAccountRepository.findByEmail(lowerEmail))
                .or(() -> userAccountRepository.findByPublicUserId(cleanEmail))
                .or(() -> userAccountRepository.findByPublicUserId(upperEmail))
                .or(() -> userAccountRepository.findByPublicUserId(lowerEmail))
                .orElse(null);
        if (account != null) {
            return account.getPublicUserId() == null || account.getPublicUserId().isBlank()
                    ? String.valueOf(account.getId())
                    : account.getPublicUserId();
        }

        Optional<ProfileEntity> profile = profileRepository.findByEmail(cleanEmail)
                .or(() -> profileRepository.findByEmail(lowerEmail))
                .or(() -> profileRepository.findByUserId(cleanEmail))
                .or(() -> profileRepository.findByUserId(upperEmail))
                .or(() -> profileRepository.findByUserId(lowerEmail));
        if (profile.isPresent() && profile.get().getUserId() != null && !profile.get().getUserId().isBlank()) {
            return profile.get().getUserId();
        }

        if (userEmail != null && !userEmail.isBlank()) {
            return userEmail.trim();
        }

        return "1000001";
    }

    private UserProfileRelationshipEntity getOrCreateRelationship(String ownerUserId, String targetProfileId) {
        return relationshipRepository.findByOwnerUserIdAndTargetProfileId(ownerUserId, targetProfileId)
                .orElseGet(() -> {
                    UserProfileRelationshipEntity relationship = new UserProfileRelationshipEntity();
                    relationship.setOwnerUserId(ownerUserId);
                    relationship.setTargetProfileId(targetProfileId);
                    return relationship;
                });
    }

    private Map<String, Object> getProfileDto(String profileId, boolean connected, boolean following) {
        Map<String, Object> dto = new HashMap<>();
        String cleanId = profileId != null ? profileId.trim() : "";
        String upperId = cleanId.toUpperCase(Locale.ROOT);
        String lowerId = cleanId.toLowerCase(Locale.ROOT);
        String canonicalId = cleanId;

        Optional<ProfileEntity> profile = profileRepository.findByUserId(cleanId)
                .or(() -> profileRepository.findByUserId(upperId))
                .or(() -> profileRepository.findByUserId(lowerId));
        if (profile.isEmpty()) {
            profile = findUserAccountByIdentifier(cleanId)
                    .flatMap(account -> profileRepository.findByUserId(account.getPublicUserId())
                            .or(() -> profileRepository.findByEmail(account.getEmail())));
        }

        if (profile.isPresent()) {
            ProfileEntity entity = profile.get();
            Optional<UserAccountEntity> linkedAccount = findUserAccountByIdentifier(entity.getEmail())
                    .or(() -> findUserAccountByIdentifier(entity.getUserId()))
                    .or(() -> findUserAccountByIdentifier(cleanId));
            canonicalId = linkedAccount
                    .map(UserAccountEntity::getPublicUserId)
                    .filter(id -> id != null && !id.isBlank())
                    .orElse(entity.getUserId() == null || entity.getUserId().isBlank()
                            ? cleanId
                            : entity.getUserId());
            String name = entity.getName();
            if (isGenericProfileName(name)) {
                name = linkedAccount
                        .map(UserAccountEntity::getName)
                        .filter(accountName -> accountName != null
                                && !accountName.isBlank()
                                && !isGenericProfileName(accountName))
                        .orElse(name);
            }
            if (isGenericProfileName(name)) {
                name = "TrueHunt Member";
            }
            dto.put("name", name);
            String role = entity.getHeadline();
            if (isGenericProfileName(role)) role = entity.getSubCraft();
            if (isGenericProfileName(role)) role = entity.getPrimaryCraft();
            if (isGenericProfileName(role)) {
                role = linkedAccount.map(UserAccountEntity::getSubCraft).orElse(null);
            }
            if (isGenericProfileName(role)) {
                role = linkedAccount.map(UserAccountEntity::getPrimaryCraft).orElse(null);
            }
            if (isGenericProfileName(role)) {
                role = linkedAccount.map(UserAccountEntity::getRole).orElse("Cinema Professional");
            }
            dto.put("role", role);
            String location = entity.getAddress();
            if (location == null || location.isBlank()) {
                location = linkedAccount.map(UserAccountEntity::getHeadquarters).orElse("");
            }
            dto.put("location", location);
            dto.put("profileImageUrl", entity.getProfileImageUrl() != null ? entity.getProfileImageUrl() : "");
            dto.put("avatar", entity.getProfileImageUrl() != null ? entity.getProfileImageUrl() : "");
            dto.put("initials", getInitials(name));
            if (entity.getEmail() != null && !entity.getEmail().isBlank()) {
                dto.put("email", entity.getEmail());
            } else if (linkedAccount.isPresent() && linkedAccount.get().getEmail() != null) {
                dto.put("email", linkedAccount.get().getEmail());
            }
            dto.put("publicUserId", canonicalId);
            dto.put("profileId", canonicalId);
        } else {
            // Check UserAccountEntity if registered user without full profile
            Optional<UserAccountEntity> account = findUserAccountByIdentifier(cleanId);
            if (account.isPresent()) {
                UserAccountEntity acc = account.get();
                if (acc.getPublicUserId() != null && !acc.getPublicUserId().isBlank()) {
                    canonicalId = acc.getPublicUserId();
                }
                String accName = acc.getName() != null && !acc.getName().isBlank() ? acc.getName() : "TrueHunt Member";
                dto.put("name", accName);
                dto.put("role", acc.getRole() != null ? acc.getRole() : (acc.getCraft() != null ? acc.getCraft() : "Cinema Professional"));
                dto.put("location", acc.getHeadquarters() != null ? acc.getHeadquarters() : "");
                dto.put("profileImageUrl", "");
                dto.put("avatar", "");
                dto.put("initials", getInitials(accName));
                if (acc.getEmail() != null && !acc.getEmail().isBlank()) {
                    dto.put("email", acc.getEmail());
                }
                dto.put("publicUserId", canonicalId);
                dto.put("profileId", canonicalId);
            } else {
                Optional<NetworkProfileEntity> networkProfile = networkProfileRepository.findById(cleanId)
                        .or(() -> networkProfileRepository.findById(upperId))
                        .or(() -> networkProfileRepository.findById(lowerId));
                if (networkProfile.isPresent()) {
                    dto.putAll(networkProfile.get().toDto());
                } else {
                    TalentService talentService = talentServiceProvider != null ? talentServiceProvider.getIfAvailable() : null;
                    TalentDto talent = null;
                    if (talentService != null) {
                        try {
                            talent = talentService.getById(cleanId);
                        } catch (Exception ignored) {
                        }
                    }
                    if (talent != null) {
                        dto.put("name", talent.getName());
                        dto.put("role", talent.getRole() != null ? talent.getRole() : talent.getPrimaryCraft());
                        dto.put("location", talent.getLocation() != null ? talent.getLocation() : "");
                        dto.put("profileImageUrl", talent.getAvatar() != null ? talent.getAvatar() : "");
                        dto.put("avatar", talent.getAvatar() != null ? talent.getAvatar() : "");
                        dto.put("initials", getInitials(talent.getName()));
                    } else {
                        dto.put("name", "TrueHunt Member");
                        dto.put("initials", "TH");
                        dto.put("role", "Cinema Professional");
                        dto.put("location", "");
                        dto.put("profileImageUrl", "");
                        dto.put("avatar", "");
                    }
                }
            }
        }
        dto.put("id", canonicalId);
        dto.put("userId", canonicalId);
        dto.putIfAbsent("publicUserId", canonicalId);
        dto.putIfAbsent("profileId", canonicalId);
        boolean isPublicProfile = settingsService == null || settingsService.isPublicProfileEnabled(canonicalId);
        dto.put("profileVisibility", isPublicProfile);
        dto.put("publicProfile", isPublicProfile);
        dto.put("isPublicProfile", isPublicProfile);
        boolean isActivity = settingsService == null || settingsService.isActivityStatusEnabled(canonicalId);
        dto.put("activityStatus", isActivity);
        dto.put("activeStatus", isActivity);
        dto.put("status", isActivity ? "active" : "offline");
        dto.put("isConnected", connected);
        dto.put("connected", connected);
        dto.put("isFollowing", following);
        dto.put("following", following);
        return dto;
    }

    private String getProfileName(String profileId) {
        if (profileId == null || profileId.isBlank()) return "TrueHunt Member";
        String cleanId = profileId.trim();
        String upperId = cleanId.toUpperCase(Locale.ROOT);
        String lowerId = cleanId.toLowerCase(Locale.ROOT);

        return profileRepository.findByUserId(cleanId)
                .or(() -> profileRepository.findByUserId(upperId))
                .or(() -> profileRepository.findByUserId(lowerId))
                .map(ProfileEntity::getName)
                .filter(name -> name != null && !name.isBlank() && !isGenericProfileName(name))
                .or(() -> findUserAccountByIdentifier(cleanId).map(UserAccountEntity::getName))
                .filter(name -> name != null && !name.isBlank() && !isGenericProfileName(name))
                .or(() -> networkProfileRepository.findById(cleanId).map(NetworkProfileEntity::getName))
                .filter(name -> name != null && !name.isBlank())
                .or(() -> {
                    TalentService talentService = talentServiceProvider != null ? talentServiceProvider.getIfAvailable()
                            : null;
                    if (talentService != null) {
                        try {
                            TalentDto t = talentService.getById(cleanId);
                            if (t != null && t.getName() != null && !t.getName().isBlank()) {
                                return Optional.of(t.getName());
                            }
                        } catch (Exception ignored) {
                        }
                    }
                    return Optional.empty();
                })
                .orElse("TrueHunt Member");
    }

    private String getInitials(String name) {
        if (name == null || name.isBlank())
            return "TH";
        String[] parts = name.trim().split("\\s+");
        if (parts.length == 1)
            return parts[0].substring(0, Math.min(2, parts[0].length())).toUpperCase();
        return ("" + parts[0].charAt(0) + parts[parts.length - 1].charAt(0)).toUpperCase();
    }

    private Optional<UserAccountEntity> findUserAccountByIdentifier(String identifier) {
        if (identifier == null || identifier.isBlank()) {
            return Optional.empty();
        }

        String cleanId = identifier.trim();
        Optional<UserAccountEntity> account = userAccountRepository.findByPublicUserId(cleanId)
                .or(() -> userAccountRepository.findByPublicUserId(cleanId.toUpperCase(Locale.ROOT)))
                .or(() -> userAccountRepository.findByEmail(cleanId))
                .or(() -> userAccountRepository.findByEmail(cleanId.toLowerCase(Locale.ROOT)));
        if (account.isPresent()) {
            return account;
        }

        try {
            return userAccountRepository.findById(Long.parseLong(cleanId));
        } catch (NumberFormatException ignored) {
            return Optional.empty();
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

    @Transactional
    public Map<String, Object> connectTalent(ConnectionRequestDto req) {
        return connectTalent(req, null);
    }

    @Transactional
    public Map<String, Object> connectTalent(ConnectionRequestDto req, String userEmail) {
        String talentId = req.getTalentId();
        if (talentId == null || talentId.isBlank() || isInvalidTarget(talentId)) {
            throw new BadRequestException("Valid talentId is required");
        }
        String targetProfileId = talentId.trim();
        Set<String> ownerIds = getOwnerUserIdentifiers(userEmail);
        Set<String> lowerOwnerIds = ownerIds.stream().map(s -> s.toLowerCase(Locale.ROOT)).collect(Collectors.toSet());

        if (lowerOwnerIds.contains(targetProfileId.toLowerCase(Locale.ROOT))) {
            throw new BadRequestException("You cannot connect with your own profile");
        }

        if (settingsService != null) {
            if (!settingsService.isConnectingWithOthersEnabled(userEmail)) {
                throw new BadRequestException("You have turned off connecting with others in your settings.");
            }
            if (!settingsService.isConnectingWithOthersEnabled(targetProfileId)) {
                throw new BadRequestException("This user is not accepting connection requests at this time.");
            }
        }

        String primaryOwnerId = getPrimaryOwnerUserId(userEmail);
        Set<String> targetIds = resolveAllUserIdentifiers(targetProfileId);
        List<UserProfileRelationshipEntity> allRels = relationshipRepository.findAll();
        updateAllRelationshipsBetween(ownerIds, targetIds, true, "ACCEPTED", targetProfileId, allRels);

        String targetName = getProfileName(targetProfileId);
        String ownerName = getProfileName(primaryOwnerId);

        if (settingsService == null || settingsService.isConnectingWithOthersEnabled(primaryOwnerId)) {
            notificationRepository.save(new NotificationEntity(
                    primaryOwnerId,
                    "Connection Established",
                    "You are now connected with " + targetName + " on TrueHunt.",
                    "connection"));
        }
        if (settingsService == null || settingsService.isConnectingWithOthersEnabled(targetProfileId)) {
            notificationRepository.save(new NotificationEntity(
                    targetProfileId,
                    "New Connection Established",
                    ownerName + " connected with you on TrueHunt.",
                    "connection"));
        }

        broadcastConnectionEvent("REQUEST_ACCEPTED", targetProfileId, primaryOwnerId, true, false);

        Map<String, Object> res = new HashMap<>();
        res.put("talentId", targetProfileId);
        res.put("id", targetProfileId);
        res.put("profileId", targetProfileId);
        res.put("connected", true);
        res.put("isConnected", true);
        res.put("status", "CONNECTED");
        res.put("message", "Connected with " + targetName);
        res.put("timestamp", req.getTimestamp() != null ? req.getTimestamp() : new Date().toString());
        return res;
    }

    @Transactional(readOnly = true)
    public List<Map<String, Object>> getFollowers(String userEmail) {
        Set<String> ownerIds = getOwnerUserIdentifiers(userEmail);
        Set<String> lowerOwnerIds = ownerIds.stream()
                .map(s -> s.trim().toLowerCase(Locale.ROOT))
                .collect(Collectors.toSet());

        Map<String, Map<String, Object>> followersById = new LinkedHashMap<>();
        List<UserProfileRelationshipEntity> allRels = relationshipRepository.findAll();
        Map<String, Set<String>> resolvedIdsCache = new HashMap<>();

        Set<String> myConnectedLower = new HashSet<>();
        Set<String> myFollowingLower = new HashSet<>();
        for (UserProfileRelationshipEntity rel : allRels) {
            if (rel == null) continue;
            String relOwner = rel.getOwnerUserId() != null ? rel.getOwnerUserId().trim() : "";
            String relTarget = rel.getTargetProfileId() != null ? rel.getTargetProfileId().trim() : "";
            String relOwnerLower = relOwner.toLowerCase(Locale.ROOT);
            String relTargetLower = relTarget.toLowerCase(Locale.ROOT);

            boolean ownerIsViewer = !relOwner.isEmpty() && lowerOwnerIds.contains(relOwnerLower);
            boolean targetIsViewer = !relTarget.isEmpty() && lowerOwnerIds.contains(relTargetLower);
            boolean isConnectedRel = rel.isConnected() || "ACCEPTED".equalsIgnoreCase(rel.getStatus());

            if (isConnectedRel && (ownerIsViewer || targetIsViewer)) {
                String peer = ownerIsViewer ? relTarget : relOwner;
                if (!peer.isEmpty() && !lowerOwnerIds.contains(peer.toLowerCase(Locale.ROOT))) {
                    myConnectedLower.add(peer.toLowerCase(Locale.ROOT));
                    for (String peerAlias : resolveAllUserIdentifiersCached(peer, resolvedIdsCache)) {
                        myConnectedLower.add(peerAlias.trim().toLowerCase(Locale.ROOT));
                    }
                }
            }
            if (rel.isFollowing() && ownerIsViewer && !relTarget.isEmpty()) {
                myFollowingLower.add(relTargetLower);
                for (String targetAlias : resolveAllUserIdentifiersCached(relTarget, resolvedIdsCache)) {
                    myFollowingLower.add(targetAlias.trim().toLowerCase(Locale.ROOT));
                }
            }
        }

        for (UserProfileRelationshipEntity rel : allRels) {
            if (rel == null || !rel.isFollowing()) continue;
            String rawTarget = rel.getTargetProfileId() != null ? rel.getTargetProfileId().trim() : "";
            String target = rawTarget.toLowerCase(Locale.ROOT);
            String follower = rel.getOwnerUserId() != null ? rel.getOwnerUserId().trim() : "";
            if (follower.isEmpty() || rawTarget.isEmpty() || lowerOwnerIds.contains(follower.toLowerCase(Locale.ROOT))) {
                continue;
            }
            boolean targetMatchesOwner = lowerOwnerIds.contains(target)
                    || resolveAllUserIdentifiersCached(rawTarget, resolvedIdsCache).stream()
                            .anyMatch(id -> lowerOwnerIds.contains(id.toLowerCase(Locale.ROOT)));
            if (!targetMatchesOwner) continue;

            addFollowerDto(follower, lowerOwnerIds, myConnectedLower, myFollowingLower, resolvedIdsCache, followersById);
        }

        ConnectionGroupRepository groupRepository = connectionGroupRepositoryProvider != null
                ? connectionGroupRepositoryProvider.getIfAvailable()
                : null;
        if (groupRepository != null) {
            for (ConnectionGroupEntity group : groupRepository.findAll()) {
                if (group == null || group.getOwnerId() == null) continue;
                String groupType = group.getGroupType() != null ? group.getGroupType().trim().toUpperCase(Locale.ROOT) : "";
                if (!"ORG_PAGE".equals(groupType) && !"BANNER".equals(groupType)) continue;
                String rawOwner = group.getOwnerId().trim();
                boolean ownerMatches = lowerOwnerIds.contains(rawOwner.toLowerCase(Locale.ROOT))
                        || resolveAllUserIdentifiersCached(rawOwner, resolvedIdsCache).stream()
                                .anyMatch(id -> lowerOwnerIds.contains(id.toLowerCase(Locale.ROOT)));
                if (!ownerMatches || group.getFollowerUserIds() == null) continue;
                for (String bannerFollowerId : group.getFollowerUserIds()) {
                    if (bannerFollowerId == null || bannerFollowerId.isBlank()) continue;
                    addFollowerDto(
                            bannerFollowerId.trim(),
                            lowerOwnerIds,
                            myConnectedLower,
                            myFollowingLower,
                            resolvedIdsCache,
                            followersById);
                }
            }
        }
        return new ArrayList<>(followersById.values());
    }

    private void addFollowerDto(
            String follower,
            Set<String> lowerOwnerIds,
            Set<String> myConnectedLower,
            Set<String> myFollowingLower,
            Map<String, Set<String>> resolvedIdsCache,
            Map<String, Map<String, Object>> followersById) {
        if (follower == null || follower.isBlank() || lowerOwnerIds.contains(follower.toLowerCase(Locale.ROOT))) {
            return;
        }
        Set<String> followerResolvedIds = resolveAllUserIdentifiersCached(follower, resolvedIdsCache);
        if (followerResolvedIds.stream().anyMatch(id -> lowerOwnerIds.contains(id.toLowerCase(Locale.ROOT)))) {
            return;
        }
        boolean isConnectedWithFollower = followerResolvedIds.stream()
                .anyMatch(id -> myConnectedLower.contains(id.toLowerCase(Locale.ROOT)));
        boolean isFollowingFollower = followerResolvedIds.stream()
                .anyMatch(id -> myFollowingLower.contains(id.toLowerCase(Locale.ROOT)));

        Map<String, Object> dto = getProfileDto(
                follower,
                isConnectedWithFollower,
                isFollowingFollower
        );
        dto.put("isFollower", true);
        String key = resolveCanonicalUserKey(follower, dto);
        followersById.putIfAbsent(key, dto);
    }

    @Transactional(readOnly = true)
    public List<Map<String, Object>> getCatchUp(String userEmail) {
        List<Map<String, Object>> updates = new ArrayList<>();
        List<Map<String, Object>> connected = getConnectedProfiles(userEmail);
        Set<String> connectedIds = new HashSet<>();
        for (Map<String, Object> c : connected) {
            for (String k : new String[]{"id", "userId", "email"}) {
                Object v = c.get(k);
                if (v != null && !String.valueOf(v).isBlank()) {
                    connectedIds.add(String.valueOf(v).trim().toLowerCase(Locale.ROOT));
                }
            }
        }

        if (postRepository != null && !connectedIds.isEmpty()) {
            List<PostEntity> recentPosts = postRepository.findAllByOrderByCreatedAtDesc();
            for (PostEntity post : recentPosts) {
                if (updates.size() >= 20) break;
                if ("casting".equalsIgnoreCase(post.getType())) continue;
                String authorId = post.getAuthorId() != null ? post.getAuthorId().trim().toLowerCase(Locale.ROOT) : "";
                if (authorId.isEmpty() || !connectedIds.contains(authorId)) continue;
                if ("private".equalsIgnoreCase(post.getAudience())) continue;
                if (settingsService != null && !settingsService.isPublicProfileEnabled(authorId)) continue;

                Map<String, Object> item = new LinkedHashMap<>();
                item.put("id", "post-" + post.getId());
                item.put("type", "opportunity".equalsIgnoreCase(post.getType()) ? "OPPORTUNITY" : "POST");
                item.put("profileId", post.getAuthorId());
                item.put("name", post.getAuthorName() != null ? post.getAuthorName() : "TrueHunt Member");
                item.put("avatar", post.getAuthorAvatar() != null ? post.getAuthorAvatar() : "");
                item.put("headline", post.getAuthorHeadline() != null ? post.getAuthorHeadline() : "");
                item.put("title", post.getTitle() != null && !post.getTitle().isBlank()
                        ? post.getTitle()
                        : ("opportunity".equalsIgnoreCase(post.getType()) ? "Shared a new opportunity" : "Shared a new update"));
                item.put("summary", post.getContent() != null ? post.getContent() : "");
                item.put("postId", String.valueOf(post.getId()));
                item.put("createdAt", post.getCreatedAt() != null ? post.getCreatedAt().toString() : "");
                updates.add(item);
            }
        }

        return updates;
    }
}
