import { analyzeMediaFile, getMediaKind } from "./hooks/useMediaSafety.js";

const API_BASE = "/api";

async function fetchJson(endpoint, options = {}) {
  const url = `${API_BASE}${endpoint.startsWith("/") ? endpoint : `/${endpoint}`}`;
  const headers = { ...options.headers };
  try {
    const token = localStorage.getItem("truehunt_token");
    if (token) headers["Authorization"] = `Bearer ${token}`;
    const storedUser = localStorage.getItem("truehunt_user");
    if (storedUser) {
      const u = JSON.parse(storedUser);
      if (u.email) headers["X-User-Email"] = u.email;
      const uId = u.userId || u.publicUserId || u.id;
      if (uId) headers["X-User-Id"] = String(uId);
      if (u.name) headers["X-User-Name"] = u.name;
    }
  } catch (error) {
    console.warn(
      "Could not read the signed-in user for the profile request:",
      error,
    );
  }
  if (
    options.body &&
    typeof options.body === "object" &&
    !(options.body instanceof FormData)
  ) {
    headers["Content-Type"] = "application/json";
    options.body = JSON.stringify(options.body);
  }

  const response = await fetch(url, {
    headers,
    ...options,
  });

  if (!response.ok) {
    let errorMsg = `Request failed: ${response.status}`;
    let errorData = null;
    try {
      errorData = await response.json();
      const fieldError =
        errorData?.errors && typeof errorData.errors === "object"
          ? errorData.errors.newPassword ||
            errorData.errors.password ||
            errorData.errors.confirmPassword ||
            Object.values(errorData.errors)[0]
          : "";
      if (fieldError) {
        errorMsg = fieldError;
      } else if (errorData?.error?.message) {
        errorMsg = errorData.error.message;
      } else if (errorData?.message) {
        errorMsg = errorData.message;
      }
    } catch {
      // ignore
    }
    const error = new Error(errorMsg);
    error.status = response.status;
    error.code = errorData?.error?.code || errorData?.code;
    error.details = errorData;
    throw error;
  }

  const json = await response.json();
  return json.data !== undefined ? json.data : json;
}

