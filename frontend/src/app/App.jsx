import { Navigate, Outlet, Route, Routes, useLocation } from "react-router-dom";
// FIXOPS_HOME_MODULAR_V3
import HomePage from "../features/home/HomePage";
import { MonitoringPage } from "../features/monitoring/MonitoringPanel";
import { AuthProvider, useAuth } from "../features/member/AuthProvider";
import { OrganizationProvider } from "../features/member/OrganizationProvider";
import { isHousehold, householdScope, onboardingIntentForLocation, onboardingQuery } from "../features/member/onboardingPolicy";
import HouseholdProfilePage from "../features/member/HouseholdProfilePage";
import RoleGuard from "../components/guards/RoleGuard";
import OnboardingGuard from "../components/guards/OnboardingGuard";
import MyApplicationsPage from "../features/member/MyApplicationsPage";
import OrganizationJoinPage from "../features/member/OrganizationJoinPage";
import MemberManagementPage from "../features/member/MemberManagementPage";
import AdminPermissionManagementPage from "../features/member/AdminPermissionManagementPage";
import HouseholdManagementPage from "../features/member/HouseholdManagementPage";
import AuditLogPage from "../features/member/AuditLogPage";
import LocationManagementPage from "../features/asset/LocationManagementPage";
import InventoryPage from "../features/inventory/InventoryPage";
import RosterManagementPage from "../features/member/RosterManagementPage";
import ComplexRegistrationPage from "../features/member/ComplexRegistrationPage";
import ComplexManagementPage from "../features/member/ComplexManagementPage";

import PlatformComplexReviewPage from "../features/member/PlatformComplexReviewPage";
import EmailVerificationPage from "../features/member/EmailVerificationPage";
import AppLayout from "../components/layout/AppLayout";
import {
  LoginPage,
  SignupPage,
  HouseholdActivationPage,
  HouseholdPasswordResetPage,
  PasswordResetPage,
  EmailFindPage,
  MemberHome,
  OrganizationApply,
  PlatformOrganizations,
  ProfilePage,
} from "../features/member/Pages";
import AIChatPage from "../features/ai/AIChatPage";

// WorkOrder 및 Booking 페이지
import WorkOrderPage from "../features/workorder/WorkOrderPage";
import BookingPage from "../features/workorder/BookingPage";

function AuthLifecycleGate({ children }) {
  const {
    loading,
    signingOut,
    clearing,
    logoutFailed,
    unavailable,
    retryRestore,
    retryLogout,
    clearBrowserAuth,
  } = useAuth();

  if (loading || signingOut || clearing) {
    return (
      <div className="grid min-h-screen place-items-center text-fixops-muted">
        {signingOut
          ? "로그아웃 처리 중…"
          : clearing
            ? "인증 정보 초기화 중…"
            : "인증 상태 확인 중…"}
      </div>
    );
  }

  if (unavailable || logoutFailed) {
    return (
      <div className="grid min-h-screen place-items-center bg-fixops-background px-5">
        <div className="w-full max-w-md rounded-2xl border border-fixops-border bg-white p-8">
          <h2 className="text-xl font-bold">
            {logoutFailed ? "로그아웃 실패" : "인증 서버 연결 실패"}
          </h2>
          <p className="mt-3 text-sm text-fixops-muted">
            {logoutFailed
              ? "서버 세션 종료를 확인하지 못했습니다. 다시 시도해 주세요."
              : "인증 상태를 확인하지 못했습니다. 다시 시도하거나 로그인해 주세요."}
          </p>
          <div className="mt-6 flex flex-wrap gap-3">
            <button
              type="button"
              onClick={() =>
                (logoutFailed ? retryLogout() : retryRestore()).catch(() => {})
              }
              className="rounded-lg bg-fixops-primary px-4 py-3 text-sm text-white"
            >
              {logoutFailed ? "로그아웃 다시 시도" : "다시 시도"}
            </button>
            <button
              type="button"
              onClick={() => clearBrowserAuth().catch(() => {})}
              className="rounded-lg border border-fixops-border px-4 py-3 text-sm"
            >
              {logoutFailed ? "종료 미확인 상태로 다시 로그인" : "다시 로그인"}
            </button>
          </div>
        </div>
      </div>
    );
  }

  // 공개 라우트도 포함하는 Gate에서는 user/platform 권한 검사를 하지 않는다.
  return children;
}

function Protected({ children, platform = false, verified = false }) {
  const { user, loggedIn } = useAuth();
  const { pathname, search } = useLocation();
  const intent = onboardingIntentForLocation(pathname, search);
  if (!loggedIn || !user) return <Navigate to={"/login" + onboardingQuery(intent)} replace />;
  if (isHousehold(user)) {
    if (platform || !householdScope(user)) return <div role="alert" className="p-8">세대 계정 권한을 확인할 수 없습니다. 관리사무소에 문의해 주세요.</div>;
    if (!["/member","/workorder","/booking","/household/profile"].includes(pathname.replace(/\/+$/, "") || "/")) return <Navigate to="/member" replace />;
    return children;
  }
  if (platform && !user.platformAdmin) return <Navigate to="/member" replace />;
  if (verified && user.emailVerified !== true)
    return <Navigate to={"/email-verification" + onboardingQuery(intent)} replace />;
  return children;
}

