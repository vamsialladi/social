import { useState, useEffect, useCallback } from 'react';
import { useParams, useNavigate, Link } from 'react-router-dom';
import { 
  ArrowLeft, 
  Loader2, 
  AlertCircle, 
  RefreshCw,
  Sparkles
} from 'lucide-react';
import { useAuth } from '../context/AuthContext';
import { useNotification } from '../context/NotificationContext';
import { api } from '../services/api';
import { api as socialApi } from '../api';

import ProfileHeader from '../components/profile/ProfileHeader';
import ProfileAbout from '../components/profile/ProfileAbout';
import ProfileActivity from '../components/profile/ProfileActivity';
import ProfileExperience from '../components/profile/ProfileExperience';
import ProfileEducation from '../components/profile/ProfileEducation';
import ProfileSkills from '../components/profile/ProfileSkills';
import ProfileProjects from '../components/profile/ProfileProjects';
import ProfileSidebar from '../components/profile/ProfileSidebar';

import EditProfileModal from '../components/profile/EditProfileModal';
import ExperienceModal from '../components/profile/ExperienceModal';
import EducationModal from '../components/profile/EducationModal';
import ProjectModal from '../components/profile/ProjectModal';
import PostModal from '../components/profile/PostModal';

export default function ProfilePage() {
  const { id } = useParams();
  const navigate = useNavigate();
  const { user, isAuthenticated, loading: authLoading } = useAuth();
  const { showNotification } = useNotification();

  const [profile, setProfile] = useState(null);
  const [suggestions, setSuggestions] = useState([]);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState(null);
  const [connected, setConnected] = useState(false);
  const [endorsementsState, setEndorsementsState] = useState({
    profileId: '',
    items: [],
    loading: false,
    error: '',
  });

  // Modal visibility states
  const [showEditProfileModal, setShowEditProfileModal] = useState(false);
  const [experienceModalState, setExperienceModalState] = useState({ open: false, data: null });
  const [educationModalState, setEducationModalState] = useState({ open: false, data: null });
  const [projectModalState, setProjectModalState] = useState({ open: false, data: null });
  const [showPostModal, setShowPostModal] = useState(false);

  useEffect(() => {
    if (!id || authLoading) return;

    const profileRoute = `/social/${encodeURIComponent(decodeURIComponent(id).trim())}/profile`;
    if (!isAuthenticated) {
      navigate('/sign-in', {
        replace: true,
        state: { returnTo: profileRoute },
      });
      return;
    }

    navigate(profileRoute, { replace: true });
  }, [authLoading, id, isAuthenticated, navigate]);

  // Load profile data
  const loadProfile = useCallback(async () => {
    setLoading(true);
    setError(null);
    try {
      let data;
      if (!id) {
        // Current logged in user profile
        data = await api.profile.getMe();
      } else {
        // Specific talent or user profile
        data = await api.profile.getById(id);
        if (!data) {
          const directory = await api.profile.getDirectory();
          const routeValue = decodeURIComponent(id).trim().toLowerCase();
          const routeKey = routeValue.replace(/[^a-z0-9]+/gi, '');
          const match = (Array.isArray(directory) ? directory : []).find((item) => {
            const identifiers = [
              item?.id,
              item?.userId,
              item?.publicUserId,
              item?.profileId,
            ].filter(Boolean).map((value) => String(value).trim().toLowerCase());
            if (identifiers.includes(routeValue)) return true;

            const names = [item?.name, item?.fullName, item?.displayName]
              .filter(Boolean)
              .map((value) => String(value).trim().toLowerCase());
            if (names.includes(routeValue)) return true;

            return names.some((name) => name.replace(/[^a-z0-9]+/gi, '') === routeKey);
          });

          if (match) {
            const resolvedId = match.publicUserId || match.userId || match.profileId || match.id;
            if (resolvedId) data = await api.profile.getById(resolvedId);
          }
        }

        if (!data) {
          const talent = await api.talents.getById(id);
          const routeValue = decodeURIComponent(id).trim().toLowerCase();
          const routeKey = routeValue.replace(/[^a-z0-9]+/gi, '');
          const identifiers = [talent?.publicUserId, talent?.userId, talent?.profileId, talent?.id]
            .filter(Boolean)
            .map((value) => String(value).trim().toLowerCase());
          const names = [talent?.name, talent?.fullName, talent?.displayName]
            .filter(Boolean)
            .map((value) => String(value).trim().toLowerCase());
          const matchesRoute = identifiers.includes(routeValue)
            || names.includes(routeValue)
            || names.some((name) => name.replace(/[^a-z0-9]+/gi, '') === routeKey);

          if (talent && matchesRoute) {
            data = talent;
          }
        }
      }

      setProfile(data ? {
        ...data,
        avatar: data.avatar || data.profileImageUrl || '',
      } : data);
      setConnected(Boolean(data?.isConnected || data?.connected));

      // Load side recommendations
      const suggs = await api.profile.getSuggestions(data?.id);
      setSuggestions(suggs || []);
    } catch (err) {
      console.error('Error loading profile:', err);
      setError('Could not load profile. Please verify network connection.');
    } finally {
      setLoading(false);
    }
  }, [id]);

  useEffect(() => {
    loadProfile();
  }, [loadProfile]);

  const endorsementProfileId = String(profile?.userId || profile?.id || '');

  useEffect(() => {
    if (!endorsementProfileId) return undefined;

    let isCurrent = true;
    socialApi.getProfileEndorsements(endorsementProfileId)
      .then((items) => {
        if (!Array.isArray(items)) {
          throw new Error('The server returned an invalid endorsements list.');
        }
        if (isCurrent) {
          setEndorsementsState({
            profileId: endorsementProfileId,
            items,
            loading: false,
            error: '',
          });
        }
      })
      .catch((endorsementError) => {
        console.error('Could not load profile endorsements:', endorsementError);
        if (isCurrent) {
          setEndorsementsState({
            profileId: endorsementProfileId,
            items: [],
            loading: false,
            error: endorsementError instanceof Error
              ? endorsementError.message
              : 'Could not load endorsements.',
          });
        }
      });

    return () => {
      isCurrent = false;
    };
  }, [endorsementProfileId]);

  useEffect(() => {
    const normalize = (value) => String(value || '').trim().toLowerCase();
    const profileKeys = new Set([profile?.id, profile?.userId, profile?.email].map(normalize).filter(Boolean));

    function handleConnectionChanged(event) {
      const detail = event.detail || {};
      const candidates = [
        detail.profile,
        detail.senderProfile,
        detail.receiverProfile,
        detail.profileId,
        detail.senderId,
        detail.receiverId,
      ].filter(Boolean);
      const matchesProfile = candidates.some((candidate) => {
        const keys = typeof candidate === 'object'
          ? [candidate.id, candidate.userId, candidate.email].map(normalize)
          : [normalize(candidate)];
        return keys.some((key) => key && profileKeys.has(key));
      });
      if (!matchesProfile) return;

      const connected = typeof detail.connected === 'boolean'
        ? detail.connected
        : Boolean(detail.isConnected);
      setConnected(connected);
      setProfile((current) => current ? { ...current, isConnected: connected, connected } : current);
    }

    window.addEventListener('truehunt-connection-changed', handleConnectionChanged);
    return () => window.removeEventListener('truehunt-connection-changed', handleConnectionChanged);
  }, [profile?.id, profile?.userId, profile?.email]);

  useEffect(() => {
    let isCurrent = true;
    async function refreshConnectionState() {
      try {
        const data = id ? await api.profile.getById(id) : await api.profile.getMe();
        if (!isCurrent || !data) return;
        setProfile((current) => current ? { ...current, ...data } : current);
        setConnected(Boolean(data.isConnected || data.connected));
      } catch (err) {
        console.error('Error refreshing profile connection state:', err);
      }
    }
    function handleVisibilityChange() {
      if (document.visibilityState === 'visible') refreshConnectionState();
    }

    window.addEventListener('focus', refreshConnectionState);
    document.addEventListener('visibilitychange', handleVisibilityChange);
    return () => {
      isCurrent = false;
      window.removeEventListener('focus', refreshConnectionState);
      document.removeEventListener('visibilitychange', handleVisibilityChange);
    };
  }, [id]);

  // Determine ownership
  const isOwner = Boolean(
    profile?.isOwner || 
    (!id && isAuthenticated) || 
    (user && (
      user.userId === profile?.userId
      || user.userId === profile?.id
      || user.id === profile?.userId
      || user.id === profile?.id
      || user.email === profile?.userId
    ))
  );

  // Profile Save Handler
  const handleSaveProfile = async (formData) => {
    const res = await api.profile.updateMe(formData);
    setProfile(prev => {
      const updatedProfile = { ...prev, ...formData, ...(res.data || {}) };
      return {
        ...updatedProfile,
        avatar: updatedProfile.avatar || updatedProfile.profileImageUrl || '',
      };
    });
  };

  // Experience Handlers
  const handleSaveExperience = async (expData) => {
    if (experienceModalState.data) {
      // Update
      await api.profile.updateExperience(experienceModalState.data.id, expData);
      setProfile(prev => ({
        ...prev,
        experiences: (prev.experiences || []).map(e => e.id === experienceModalState.data.id ? { ...e, ...expData } : e)
      }));
    } else {
      // Create
      const res = await api.profile.addExperience(expData);
      const newExp = res.data || { id: `exp-${Date.now()}`, ...expData };
      setProfile(prev => ({
        ...prev,
        experiences: [newExp, ...(prev.experiences || [])]
      }));
    }
  };

  const handleDeleteExperience = async (expId) => {
    await api.profile.deleteExperience(expId);
    setProfile(prev => ({
      ...prev,
      experiences: (prev.experiences || []).filter(e => e.id !== expId)
    }));
  };

  // Education Handlers
  const handleSaveEducation = async (eduData) => {
    if (educationModalState.data) {
      await api.profile.updateEducation(educationModalState.data.id, eduData);
      setProfile(prev => ({
        ...prev,
        educations: (prev.educations || []).map(e => e.id === educationModalState.data.id ? { ...e, ...eduData } : e)
      }));
    } else {
      const res = await api.profile.addEducation(eduData);
      const newEdu = res.data || { id: `edu-${Date.now()}`, ...eduData };
      setProfile(prev => ({
        ...prev,
        educations: [newEdu, ...(prev.educations || [])]
      }));
    }
  };

  const handleDeleteEducation = async (eduId) => {
    await api.profile.deleteEducation(eduId);
    setProfile(prev => ({
      ...prev,
      educations: (prev.educations || []).filter(e => e.id !== eduId)
    }));
  };

  // Project Handlers
  const handleSaveProject = async (projData) => {
    if (projectModalState.data) {
      await api.profile.updateProject(projectModalState.data.id, projData);
      setProfile(prev => ({
        ...prev,
        projects: (prev.projects || []).map(p => p.id === projectModalState.data.id ? { ...p, ...projData } : p)
      }));
    } else {
      const res = await api.profile.addProject(projData);
      const newProj = res.data || { id: `proj-${Date.now()}`, ...projData };
      setProfile(prev => ({
        ...prev,
        projects: [newProj, ...(prev.projects || [])]
      }));
    }
  };

  const handleDeleteProject = async (projId) => {
    await api.profile.deleteProject(projId);
    setProfile(prev => ({
      ...prev,
      projects: (prev.projects || []).filter(p => p.id !== projId)
    }));
  };

  // Skills Handlers
  const handleAddSkill = async (skill) => {
    await api.profile.addSkill(skill);
    setProfile(prev => ({
      ...prev,
      skills: prev.skills?.includes(skill) ? prev.skills : [...(prev.skills || []), skill]
    }));
  };

  const handleRemoveSkill = async (skill) => {
    await api.profile.deleteSkill(skill);
    setProfile(prev => ({
      ...prev,
      skills: (prev.skills || []).filter(s => s !== skill)
    }));
  };

  // Post Creator Handler
  const handleCreatePost = async (postData) => {
    const res = await api.profile.createPost(postData);
    const newPost = res.data || {
      id: `post-${Date.now()}`,
      authorId: profile.id,
      authorName: profile.name,
      authorAvatar: profile.avatar,
      authorRole: profile.headline || profile.role,
      likesCount: 0,
      commentsCount: 0,
      createdAt: new Date().toISOString(),
      ...postData
    };
    setProfile(prev => ({
      ...prev,
      posts: [newPost, ...(prev.posts || [])]
    }));
  };

  // Connect Handler for Visitors
  const handleConnect = async () => {
    if (!profile) return;
    const targetId = profile.userId || profile.id;
    try {
      await api.talents.connect(targetId, 'I would like to connect on TrueHunt.');
      setConnected(true);
      showNotification(`Connected with ${profile.name}!`, 'success');
      window.dispatchEvent(new CustomEvent('truehunt-connection-changed', {
        detail: {
          connected: true,
          profile: { ...profile, id: targetId, userId: targetId }
        }
      }));
    } catch (err) {
      showNotification(err?.message || 'Failed to send connection invitation', 'error');
    }
  };

  if (loading) {
    return (
      <div style={{ backgroundColor: 'var(--color-bg-page)', minHeight: '85vh', padding: '60px 20px' }}>
        <div className="container" style={{ maxWidth: '1120px', textAlign: 'center' }}>
          <div style={{ display: 'inline-flex', alignItems: 'center', gap: '10px', padding: '16px 28px', backgroundColor: 'var(--color-white)', borderRadius: 'var(--radius-lg)', boxShadow: 'var(--shadow-card)' }}>
            <Loader2 size={24} className="spin-animation" color="var(--color-maroon)" />
            <span style={{ fontSize: '15px', color: 'var(--color-navy)', fontWeight: 600 }}>
              Loading professional profile...
            </span>
          </div>
        </div>
      </div>
    );
  }

  if (!id && !isAuthenticated) {
    return (
      <div style={{ backgroundColor: 'var(--color-bg-page)', minHeight: '85vh', padding: '60px 20px' }}>
        <div className="container" style={{ maxWidth: '560px', textAlign: 'center' }}>
          <div className="card" style={{ padding: '40px', borderRadius: 'var(--radius-lg)', boxShadow: 'var(--shadow-card)' }}>
            <Sparkles size={44} color="var(--color-maroon)" style={{ margin: '0 auto 16px auto' }} />
            <h3 style={{ fontSize: '22px', color: 'var(--color-navy)', marginBottom: '8px', fontWeight: 700 }}>
              Sign In to View Your Profile
            </h3>
            <p style={{ fontSize: '14px', color: 'var(--color-text-secondary)', marginBottom: '24px', lineHeight: 1.6 }}>
              Access your personal cinema credentials, manage production credits, showcase your portfolio, and connect with film industry peers.
            </p>
            <div style={{ display: 'flex', justifyContent: 'center', gap: '14px', flexWrap: 'wrap' }}>
              <Link to="/sign-in" className="btn btn-maroon" style={{ padding: '10px 24px', fontWeight: 600 }}>
                Sign In to TrueHunt
              </Link>
              <Link to="/join-now" className="btn btn-outline-navy" style={{ padding: '10px 22px', fontWeight: 600 }}>
                Create Account
              </Link>
            </div>
          </div>
        </div>
      </div>
    );
  }

  if (error || !profile) {
    return (
      <div style={{ backgroundColor: 'var(--color-bg-page)', minHeight: '85vh', padding: '60px 20px' }}>
        <div className="container" style={{ maxWidth: '600px', textAlign: 'center' }}>
          <div className="card" style={{ padding: '40px', borderRadius: 'var(--radius-lg)' }}>
            <AlertCircle size={40} color="var(--color-maroon)" style={{ margin: '0 auto 12px auto' }} />
            <h3 style={{ fontSize: '20px', color: 'var(--color-navy)', marginBottom: '8px' }}>
              Profile Unavailable
            </h3>
            <p style={{ fontSize: '14px', color: 'var(--color-text-muted)', marginBottom: '20px' }}>
              {error || 'The requested cinema professional profile could not be found.'}
            </p>
            <div style={{ display: 'flex', justifyContent: 'center', gap: '12px' }}>
              <button onClick={loadProfile} className="btn btn-outline-navy" style={{ display: 'inline-flex', alignItems: 'center', gap: '6px' }}>
                <RefreshCw size={15} /> Retry
              </button>
              <Link to="/talents" className="btn btn-maroon">
                Browse Talents Directory
              </Link>
            </div>
          </div>
        </div>
      </div>
    );
  }

  const endorsements = endorsementsState.profileId === endorsementProfileId
    ? endorsementsState.items
    : [];
  const isEndorsementStateCurrent = endorsementsState.profileId === endorsementProfileId;

  return (
    <div style={{ backgroundColor: 'var(--color-bg-page)', minHeight: '90vh', paddingBottom: '80px' }}>
      
      {/* Top Breadcrumb Bar */}
      <div style={{ backgroundColor: 'var(--color-white)', borderBottom: '1px solid var(--color-border)', padding: '10px 0' }}>
        <div className="container" style={{ maxWidth: '1160px', display: 'flex', alignItems: 'center', justifyContent: 'space-between' }}>
          <Link 
            to="/talents" 
            style={{ display: 'inline-flex', alignItems: 'center', gap: '6px', fontSize: '13px', fontWeight: 600, color: 'var(--color-navy)' }}
          >
            <ArrowLeft size={16} /> Talents Directory
          </Link>
          <div style={{ display: 'flex', alignItems: 'center', gap: '10px' }}>
            <span style={{ fontSize: '12px', color: 'var(--color-text-muted)' }}>
              {isOwner ? 'Viewing your public profile preview' : 'Cinema Professional Portfolio'}
            </span>
          </div>
        </div>
      </div>

      {/* Main Profile Grid Container */}
      <div className="container" style={{ maxWidth: '1160px', marginTop: '24px' }}>
        
        <div className="profile-layout-grid">
          
          {/* Main Profile Column (Left / Center) */}
          <main className="profile-main-column">
            
            {/* Header & Cover Card */}
            <ProfileHeader 
              profile={profile} 
              isOwner={isOwner}
              onEditProfile={() => setShowEditProfileModal(true)}
              onConnect={handleConnect}
              onMessage={(recipient) => {
                const openConversation = {
                  id: recipient?.id || recipient?.userId,
                  userId: recipient?.userId || recipient?.user_id || recipient?.id || '',
                  email: recipient?.email || '',
                  name: recipient?.name || 'Cinema Professional',
                  avatar: recipient?.avatar || recipient?.profileImageUrl || '',
                  role: recipient?.role || recipient?.headline || recipient?.category || '',
                }
                navigate('/social/messages', { state: { openConversation } })
              }}
              connected={connected}
            />

            {/* About Section */}
            <ProfileAbout 
              profile={profile} 
              isOwner={isOwner}
              onEdit={() => setShowEditProfileModal(true)}
            />

            {/* Endorsements */}
            <section
              className="card"
              aria-labelledby="profile-endorsements-title"
              style={{
                borderRadius: 'var(--radius-lg)',
                padding: '24px 28px',
                backgroundColor: 'var(--color-white)',
                border: '1px solid var(--color-border)',
                boxShadow: 'var(--shadow-card)',
                marginBottom: '20px',
              }}
            >
              <h3
                id="profile-endorsements-title"
                style={{ fontSize: '19px', color: 'var(--color-navy)', margin: '0 0 14px', fontWeight: 700 }}
              >
                Endorsements ({endorsements.length})
              </h3>
              {(!isEndorsementStateCurrent || endorsementsState.loading) && (
                <p role="status" style={{ color: 'var(--color-text-muted)', margin: 0 }}>
                  Loading endorsements…
                </p>
              )}
              {isEndorsementStateCurrent && endorsementsState.error && (
                <p role="alert" style={{ color: 'var(--color-maroon)', margin: 0 }}>
                  Could not load endorsements: {endorsementsState.error}
                </p>
              )}
              {isEndorsementStateCurrent
                && !endorsementsState.loading
                && !endorsementsState.error
                && endorsements.length === 0 && (
                <p style={{ color: 'var(--color-text-muted)', margin: 0 }}>
                  No endorsements yet.
                </p>
              )}
              {endorsements.length > 0 && (
                <div style={{ display: 'grid', gap: '12px' }}>
                  {endorsements.map((endorsement) => (
                    <article
                      key={endorsement.endorsementId || endorsement.id || `${endorsement.endorserProfileId}-${endorsement.createdAt}`}
                      style={{
                        padding: '14px 16px',
                        border: '1px solid var(--color-border-subtle)',
                        borderRadius: 'var(--radius-md)',
                      }}
                    >
                      <p style={{ color: 'var(--color-text-secondary)', lineHeight: 1.6, margin: '0 0 8px' }}>
                        {endorsement.endorsementMessage}
                      </p>
                      <p style={{ color: 'var(--color-text-muted)', fontSize: '13px', margin: 0 }}>
                        {endorsement.endorserName || ''}
                        {endorsement.endorserProfession ? ` · ${endorsement.endorserProfession}` : ''}
                      </p>
                    </article>
                  ))}
                </div>
              )}
            </section>

            {/* Activity & Posts */}
            <ProfileActivity 
              profile={profile} 
              isOwner={isOwner}
              onOpenPostModal={() => setShowPostModal(true)}
            />

            {/* Experience Section */}
            <ProfileExperience 
              experiences={profile?.experiences || []}
              isOwner={isOwner}
              onAdd={() => setExperienceModalState({ open: true, data: null })}
              onEdit={(exp) => setExperienceModalState({ open: true, data: exp })}
              onDelete={handleDeleteExperience}
            />

            {/* Education Section */}
            <ProfileEducation 
              educations={profile?.educations || []}
              isOwner={isOwner}
              onAdd={() => setEducationModalState({ open: true, data: null })}
              onEdit={(edu) => setEducationModalState({ open: true, data: edu })}
              onDelete={handleDeleteEducation}
            />

            {/* Skills & Expertise Section */}
            <ProfileSkills 
              skills={profile?.skills || []}
              isOwner={isOwner}
              onAddSkill={handleAddSkill}
              onRemoveSkill={handleRemoveSkill}
            />

            {/* Projects & Film Credits Section */}
            <ProfileProjects 
              projects={profile?.projects || []}
              credits={profile?.credits || []}
              isOwner={isOwner}
              onAdd={() => setProjectModalState({ open: true, data: null })}
              onEdit={(proj) => setProjectModalState({ open: true, data: proj })}
              onDelete={handleDeleteProject}
            />

          </main>

          {/* Right Sidebar Column */}
          <div className="profile-sidebar-column">
            <ProfileSidebar 
              suggestions={suggestions} 
              profile={profile} 
              isOwner={isOwner} 
            />
          </div>

        </div>

      </div>

      {/* Modals */}
      {showEditProfileModal && (
        <EditProfileModal 
          profile={profile} 
          onClose={() => setShowEditProfileModal(false)}
          onSave={handleSaveProfile}
        />
      )}

      {experienceModalState.open && (
        <ExperienceModal 
          initialData={experienceModalState.data}
          onClose={() => setExperienceModalState({ open: false, data: null })}
          onSave={handleSaveExperience}
        />
      )}

      {educationModalState.open && (
        <EducationModal 
          initialData={educationModalState.data}
          onClose={() => setEducationModalState({ open: false, data: null })}
          onSave={handleSaveEducation}
        />
      )}

      {projectModalState.open && (
        <ProjectModal 
          initialData={projectModalState.data}
          onClose={() => setProjectModalState({ open: false, data: null })}
          onSave={handleSaveProject}
        />
      )}

      {showPostModal && (
        <PostModal 
          author={profile}
          onClose={() => setShowPostModal(false)}
          onPostCreated={handleCreatePost}
        />
      )}

      {/* Responsive layout styling */}
      <style>{`
        .profile-layout-grid {
          display: grid;
          grid-template-columns: 1fr;
          gap: 24px;
        }

        @media (min-width: 992px) {
          .profile-layout-grid {
            grid-template-columns: minmax(0, 1fr) 330px;
          }
        }

        .profile-main-column {
          display: flex;
          flex-direction: column;
          gap: 0;
        }

        @media (max-width: 768px) {
          .hide-on-mobile {
            display: none !important;
          }
        }

        .spin-animation {
          animation: spin 1s linear infinite;
        }

        @keyframes spin {
          from { transform: rotate(0deg); }
          to { transform: rotate(360deg); }
        }
      `}</style>

    </div>
  );
}