export const api = {
  // Calendar
  getCalendarEntries: () => fetchJson("/calendar/entries"),
  saveCalendarEntry: (entry) =>
    fetchJson("/calendar/entries", { method: "POST", body: entry }),
  updateCalendarTask: (entryId, completed) =>
    fetchJson(`/calendar/entries/${encodeURIComponent(entryId)}`, {
      method: "PATCH",
      body: { completed },
    }),
  deleteCalendarEntry: (entryId) =>
    fetchJson(`/calendar/entries/${encodeURIComponent(entryId)}`, { method: "DELETE" }),

  // Profiles
  getProfile: () => fetchJson("/profiles/me"),
  getProfileById: (id) => fetchJson(`/profiles/${encodeURIComponent(id)}`),
  getProfileEndorsements: (profileId) =>
    fetchJson(`/profiles/${encodeURIComponent(profileId)}/endorsements`, { cache: "no-store" }),
  createProfileEndorsement: (profileId, endorsement) =>
    fetchJson(`/profiles/${encodeURIComponent(profileId)}/endorsements`, {
      method: "POST",
      body: endorsement,
    }),
  updateProfileEndorsement: (profileId, endorsementId, endorsement) =>
    fetchJson(
      `/profiles/${encodeURIComponent(profileId)}/endorsements/${encodeURIComponent(endorsementId)}`,
      {
        method: "PUT",
        body: endorsement,
      },
    ),
  deleteProfileEndorsement: (profileId, endorsementId) =>
    fetchJson(
      `/profiles/${encodeURIComponent(profileId)}/endorsements/${encodeURIComponent(endorsementId)}`,
      {
        method: "DELETE",
      },
    ),
  getProfileDirectory: () => fetchJson("/profiles/directory"),
  recordProfileView: (id) =>
    fetchJson(`/profiles/${encodeURIComponent(id)}/views`, { method: "POST" }),
  getProfileViewers: () => fetchJson("/profiles/me/viewers"),
  updateProfile: (profile) =>
    fetchJson("/profiles/me", { method: "PATCH", body: profile }),
  verifyReference: (referenceId) =>
    fetchJson("/profiles/reference-check", {
      method: "POST",
      body: { referenceId },
    }),

  // Media Upload
  uploadMedia: async (file, category = "") => {
    if (
      getMediaKind(file) === "image" &&
      !["profile-cover", "marketplace"].includes(category.toLowerCase())
    ) {
      let analysis;
      try {
        analysis = await analyzeMediaFile(file);
      } catch (scanError) {
        console.warn("Client media scan warning, proceeding to server upload:", scanError);
      }

      if (analysis && analysis.isRejected) {
        const error = new Error("This image contains content that cannot be uploaded.");
        error.code = "MEDIA_CONTENT_REJECTED";
        throw error;
      }
    }

    const formData = new FormData();
    formData.append("file", file);
    if (category) formData.append("category", category);

    const headers = {};
    try {
      const token = localStorage.getItem("truehunt_token");
      if (token) headers["Authorization"] = `Bearer ${token}`;
      const storedUser = localStorage.getItem("truehunt_user");
      if (storedUser) {
        const user = JSON.parse(storedUser);
        if (user?.email) headers["X-User-Email"] = user.email;
        const userId = user?.userId || user?.publicUserId || user?.id;
        if (userId) headers["X-User-Id"] = String(userId);
        if (user?.name) headers["X-User-Name"] = user.name;
      }
    } catch {
      // ignore storage errors
    }

    const response = await fetch(`${API_BASE}/media/upload`, {
      method: "POST",
      headers,
      body: formData,
    });

    if (!response.ok) {
      let errorMsg = `Upload failed: ${response.status}`;
      let errorData = null;
      try {
        errorData = await response.json();
        if (errorData?.error?.message) errorMsg = errorData.error.message;
      } catch {
        // ignore
      }
      const error = new Error(errorMsg);
      error.status = response.status;
      error.code = errorData?.error?.code || errorData?.code;
      error.details = errorData;
      throw error;
    }

    const json = await response.json();
    return json.data;
  },

  // Posts & Opportunities
  getPosts: (type = "") => fetchJson(`/posts${type ? `?type=${type}` : ""}`),
  getCastingProfiles: () => fetchJson("/posts?type=casting"),
  createCastingProfile: (profile) =>
    fetchJson("/posts", {
      method: "POST",
      body: { ...profile, type: "casting", audience: "public" },
    }),
  getPostLikes: (id) => fetchJson(`/posts/${id}/likes`),
  getOpportunities: () => fetchJson("/opportunities"),
  createPost: (post) => fetchJson("/posts", { method: "POST", body: post }),
  createOpportunity: (opp) =>
    fetchJson("/opportunities", { method: "POST", body: opp }),
  updateOpportunity: (id, opportunity) =>
    fetchJson(`/posts/${id}`, { method: "PUT", body: opportunity }),
  updatePost: (id, post) =>
    fetchJson(`/posts/${id}`, { method: "PATCH", body: post }),
  likePost: (id) => fetchJson(`/posts/${id}/like`, { method: "POST" }),
  sharePost: (id) => fetchJson(`/posts/${id}/share`, { method: "POST" }),
  getSavedPosts: () => fetchJson("/posts/saved"),
  savePost: (id) => fetchJson(`/posts/${id}/save`, { method: "POST" }),
  unsavePost: (id) => fetchJson(`/posts/${id}/save`, { method: "DELETE" }),
  reportPost: (id, report) =>
    fetchJson(`/posts/${id}/report`, { method: "POST", body: report }),
  getMyReports: () => fetchJson("/reports/me"),
  deleteMyReport: (id) => fetchJson(`/reports/${encodeURIComponent(id)}`, { method: "DELETE" }),
  getHiddenContent: () => fetchJson("/posts/hidden"),
  markPostNotInterested: (id) =>
    fetchJson(`/posts/${id}/not-interested`, { method: "POST" }),
  hideAuthorPosts: (authorId) =>
    fetchJson(`/posts/hide-author/${encodeURIComponent(authorId)}`, {
      method: "POST",
    }),
  commentOnPost: (id, text) =>
    fetchJson(`/posts/${id}/comments`, { method: "POST", body: { text } }),
  deletePostComment: (postId, commentId) =>
    fetchJson(`/posts/${postId}/comments/${encodeURIComponent(commentId)}`, {
      method: "DELETE",
    }),
  toggleCommentLike: (postId, commentId) =>
    fetchJson(
      `/posts/${postId}/comments/${encodeURIComponent(commentId)}/like`,
      { method: "POST" },
    ),
  replyToPostComment: (postId, commentId, text) =>
    fetchJson(
      `/posts/${postId}/comments/${encodeURIComponent(commentId)}/replies`,
      {
        method: "POST",
        body: { text },
      },
    ),
  deletePostCommentReply: (postId, commentId, replyId) =>
    fetchJson(
      `/posts/${postId}/comments/${encodeURIComponent(commentId)}/replies/${encodeURIComponent(replyId)}`,
      { method: "DELETE" },
    ),
  applyToOpportunity: (id, details = null) =>
    fetchJson(`/posts/${id}/apply`, {
      method: "POST",
      ...(details ? { body: details } : {}),
    }),
  cancelOpportunityApplication: (id) =>
    fetchJson(`/posts/${id}/apply`, { method: "DELETE" }),
  getOpportunityApplications: (postId) =>
    fetchJson(`/posts/${postId}/applications`),
  updateOpportunityApplicationShortlist: (postId, applicationId, shortlisted) =>
    fetchJson(`/posts/${postId}/applications/${applicationId}/shortlist`, {
      method: "PATCH",
      body: { shortlisted },
    }),
  deletePost: async (id) => {
    const result = await fetchJson(`/posts/${id}`, { method: "DELETE" });
    if (result.investorProfileDeleted && typeof window !== "undefined") {
      window.dispatchEvent(
        new CustomEvent("truehunt-investor-profile-deleted", {
          detail: { feedPostId: String(id) },
        }),
      );
    }
    return result;
  },
  deleteInvestorListing: async (id) => {
    const result = await fetchJson(
      `/investor-access/listings/${encodeURIComponent(id)}`,
      { method: "DELETE" },
    );
    if (typeof window !== "undefined") {
      window.dispatchEvent(
        new CustomEvent("truehunt-investor-profile-deleted", {
          detail: {
            investorListingId: String(id),
            feedPostId: result.feedPostId ? String(result.feedPostId) : "",
          },
        }),
      );
    }
    return result;
  },
  getAdminAccounts: () => fetchJson("/admin/accounts"),
  setAdminAccountStatus: (id, active) =>
    fetchJson(
      `/admin/accounts/${encodeURIComponent(id)}/status?active=${active}`,
      {
        method: "PATCH",
      },
    ),
  deleteAdminAccount: (id) =>
    fetchJson(`/admin/accounts/${encodeURIComponent(id)}`, {
      method: "DELETE",
    }),
  deleteAdminPost: (id) =>
    fetchJson(`/admin/posts/${encodeURIComponent(id)}`, { method: "DELETE" }),
  deleteAdminOpportunity: (id) =>
    fetchJson(`/admin/opportunities/${encodeURIComponent(id)}`, {
      method: "DELETE",
    }),
  getAdminReports: () => fetchJson("/admin/reports"),
  updateAdminReportStatus: (id, status) =>
    fetchJson(`/admin/reports/${encodeURIComponent(id)}`, {
      method: "PATCH",
      body: { status },
    }),
  getAdminInvestorRequests: () => fetchJson("/admin/investor-requests"),
  approveAdminInvestorRequest: (id) =>
    fetchJson(`/admin/investor-requests/${encodeURIComponent(id)}/approve`, {
      method: "POST",
    }),
  rejectAdminInvestorRequest: (id) =>
    fetchJson(`/admin/investor-requests/${encodeURIComponent(id)}/reject`, {
      method: "POST",
    }),
  submitInvestorAccessRequest: (request) =>
    fetchJson("/investor-access/requests", { method: "POST", body: request }),
  getInvestorAccessStatus: () => fetchJson("/investor-access/status"),
  getMarketplaceListings: () => fetchJson("/marketplace/listings"),
  createMarketplaceListing: (listing) =>
    fetchJson("/marketplace/listings", { method: "POST", body: listing }),
  updateMarketplaceListing: (listingId, listing) =>
    fetchJson(`/marketplace/listings/${encodeURIComponent(listingId)}`, {
      method: "PUT",
      body: listing,
    }),
  deleteMarketplaceListing: (listingId) =>
    fetchJson(`/marketplace/listings/${encodeURIComponent(listingId)}`, {
      method: "DELETE",
    }),
  showMarketplaceInterest: (listingId) =>
    fetchJson(`/marketplace/listings/${encodeURIComponent(listingId)}/interest`, {
      method: "POST",
    }),
  getMarketplaceListingInterests: (listingId) =>
    fetchJson(`/marketplace/listings/${encodeURIComponent(listingId)}/interests`),
  acceptMarketplaceInterest: (listingId, interestId) =>
    fetchJson(
      `/marketplace/listings/${encodeURIComponent(listingId)}/interests/${encodeURIComponent(interestId)}/accept`,
      { method: "POST" },
    ),
  rejectMarketplaceInterest: (listingId, interestId) =>
    fetchJson(
      `/marketplace/listings/${encodeURIComponent(listingId)}/interests/${encodeURIComponent(interestId)}/reject`,
      { method: "POST" },
    ),
  deleteMarketplaceInterest: (listingId, interestId) =>
    fetchJson(
      `/marketplace/listings/${encodeURIComponent(listingId)}/interests/${encodeURIComponent(interestId)}`,
      { method: "DELETE" },
    ),
  getInvestorListings: () => fetchJson("/investor-access/listings"),
  sendInvestorInterest: (listingId) =>
    fetchJson(
      `/investor-access/listings/${encodeURIComponent(listingId)}/interest`,
      {
        method: "POST",
      },
    ),
  markInvestorNotInterested: (listingId) =>
    fetchJson(
      `/investor-access/listings/${encodeURIComponent(listingId)}/not-interested`,
      {
        method: "POST",
      },
    ),

  // Network & Connections
  getNetworkSuggestions: () => fetchJson("/connections/suggestions"),
  getInvitations: () => fetchJson("/connections/invitations"),
  getConnectedProfiles: () => fetchJson("/connections"),
  getMutualConnectionsCount: (profileId) =>
    fetchJson(`/connections/mutual/${encodeURIComponent(profileId)}`),
  getProfileFollowers: (profileId) =>
    fetchJson(
      `/connections/profiles/${encodeURIComponent(profileId)}/followers`,
    ),
  getProfileMutualConnections: (profileId) =>
    fetchJson(`/connections/profiles/${encodeURIComponent(profileId)}/mutual`),
  getConnectionGroups: () => fetchJson("/connections/groups"),
  getConnectionBanners: () => fetchJson("/connections/groups/banners"),
  getOrganizationPages: () =>
    fetchJson("/connections/groups/organization-pages", { cache: "no-store" }),
  createOrganizationPage: (page) =>
    fetchJson("/connections/groups/organization-pages", {
      method: "POST",
      body: page,
    }),
  updateOrganizationPage: (pageId, page) =>
    fetchJson(`/connections/groups/organization-pages/${encodeURIComponent(pageId)}`, {
      method: "PUT",
      body: page,
    }),
  deleteOrganizationPage: (pageId) =>
    fetchJson(`/connections/groups/organization-pages/${encodeURIComponent(pageId)}`, {
      method: "DELETE",
    }),
  getOrganizationPageAdmins: (pageId) =>
    fetchJson(`/connections/groups/organization-pages/${encodeURIComponent(pageId)}/admins`, {
      cache: "no-store",
    }),
  addOrganizationPageAdmin: (pageId, profileId) =>
    fetchJson(`/connections/groups/organization-pages/${encodeURIComponent(pageId)}/admins`, {
      method: "POST",
      body: { profileId },
    }),
  removeOrganizationPageAdmin: (pageId, adminId) =>
    fetchJson(
      `/connections/groups/organization-pages/${encodeURIComponent(pageId)}/admins/${encodeURIComponent(adminId)}`,
      { method: "DELETE" },
    ),
  getOrganizationPageBlockedMembers: (pageId) =>
    fetchJson(
      `/connections/groups/organization-pages/${encodeURIComponent(pageId)}/blocked-members`,
      { cache: "no-store" },
    ),
  blockOrganizationPageMember: (pageId, profileId) =>
    fetchJson(
      `/connections/groups/organization-pages/${encodeURIComponent(pageId)}/blocked-members`,
      { method: "POST", body: { profileId } },
    ),
  unblockOrganizationPageMember: (pageId, profileId) =>
    fetchJson(
      `/connections/groups/organization-pages/${encodeURIComponent(pageId)}/blocked-members/${encodeURIComponent(profileId)}`,
      { method: "DELETE" },
    ),
  removeOrganizationPageFollower: (pageId, profileId) =>
    fetchJson(
      `/connections/groups/organization-pages/${encodeURIComponent(pageId)}/followers/${encodeURIComponent(profileId)}`,
      { method: "DELETE" },
    ),
  getOrganizationPageAnalytics: (pageId) =>
    fetchJson(
      `/connections/groups/organization-pages/${encodeURIComponent(pageId)}/analytics`,
      { cache: "no-store" },
    ),
  recordOrganizationPageVisit: (pageId) =>
    fetchJson(
      `/connections/groups/organization-pages/${encodeURIComponent(pageId)}/visits`,
      { method: "POST" },
    ),
  getOrganizationPageSubscriptionRequests: () =>
    fetchJson("/connections/groups/organization-pages/subscription-requests", {
      cache: "no-store",
    }),
  respondToOrganizationPageSubscriptionRequest: (requestId, decision) =>
    fetchJson(
      `/connections/groups/organization-pages/subscription-requests/${encodeURIComponent(requestId)}/respond`,
      { method: "POST", body: { decision } },
    ),
  subscribeToOrganizationPage: (pageId) =>
    fetchJson(`/connections/groups/organization-pages/${encodeURIComponent(pageId)}/subscribe`, {
      method: "POST",
    }),
  unsubscribeFromOrganizationPage: (pageId) =>
    fetchJson(`/connections/groups/organization-pages/${encodeURIComponent(pageId)}/subscribe`, {
      method: "DELETE",
    }),
  createConnectionGroup: (name, memberProfileIds, imageUrl = "") =>
    fetchJson("/connections/groups", {
      method: "POST",
      body: { name, memberProfileIds, imageUrl },
    }),
  createConnectionBanner: () =>
    fetchJson("/connections/groups/banners", { method: "POST" }),
  updateConnectionGroup: (id, name, memberProfileIds, imageUrl = "") =>
    fetchJson(`/connections/groups/${encodeURIComponent(id)}`, {
      method: "PUT",
      body: { name, memberProfileIds, imageUrl },
    }),
  addConnectionGroupMembers: (id, memberProfileIds) =>
    fetchJson(`/connections/groups/${encodeURIComponent(id)}/members`, {
      method: "POST",
      body: { memberProfileIds },
    }),
  deleteConnectionGroup: (id) =>
    fetchJson(`/connections/groups/${encodeURIComponent(id)}`, {
      method: "DELETE",
    }),
  followConnectionGroup: (id) =>
    fetchJson(`/connections/groups/${encodeURIComponent(id)}/follow`, {
      method: "POST",
    }),
  unfollowConnectionGroup: (id) =>
    fetchJson(`/connections/groups/${encodeURIComponent(id)}/follow`, {
      method: "DELETE",
    }),
  getConnectionGroupPosts: (id) =>
    fetchJson(`/connections/groups/${encodeURIComponent(id)}/posts`, { cache: "no-store" }),
  recordConnectionGroupPostActivity: (groupId, postId, activity) =>
    fetchJson(
      `/connections/groups/${encodeURIComponent(groupId)}/posts/${encodeURIComponent(postId)}/activities`,
      { method: "POST", body: activity },
    ),
  deleteConnectionGroupPostActivity: (groupId, postId, activityId) =>
    fetchJson(
      `/connections/groups/${encodeURIComponent(groupId)}/posts/${encodeURIComponent(postId)}/activities/${encodeURIComponent(activityId)}`,
      { method: "DELETE" },
    ),
  createConnectionGroupPost: (id, post) =>
    fetchJson(`/connections/groups/${encodeURIComponent(id)}/posts`, {
      method: "POST",
      body: post,
    }),
  updateConnectionGroupPost: (groupId, postId, post) =>
    fetchJson(
      `/connections/groups/${encodeURIComponent(groupId)}/posts/${encodeURIComponent(postId)}`,
      { method: "PUT", body: post },
    ),
  deleteConnectionGroupPost: (groupId, postId) =>
    fetchJson(
      `/connections/groups/${encodeURIComponent(groupId)}/posts/${encodeURIComponent(postId)}`,
      { method: "DELETE" },
    ),
  openConnectionGroupConversation: (id) =>
    fetchJson(`/connections/groups/${encodeURIComponent(id)}/conversation`, {
      method: "POST",
    }),
  getFollowers: () => fetchJson("/connections/followers"),
  getNetworkCatchUp: () => fetchJson("/connections/catch-up"),
  sendConnectionRequest: (profileId, message = "") =>
    fetchJson("/connections/request", {
      method: "POST",
      body: { profileId, message },
    }),
  acceptConnectionRequest: (profileId) =>
    fetchJson("/connections/accept", { method: "POST", body: { profileId } }),
  rejectConnectionRequest: (profileId) =>
    fetchJson("/connections/reject", { method: "POST", body: { profileId } }),
  cancelConnectionRequest: (profileId) =>
    fetchJson("/connections/cancel", { method: "POST", body: { profileId } }),
  connectTalent: (talentId, message = "") =>
    fetchJson("/connections", { method: "POST", body: { talentId, message } }),
  toggleConnection: (profileId) =>
    fetchJson("/connections/toggle", { method: "POST", body: { profileId } }),
  toggleFollow: (profileId) =>
    fetchJson("/connections/follow", { method: "POST", body: { profileId } }),
  requestContactAccess: (profileId) =>
    fetchJson("/contact-access/requests", {
      method: "POST",
      body: { profileId },
    }),
  getContactAccessStatus: (profileId) =>
    fetchJson(`/contact-access/${encodeURIComponent(profileId)}/status`),
  getIncomingContactAccessRequests: () =>
    fetchJson("/contact-access/requests/incoming"),
  getOutgoingContactAccessRequests: () =>
    fetchJson("/contact-access/requests/outgoing"),
  respondToContactAccessRequest: (requestId, decision) =>
    fetchJson(
      `/contact-access/requests/${encodeURIComponent(requestId)}/${decision}`,
      { method: "POST" },
    ),

  // Messaging & Conversations
  getConversations: (mailbox = "") =>
    fetchJson(`/conversations${mailbox ? `?mailbox=${mailbox}` : ""}`),
  getConversation: (id) => fetchJson(`/conversations/${id}`),
  sendMessage: (conversationId, content, attachment = null) =>
    fetchJson(`/conversations/${conversationId}/messages`, {
      method: "POST",
      body: { content, direction: "outgoing", attachment },
    }),
  sendDirectMessage: (
    receiverId,
    receiverName,
    content,
    attachment = null,
    id = "",
  ) =>
    fetchJson("/messages", {
      method: "POST",
      body: {
        id,
        receiverId,
        receiverName,
        content,
        attachment,
        direction: "outgoing",
        type: "CHAT",
      },
    }),
  editMessage: (conversationId, messageId, content) =>
    fetchJson(
      `/conversations/${encodeURIComponent(conversationId)}/messages/${encodeURIComponent(messageId)}`,
      { method: "PATCH", body: { content } },
    ),
  clearConversationMessages: (conversationId) =>
    fetchJson(`/conversations/${encodeURIComponent(conversationId)}/messages`, {
      method: "DELETE",
    }),
  createConversation: (recipient, messageText) =>
    fetchJson("/conversations", {
      method: "POST",
      body: { recipient, messageText },
    }),
  markConversationAsRead: (id) =>
    fetchJson(`/conversations/${id}/read`, { method: "PATCH" }),
  starConversation: (id) =>
    fetchJson(`/conversations/${id}/star`, { method: "PATCH" }),
  updateMailbox: (id, mailbox) =>
    fetchJson(`/conversations/${id}/mailbox`, {
      method: "PATCH",
      body: { mailbox },
    }),
  hideConversation: (id) =>
    fetchJson(`/conversations/${encodeURIComponent(id)}/hide`, {
      method: "POST",
    }),
  deleteConversation: (id) =>
    fetchJson(`/conversations/${id}`, { method: "DELETE" }),
  updateConversationGroupImage: (conversationId, imageUrl) =>
    fetchJson(`/conversations/${encodeURIComponent(conversationId)}/image`, {
      method: "PATCH",
      body: { imageUrl },
    }),

  // Notifications
  getNotifications: () => fetchJson("/notifications"),
  getEndorsementRequestCooldowns: (senderProfileId) =>
    fetchJson(
      `/notifications/endorsement-requests/cooldowns?senderProfileId=${encodeURIComponent(senderProfileId)}`,
    ),
  sendEndorsementRequests: (senderProfileId, recipientProfileIds) =>
    fetchJson("/notifications/endorsement-requests", {
      method: "POST",
      body: { senderProfileId, recipientProfileIds },
    }),
  markNotificationAsRead: (id) =>
    fetchJson(`/notifications/${id}/read`, { method: "PATCH" }),
  markAllNotificationsAsRead: () =>
    fetchJson("/notifications/read-all", { method: "PATCH" }),
  deleteNotification: (id) =>
    fetchJson(`/notifications/${id}`, { method: "DELETE" }),

  // Settings
  getSettings: () => fetchJson("/settings"),
  updateTheme: (theme) =>
    fetchJson("/settings/theme", { method: "PATCH", body: { theme } }),
  updateNotificationPreferences: (prefs) =>
    fetchJson("/settings/notifications", { method: "PATCH", body: prefs }),
  updatePrivacySettings: (prefs) =>
    fetchJson("/settings/privacy", { method: "PATCH", body: prefs }),
  updateRestrictedSettings: (prefs) =>
    fetchJson("/settings/restricted", { method: "PATCH", body: prefs }),
  updateMediaVisibilitySettings: (prefs) =>
    fetchJson("/settings/media-visibility", { method: "PATCH", body: prefs }),
  updateEngagementSettings: (prefs) =>
    fetchJson("/settings/engagement", { method: "PATCH", body: prefs }),
  updateSecuritySettings: (prefs) =>
    fetchJson("/settings/security", { method: "PATCH", body: prefs }),
  getBlockedUsers: () => fetchJson("/settings/blocked-users"),
  blockUser: (user) =>
    fetchJson("/settings/blocked-users", { method: "POST", body: user }),
  unblockUser: (identity) =>
    fetchJson(
      `/settings/blocked-users?identity=${encodeURIComponent(identity)}`,
      {
        method: "DELETE",
      },
    ),
  changePassword: (data) =>
    fetchJson("/settings/change-password", { method: "POST", body: data }),
  deleteAccount: () =>
    fetchJson("/settings/delete-account", { method: "POST" }),

  // Promotions
  clickPromotion: (campaign) =>
    fetchJson("/promotions/click", { method: "POST", body: { campaign } }),

  // Search
  search: (query) => fetchJson(`/search?q=${encodeURIComponent(query)}`),

  // Auth
  login: (credentials) =>
    fetchJson("/auth/login", { method: "POST", body: credentials }),
  register: (userData) =>
    fetchJson("/auth/register", { method: "POST", body: userData }),
  logout: () => fetchJson("/auth/logout", { method: "POST" }),
  getMe: () => fetchJson("/auth/me"),
};

export default api;
