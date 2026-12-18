import { useEffect, useState } from 'react';
import { BrowserRouter, Routes, Route, useNavigate, useParams } from 'react-router-dom';
import MainLayout from './layouts/MainLayout';
import HomePage from './pages/HomePage';
import EntertainmentsPage from './pages/EntertainmentsPage';
import TalentsPage from './pages/TalentsPage';
import ProfilePage from './pages/ProfilePage';
import JobsPage from './pages/JobsPage';
import JobDetailsPage from './pages/JobDetailsPage';
import InvestorsConnectPage from './pages/InvestorsConnectPage';
import LcmAppPage from './pages/LcmAppPage';
import GetSupportPage from './pages/GetSupportPage';
import SignInPage from './pages/SignInPage';
import JoinNowPage from './pages/JoinNowPage';
import ForgotPasswordPage from './pages/ForgotPasswordPage';
import ResetPasswordPage from './pages/ResetPasswordPage';
import PrivacyPolicyPage from './pages/PrivacyPolicyPage';
import TermsPage from './pages/TermsPage';
import ProtectProducerLandingPage from './pages/ProtectProducerLandingPage';
import ProtectCategoryPage from './pages/ProtectCategoryPage';
import ProjectDashboardPage from './pages/ProjectDashboardPage';
import ContactUsPage from './pages/ContactUsPage';
import AboutUsPage from './pages/AboutUsPage';
import NotFoundPage from './pages/NotFoundPage';
import ScrollToTop from './components/common/ScrollToTop';
import { AuthProvider, useAuth } from './context/AuthContext';
import { NotificationProvider } from './context/NotificationContext';
import SocialApp from './assets/Components/SocialApp';
import AdminPage from './assets/Components/AdminPage';
import CinematicIntro from './components/intro/CinematicIntro';

function ProfileLinkRouter() {
  const { profileName } = useParams();
  const navigate = useNavigate();
  const { isAuthenticated, loading } = useAuth();

  useEffect(() => {
    if (loading) return;
    const profileId = decodeURIComponent(profileName || '').trim();
    if (!profileId) {
      navigate('/talents', { replace: true });
      return;
    }
    const profileRoute = `/social/${encodeURIComponent(profileId)}/profile`;
    if (isAuthenticated) {
      navigate(profileRoute, { replace: true });
      return;
    }
    navigate('/sign-in', {
      replace: true,
      state: { returnTo: profileRoute },
    });
  }, [isAuthenticated, loading, navigate, profileName]);

  return null;
}

export default function App() {
  const [showIntro, setShowIntro] = useState(() => {
    if (typeof window !== 'undefined') {
      try {
        const urlParams = new URLSearchParams(window.location.search);
        if (urlParams.get('intro') === 'true') {
          return true;
        }
        if (urlParams.get('intro') === 'false') {
          return false;
        }
        const pathname = window.location.pathname;
        const isRoot = pathname === '/' || pathname === '';
        const hasSeen = sessionStorage.getItem('truehunt_intro_seen');
        return isRoot && !hasSeen;
      } catch {
        return false;
      }
    }
    return false;
  });

  useEffect(() => {
    const replayIntro = () => setShowIntro(true);
    window.addEventListener('truehunt:replay-intro', replayIntro);
    return () => window.removeEventListener('truehunt:replay-intro', replayIntro);
  }, []);

  const handleIntroComplete = () => {
    try {
      sessionStorage.setItem('truehunt_intro_seen', 'true');
    } catch (error) {
      console.warn('Could not persist the intro completion state:', error);
    }
    setShowIntro(false);
  };

  return (
    <BrowserRouter>
      {showIntro && <CinematicIntro onComplete={handleIntroComplete} />}
      <ScrollToTop />
      <NotificationProvider>
        <AuthProvider>
          <Routes>
            <Route path="/social/admin" element={<AdminPage />} />
            <Route path="/" element={<MainLayout />}>
              <Route index element={<HomePage />} />
              <Route path="entertainments" element={<EntertainmentsPage />} />
              <Route path="talents" element={<TalentsPage />} />
              <Route path="talents/:id" element={<ProfilePage />} />
              <Route path="profile" element={<ProfilePage />} />
              <Route path="profile/:id" element={<ProfilePage />} />
              <Route path="jobs" element={<JobsPage />} />
              <Route path="jobs/:id" element={<JobDetailsPage />} />
              <Route path="investors-connect" element={<InvestorsConnectPage />} />
              
              {/* Protect Producer Module Routes */}
              <Route path="protect-producer" element={<ProtectProducerLandingPage />} />
              <Route path="protect-producer/:category" element={<ProtectCategoryPage />} />
              <Route path="protect-producer/:category/projects/:projectId" element={<ProjectDashboardPage />} />
              <Route path="protect-producer/:category/projects/:projectId/:stage" element={<ProjectDashboardPage />} />

              <Route path="lcm-app" element={<LcmAppPage />} />
              <Route path="get-support" element={<GetSupportPage />} />
              <Route path="contact-us" element={<ContactUsPage />} />
              <Route path="contact" element={<ContactUsPage />} />
              <Route path="about-us" element={<AboutUsPage />} />
              <Route path="about" element={<AboutUsPage />} />
              <Route path="sign-in" element={<SignInPage />} />
              <Route path="join-now" element={<JoinNowPage />} />
              <Route path="forgot-password" element={<ForgotPasswordPage />} />
              <Route path="reset-password" element={<ResetPasswordPage />} />
              <Route path="privacy-policy" element={<PrivacyPolicyPage />} />
              <Route path="terms-and-conditions" element={<TermsPage />} />
              <Route path="*" element={<NotFoundPage />} />
            </Route>

            {/* Existing Social Frontend Platform (Isolated & Fully Functional) */}
            <Route path=":profileName/profile" element={<ProfileLinkRouter />} />
            <Route path="social" element={<SocialApp />} />
            <Route path="social/*" element={<SocialApp />} />
          </Routes>
        </AuthProvider>
      </NotificationProvider>
    </BrowserRouter>
  );
}