function AuthNotice() {
  const { authNotice, dismissNotice } = useAuth();
  if (!authNotice) return null;
  return (
    <div
      className="fixed bottom-6 right-6 z-50 max-w-sm rounded-xl border border-amber-200 bg-amber-50 p-5 text-sm text-amber-900 shadow-lg"
      role="alert"
    >
      <div className="flex items-start justify-between gap-4">
        <p>{authNotice}</p>
        <button type="button" onClick={dismissNotice} aria-label="알림 닫기">
          ✕
        </button>
      </div>
    </div>
  );
}

export default function App() {
  return (
    <AuthProvider>
      <OrganizationProvider>
        <AuthNotice />
        <AuthLifecycleGate>
          <Routes>
            <Route path="/" element={<HomePage />} />
            <Route path="/login" element={<LoginPage />} />
            <Route path="/signup" element={<SignupPage />} />
            <Route path="/household/activate" element={<HouseholdActivationPage />} />
            <Route path="/household/reset-password" element={<HouseholdPasswordResetPage />} />
            <Route path="/forgot-password" element={<PasswordResetPage />} />
            <Route path="/forgot-email" element={<EmailFindPage />} />
            <Route
              element={
                <Protected>
                  <AppLayout />
                </Protected>
              }
            >
              <Route path="/member" element={<MemberHome />} />
              <Route path="/profile" element={<ProfilePage />} />
              <Route path="/household/profile" element={<HouseholdProfilePage />} />
              <Route
                path="/email-verification"
                element={<EmailVerificationPage />}
              />
              <Route
                element={
                  <Protected verified>
                    <Outlet />
                  </Protected>
                }
              >
                <Route
                  path="/member/applications"
                  element={<MyApplicationsPage />}
                />
                <Route element={<OnboardingGuard feature="apply" />}>
                  <Route
                    path="/organizations/apply"
                    element={<OrganizationApply />}
                  />
                </Route>
                <Route element={<OnboardingGuard feature="join" />}>
                  <Route
                    path="/organizations/join"
                    element={<OrganizationJoinPage />}
                  />
                </Route>
                <Route element={<OnboardingGuard feature="building" />}>
                  <Route
                    path="/complexes/register"
                    element={<ComplexRegistrationPage />}
                  />
                  <Route
                    path="/complexes/manage"
                    element={<ComplexManagementPage />}
                  />
                </Route>
                <Route
                  element={
                    <RoleGuard roles={["ADMIN"]} requireComplex buildingOnly />
                  }
                >
                  <Route
                    path="/complexes/access"
                    element={<Navigate to="/members/permissions?tab=complex" replace />}
                  />
                  <Route path="/households/manage" element={<HouseholdManagementPage />} />
                  <Route path="/roster" element={<RosterManagementPage />} />
                </Route>
                <Route element={<RoleGuard roles={["ADMIN"]} memberPermission="/members/permissions" />}>
                  <Route path="/members/permissions" element={<AdminPermissionManagementPage />} />
                </Route>
                <Route element={<RoleGuard roles={["ADMIN"]} memberPermission="/members/manage" />}>
                  <Route
                    path="/members/manage"
                    element={<MemberManagementPage />}
                  />
                </Route>
                <Route element={<RoleGuard roles={["ADMIN"]} />}>
                  <Route path="/audit" element={<AuditLogPage />} />
                </Route>
                <Route element={<RoleGuard roles={["ADMIN", "TECHNICIAN"]} requireComplex aiPermission />}>
                  <Route
                    path="/ai"
                    element={<AIChatPage name="AI 점검센터" />}
                  />
                </Route>
                <Route
                  element={
                    <RoleGuard roles={["ADMIN", "TECHNICIAN"]} requireComplex />
                  }
                >
                  <Route path="/asset" element={<LocationManagementPage />} />
                </Route>
                <Route element={<RoleGuard roles={["ADMIN", "TECHNICIAN"]} requireComplex inventoryPermission />}>
                  <Route path="/inventory" element={<InventoryPage />} />
                </Route>
                <Route
                  element={
                    <RoleGuard
                      roles={["ADMIN", "TECHNICIAN", "USER"]}
                      requireComplex
                    />
                  }
                >
                  <Route path="/workorder" element={<WorkOrderPage />} />
                  <Route path="/booking" element={<BookingPage />} />
                </Route>
              </Route>
            </Route>
            <Route
              element={
                <Protected platform>
                  <AppLayout />
                </Protected>
              }
            >
              <Route
                path="/platform/organizations"
                element={<PlatformOrganizations />}
              />
              <Route
                path="/platform/complex-managements"
                element={<PlatformComplexReviewPage />}
              />
            </Route>
            <Route element={<Protected platform><AppLayout /></Protected>}>
              <Route path="/platform/monitoring" element={<MonitoringPage />} />
            </Route>
            <Route path="*" element={<Navigate to="/" replace />} />
          </Routes>
        </AuthLifecycleGate>
      </OrganizationProvider>
    </AuthProvider>
  );
}
