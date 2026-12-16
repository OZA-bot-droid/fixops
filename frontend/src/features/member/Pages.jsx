import DataTable from "../../components/ui/DataTable";
import { PlatformReviewSection } from "./PlatformReviewHistory";
import ListPager from "../../components/ui/ListPager";
import {
  useProfileTabs,
  ProfileTabPanel,
  ProfileNotificationNotice,
} from "./ProfileTabs";
import SessionManagementPanel from "./SessionManagementPanel";
import EmailFindForm from "./EmailFindForm";
import MemberPhonePanel from "./MemberPhonePanel";
import LinkButton from "../../components/ui/LinkButton";
import {
  canApplyOrganization,
  onboardingIntent,
  onboardingQuery,
  onboardingDestination,
} from "./onboardingPolicy";
import {
  PlatformOnboardingInvitations,
  MyOnboardingInvitations,
} from "./OnboardingInvitations";
import { useEffect, useRef, useState } from "react";
import { Link, Navigate, useNavigate, useLocation } from "react-router-dom";
import { useAuth } from "./AuthProvider";
import MemberDashboardPage from "./MemberDashboardPage";
import * as api from "./memberApi";
import { authHttp } from "../../api/authSession";
import MyOrganizationsCard from "./MyOrganizationsCard";
import PasswordResetForm from "./PasswordResetForm";
import AccountEditFields from "./AccountEditFields";
import PersonalLoginIdPanel from "./PersonalLoginIdPanel";
import { explainError as explain } from "../../api/errors";
import {
  Alert,
  Button,
  Card,
  EmptyState,
  Field,
  Modal,
  StatusBadge,
  Icon,
  AuthBackButton,
} from "../../components/ui";
import { PageHeader } from "../../components/layout/AppLayout";
const titleCell = "px-5 py-4 text-left text-xs font-semibold text-fixops-muted";
const bodyCell = "px-5 py-4 text-[13px]";
function AuthShell({ title, description, children, backTo }) {
  return (
    <div className="grid min-h-screen bg-fixops-background lg:grid-cols-[minmax(400px,46%)_1fr]">
      <section className="flex min-h-[360px] flex-col bg-fixops-sidebar px-8 py-10 text-white sm:px-16 lg:min-h-screen lg:py-[75px]">
        <Link to="/" className="text-[37px] font-bold">
          ✦ FixOps
        </Link>
        <div className="my-auto py-12">
          <h1 className="text-[27px] font-bold leading-relaxed">
            시설 유지보수의 모든 순간을 연결합니다.
          </h1>
          <p className="mt-5 max-w-xl text-lg leading-7 text-[#b8c9e4]">
            고장 접수부터 AI 점검, 예약과 자산 관리까지
            <br />한 곳에서 관리하는 스마트 운영 플랫폼
          </p>
          <div className="mt-16 flex flex-wrap gap-5">
            {["AI 점검", "실시간 작업", "조직별 보안"].map((x) => (
              <div
                key={x}
                className="flex h-[94px] w-[128px] items-end rounded-[14px] bg-[#233858] p-4 text-sm font-bold"
              >
                {x}
              </div>
            ))}
          </div>
        </div>
      </section>
      <section className="flex items-center justify-center px-5 py-12">
        <Card className="w-full max-w-[574px] rounded-[24px] px-7 py-10 sm:px-[55px] sm:py-12">
          <h2 className="text-[29px] font-bold">{title}</h2>
          <p className="mt-2 text-[14px] text-fixops-muted">
            {description || "FixOps 계정으로 안전하게 시작하세요."}
          </p>
          <div className="mt-12">{children}</div>
          {backTo && (
            <div className="mt-6 flex justify-center border-t border-fixops-border pt-5">
              <AuthBackButton to={backTo} />
            </div>
          )}
        </Card>
      </section>
    </div>
  );
}
export function LoginPage() {
  const { signIn, loggedIn, loading, signingIn, user } = useAuth();
  const { search } = useLocation();
  const intent = onboardingIntent(search);
  const [mode, setMode] = useState(() =>
    new URLSearchParams(search).get("account") === "household"
      ? "household"
      : "personal",
  );
  const [loginId, setLoginId] = useState("");
  const [email, setEmail] = useState(""),
    [password, setPassword] = useState(""),
    [error, setError] = useState(""),
    [submitting, setSubmitting] = useState(false);
  if (loading) {
    return (
      <div
        className="
      grid min-h-screen
      place-items-center
      text-fixops-muted
    "
      >
        인증 상태 확인 중…
      </div>
    );
  }

  if (loggedIn) {
    return <Navigate to={onboardingDestination(user, intent)} replace />;
  }
  return (
    <AuthShell title="로그인">
      <form
        className="grid gap-7"
        onSubmit={async (e) => {
          e.preventDefault();

          if (submitting || signingIn || loading) {
            return;
          }

          if (
            (mode === "household" &&
              !/^hh-[a-z0-9][a-z0-9-]{2,95}$/.test(
                loginId.trim().toLowerCase(),
              )) ||
            (mode === "personal" &&
              !email.includes("@") &&
              !/^(?!hh-)[a-z0-9][a-z0-9_-]{3,29}$/.test(
                email.trim().toLowerCase(),
              ))
          ) {
            setError("선택한 계정 유형의 로그인 정보를 입력하세요.");
            return;
          }
          setSubmitting(true);
          setError("");

          try {
            await signIn(
              mode === "household"
                ? { loginId: loginId.trim().toLowerCase() }
                : email.trim().includes("@")
                  ? email.trim()
                  : { loginId: email.trim().toLowerCase() },
              password,
            );
          } catch (e) {
            setError(explain(e));
          } finally {
            setSubmitting(false);
          }
        }}
      >
        <div
          className="grid grid-cols-2 gap-2"
          role="group"
          aria-label="로그인 유형"
        >
          {["personal", "household"].map((value) => (
            <Button
              key={value}
              type="button"
              variant={mode === value ? "primary" : "secondary"}
              aria-pressed={mode === value}
              disabled={submitting || signingIn}
              onClick={() => {
                setMode(value);
                setPassword("");
                setError("");
              }}
            >
              {value === "personal" ? "개인 계정" : "세대 계정"}
            </Button>
          ))}
        </div>
        {mode === "household" ? (
          <Field
            label="세대 로그인 ID"
            type="text"
            autoComplete="username"
            placeholder="hh-xxxxxxxx"
            required
            maxLength={100}
            value={loginId}
            onChange={(e) => setLoginId(e.target.value)}
          />
        ) : (
          <Field
            label="아이디 또는 이메일"
            type="text"
            autoComplete="username"
            placeholder="아이디 또는 이메일을 입력하세요"
            required
            maxLength={255}
            value={email}
            onChange={(e) => setEmail(e.target.value)}
          />
        )}
        <Field
          label="비밀번호"
          type="password"
          autoComplete="current-password"
          placeholder="입력하세요"
          required
          value={password}
          onChange={(e) => setPassword(e.target.value)}
        />
        {error && <Alert tone="error">{error}</Alert>}
        <div className="mt-2 grid gap-5">
          <Button
            type="submit"
            disabled={submitting || signingIn || loading}
            className="w-full"
          >
            {submitting || signingIn ? "로그인 중…" : "로그인"}
          </Button>

          {mode === "personal" ? (
            <>
              <nav
                aria-label="계정 정보 찾기"
                className="flex flex-wrap items-center justify-center gap-3 text-xs"
              >
                <Link
                  to="/forgot-email"
                  className="text-fixops-muted! transition-colors duration-150 hover:text-fixops-primary! hover:underline"
                >
                  이메일 찾기
                </Link>

                <span
                  aria-hidden="true"
                  className="h-3 w-px bg-fixops-border"
                />

                <Link
                  to="/forgot-password"
                  className="text-fixops-muted! transition-colors duration-150 hover:text-fixops-primary! hover:underline"
                >
                  비밀번호 재설정
                </Link>
              </nav>

              <div className="border-t border-fixops-border pt-5">
                <p className="text-center text-[13px] text-fixops-muted">
                  아직 FixOps 계정이 없으신가요?{" "}
                  <Link
                    to={"/signup" + onboardingQuery(intent)}
                    className="font-semibold text-fixops-primary! hover:underline"
                  >
                    회원가입
                  </Link>
                </p>
              </div>
            </>
          ) : (
            <p className="rounded-xl bg-fixops-background p-4 text-center text-xs leading-5 text-fixops-muted">
              세대 ID 또는 비밀번호를 잊으셨다면 관리사무소에 문의해 주세요.
              <Link
                to="/household/reset-password"
                className="mt-2 block font-semibold text-fixops-primary! hover:underline"
              >
                재설정 코드로 비밀번호 변경
              </Link>
            </p>
          )}

          <Link
            to="/household/activate"
            className="group flex items-center gap-3 rounded-xl border border-fixops-border bg-fixops-background p-4 transition-colors duration-200 hover:border-fixops-primary hover:bg-blue-50 motion-reduce:transition-none"
          >
            <span className="grid size-10 shrink-0 place-items-center rounded-lg bg-white text-fixops-primary">
              <Icon name="house" size={22} />
            </span>

            <span className="grid min-w-0 flex-1 gap-1">
              <span className="text-sm font-semibold text-fixops-text">
                세대 계정 활성화
              </span>

              <span className="text-xs leading-5 text-fixops-muted">
                관리사무소에서 계정을 발급받으셨나요?
              </span>
            </span>

            <Icon
              name="chevron-right"
              size={18}
              className="text-fixops-muted transition-transform duration-200 group-hover:translate-x-1 group-hover:text-fixops-primary motion-reduce:transition-none motion-reduce:group-hover:translate-x-0"
            />
          </Link>
        </div>
      </form>
    </AuthShell>
  );
}
export function SignupPage() {
  const { search } = useLocation();
  const navigate = useNavigate();
  const { user, loggedIn, signIn, loading, signingIn, status } = useAuth();

  const submitLock = useRef(false);
  const [autoLoggingIn, setAutoLoggingIn] = useState(false);

  const authReady = status === "anonymous" || status === "unavailable";
  const intent = onboardingIntent(search);
  const setIntent = (value) =>
    navigate("/signup" + onboardingQuery(value), { replace: true });
  const [personalLoginId, setPersonalLoginId] = useState("");
  const [email, setEmail] = useState(""),
    [name, setName] = useState(""),
    [password, setPassword] = useState(""),
    [msg, setMsg] = useState(""),
    [error, setError] = useState(""),
    [pending, setPending] = useState(false);
  if (loggedIn && user)
    return <Navigate to={onboardingDestination(user, intent)} replace />;
  return (
    <AuthShell
      title="FixOps 시작하기"
      description="이용 목적을 선택하고 개인 계정을 만들어 주세요."
    >
      <form
        className="grid gap-5"
        onSubmit={async (e) => {
          e.preventDefault();

          if (
            !intent ||
            pending ||
            msg ||
            loading ||
            signingIn ||
            !authReady ||
            submitLock.current
          )
            return;

          if (
            !/^(?!hh-)[a-z0-9][a-z0-9_-]{3,29}$/.test(
              personalLoginId.trim().toLowerCase(),
            )
          ) {
            setError(
              "아이디는 영문 소문자·숫자·_·- 4~30자이며 hh-로 시작할 수 없습니다.",
            );
            return;
          }
          submitLock.current = true;

          setError("");
          setMsg("");
          setPending(true);

          const signupEmail = email.trim().toLowerCase();
          const signupPassword = password;

          try {
            // 기존 회원가입 API 호출
            await api.signup({
              email: signupEmail,
              loginId: personalLoginId.trim().toLowerCase(),
              name,
              password: signupPassword,
            });

            setMsg("계정이 생성되었습니다.");
            setAutoLoggingIn(true);
            setPassword("");

            try {
              // 기존 인증 모듈 재사용
              await signIn(signupEmail, signupPassword);

              // 기존 Navigate가 자동으로 화면 이동 처리
            } catch {
              setMsg(
                "계정 생성은 완료되었습니다. " +
                  "자동 로그인에 실패하여 직접 로그인해 주세요.",
              );
            }
          } catch (err) {
            setError(explain(err));
          } finally {
            setPassword("");
            setAutoLoggingIn(false);
            setPending(false);
            submitLock.current = false;
          }
        }}
      >
        <fieldset className="grid gap-3" disabled={pending || Boolean(msg)}>
          <legend className="mb-3 text-sm font-semibold">
            어떤 목적으로 이용하시나요?
          </legend>
          {[
            {
              value: "organization",
              title: "새로운 조직 개설하기",
              description:
                "아파트 또는 공장의 시설관리 조직을 개설하고 대표 관리자로 운영합니다.",
              requirement: "플랫폼 관리자 승인 필요",
            },
            {
              value: "member",
              title: "기존 조직에 초대받으셨나요?",
              description:
                "위임관리자, 현장 기술자 등 기존 조직의 구성원으로 참여합니다.",
              requirement: "조직 관리자의 초대 코드 필요",
            },
          ].map((option) => {
            const selected =
              intent === option.value ||
              (option.value === "organization" && intent === "invitation");
            return (
              <label
                key={option.value}
                className={`flex cursor-pointer items-start gap-3 rounded-xl border p-4 transition-colors focus-within:ring-2 focus-within:ring-fixops-primary/30 ${selected ? "border-fixops-primary bg-blue-50" : "border-fixops-border bg-white hover:border-fixops-primary"}`}
              >
                <input
                  type="radio"
                  name="signup-purpose"
                  required
                  checked={selected}
                  onChange={() => setIntent(option.value)}
                  className="mt-1 h-4 w-4 shrink-0 accent-fixops-primary"
                />
                <span className="grid min-w-0 gap-1">
                  <span className="text-sm font-semibold">{option.title}</span>
                  <span className="text-xs leading-5 text-fixops-muted">
                    {option.description}
                  </span>
                  <span className="text-xs font-medium text-fixops-primary">
                    {option.requirement}
                  </span>
                </span>
              </label>
            );
          })}
          {intent === "invitation" && (
            <Alert>
              플랫폼에서 받은 조직 개설 초대는 이메일 인증 후 조직 개설 화면에서
              수락할 수 있습니다.
            </Alert>
          )}
          <p className="text-xs text-fixops-muted">
            이용 목적 선택만으로 조직 권한이 부여되지는 않습니다.
          </p>
        </fieldset>
        <aside className="grid gap-2 rounded-xl border border-fixops-border bg-fixops-background p-4">
          <p className="text-sm font-semibold">아파트 입주민이신가요?</p>
          <p className="text-xs leading-5 text-fixops-muted">
            별도의 회원가입 없이 관리사무소에서 발급받은 세대 계정을 이용하세요.
          </p>
          <div className="flex flex-wrap gap-x-4 gap-y-2 text-xs font-semibold text-fixops-primary">
            <Link to="/login?account=household" className="hover:underline">
              세대 계정 로그인
            </Link>
            <Link to="/household/activate" className="hover:underline">
              처음 이용 · 세대 계정 활성화
            </Link>
          </div>
        </aside>
        <Field
          label="아이디"
          required
          autoComplete="username"
          value={personalLoginId}
          onChange={(e) => setPersonalLoginId(e.target.value.toLowerCase())}
          minLength={4}
          maxLength={30}
          hint="영문 소문자·숫자·_·- 4~30자 (hh- 제외)"
          disabled={pending || Boolean(msg)}
        />
        <Field
          label="이메일 주소"
          type="email"
          required
          autoComplete="email"
          placeholder="name@example.com"
          value={email}
          onChange={(e) => setEmail(e.target.value)}
          disabled={pending || Boolean(msg)}
        />
        <Field
          label="이름"
          required
          maxLength={100}
          placeholder="성함을 입력하세요"
          autoComplete="name"
          value={name}
          onChange={(e) => setName(e.target.value)}
          disabled={pending || Boolean(msg)}
        />
        <Field
          label="비밀번호"
          required
          type="password"
          minLength={12}
          autoComplete="new-password"
          placeholder="12자 이상 입력하세요"
          value={password}
          onChange={(e) => setPassword(e.target.value)}
          disabled={pending || Boolean(msg)}
        />
        <p className="text-xs text-fixops-muted">
          계정 생성 후 로그인하여 이메일 인증을 완료해 주세요.
        </p>
        {error && <Alert tone="error">{error}</Alert>}
        {msg && !pending && (
          <>
            <Alert tone="success">계정 생성이 완료되었습니다.</Alert>

            <Alert tone="error">
              자동 로그인에 실패했습니다. 직접 로그인하여 계속 진행해 주세요.
            </Alert>

            <LinkButton
              to={"/login" + onboardingQuery(intent)}
              variant="primary"
              fullWidth
            >
              로그인 및 계속
            </LinkButton>
          </>
        )}
        <Button
          type="submit"
          className="mt-4 w-full"
          disabled={
            pending ||
            autoLoggingIn ||
            loading ||
            signingIn ||
            !authReady ||
            !intent ||
            Boolean(msg)
          }
        >
          {autoLoggingIn
            ? "자동 로그인 중…"
            : pending
              ? "계정 생성 중…"
              : "계정 만들기"}
        </Button>
        <p className="text-center text-xs">
          이미 계정이 있으신가요?{" "}
          <Link
            to={"/login" + onboardingQuery(intent)}
            className="font-semibold text-fixops-primary"
          >
            로그인
          </Link>
        </p>
      </form>
    </AuthShell>
  );
}
export function HouseholdPasswordResetPage() {
  const { loggedIn, user } = useAuth();
  const [loginId, setLoginId] = useState("");
  const [code, setCode] = useState("");
  const [password, setPassword] = useState("");
  const [confirm, setConfirm] = useState("");
  const [busy, setBusy] = useState(false);
  const [done, setDone] = useState(false);
  const [error, setError] = useState("");
  const lock = useRef(false);
  if (loggedIn && user) return <Navigate to="/member" replace />;
  const valid =
    /^hh-[a-z0-9][a-z0-9-]{2,95}$/.test(loginId.trim().toLowerCase()) &&
    /^[A-Za-z0-9_-]{43}$/.test(code.trim()) &&
    password.length >= 12 &&
    new TextEncoder().encode(password).length <= 72 &&
    password === confirm;
  async function submit(e) {
    e.preventDefault();
    if (lock.current || !valid || done) return;
    lock.current = true;
    setBusy(true);
    setError("");
    try {
      await authHttp.post("/members/household/password/reset", {
        loginId: loginId.trim().toLowerCase(),
        resetCode: code.trim(),
        newPassword: password,
      });
      setDone(true);
      setCode("");
      setPassword("");
      setConfirm("");
    } catch (e) {
      setError(explain(e));
    } finally {
      lock.current = false;
      setBusy(false);
    }
  }
  return (
    <AuthShell
      title="세대 비밀번호 재설정"
      description="관리사무소에서 발급받은 재설정 코드를 입력하세요."
      backTo="/login?account=household"
    >
      {done ? (
        <div className="grid gap-4">
          <Alert tone="success">
            비밀번호가 변경되었습니다. 새 비밀번호로 로그인하세요.
          </Alert>
          <LinkButton to="/login?account=household" variant="primary" fullWidth>
            로그인
          </LinkButton>
        </div>
      ) : (
        <form className="grid gap-4" onSubmit={submit}>
          <Field
            label="세대 로그인 ID"
            required
            autoComplete="username"
            maxLength={100}
            value={loginId}
            onChange={(e) => setLoginId(e.target.value)}
            disabled={busy}
          />
          <Field
            label="재설정 코드"
            required
            type="password"
            autoComplete="off"
            maxLength={43}
            value={code}
            onChange={(e) => setCode(e.target.value)}
            disabled={busy}
          />
          <Field
            label="새 비밀번호"
            required
            type="password"
            autoComplete="new-password"
            value={password}
            onChange={(e) => setPassword(e.target.value)}
            disabled={busy}
            hint="12자 이상의 비밀번호를 입력해 주세요."
          />
          <Field
            label="비밀번호 확인"
            required
            type="password"
            autoComplete="new-password"
            value={confirm}
            onChange={(e) => setConfirm(e.target.value)}
            disabled={busy}
          />
          {error && <Alert tone="error">{error}</Alert>}
          <Button type="submit" disabled={busy || !valid}>
            {busy ? "처리 중…" : "비밀번호 재설정"}
          </Button>
        </form>
      )}
    </AuthShell>
  );
}

export function HouseholdActivationPage() {
  const { user, loggedIn, signIn, loading, signingIn, status } = useAuth();

  const [loginId, setLoginId] = useState("");
  const [code, setCode] = useState("");
  const [password, setPassword] = useState("");
  const [confirm, setConfirm] = useState("");

  const [busy, setBusy] = useState(false);
  const [done, setDone] = useState(false);
  const [error, setError] = useState("");
  const [autoLoggingIn, setAutoLoggingIn] = useState(false);
  const [autoLoginFailed, setAutoLoginFailed] = useState(false);

  const submitLock = useRef(false);

  const authReady = status === "anonymous" || status === "unavailable";

  const disabled = busy || loading || signingIn || !authReady;

  if (loggedIn && user) {
    return <Navigate to={onboardingDestination(user, "")} replace />;
  }

  async function handleSubmit(e) {
    e.preventDefault();

    if (disabled || done || submitLock.current) return;

    if (password !== confirm) {
      setError("비밀번호가 일치하지 않습니다.");
      return;
    }

    submitLock.current = true;

    setBusy(true);
    setError("");
    setAutoLoginFailed(false);

    const householdLoginId = loginId.trim().toLowerCase();

    const householdPassword = password;

    try {
      // 1. 기존 세대계정 활성화 API
      await authHttp.post("/members/household/activate", {
        loginId: householdLoginId,
        activationCode: code.trim(),
        password: householdPassword,
      });

      // 2. 활성화 성공 및 민감 정보 초기화
      setDone(true);
      setCode("");
      setPassword("");
      setConfirm("");

      // 3. 기존 세대계정 로그인 함수 재사용
      setAutoLoggingIn(true);

      try {
        await signIn({ loginId: householdLoginId }, householdPassword);

        // 기존 인증 상태 변경에 따라
        // Navigate가 업무 화면으로 이동 처리
      } catch {
        setAutoLoginFailed(true);
      }
    } catch (err) {
      setError(explain(err));
    } finally {
      setAutoLoggingIn(false);
      setBusy(false);
      submitLock.current = false;
    }
  }

  return (
    <AuthShell
      title="세대 계정 활성화"
      description="관리사무소에서 전달받은 로그인 ID와 활성화 코드를 입력하세요."
      backTo={!busy && !done ? "/login?account=household" : undefined}
    >
      {done ? (
        <div className="grid gap-4">
          <Alert tone="success">세대 계정 활성화가 완료되었습니다.</Alert>

          {autoLoggingIn && (
            <div
              role="status"
              className="py-4 text-center text-sm text-fixops-muted"
            >
              자동 로그인 중…
            </div>
          )}

          {autoLoginFailed && (
            <>
              <Alert tone="error">
                자동 로그인에 실패했습니다. 설정한 비밀번호로 직접 로그인해
                주세요.
              </Alert>

              <LinkButton
                to="/login?account=household"
                variant="primary"
                fullWidth
              >
                세대 계정 로그인
              </LinkButton>
            </>
          )}
        </div>
      ) : (
        <form className="grid gap-4" onSubmit={handleSubmit}>
          <Field
            label="세대 로그인 ID"
            autoComplete="username"
            required
            maxLength={100}
            value={loginId}
            disabled={disabled}
            onChange={(e) => setLoginId(e.target.value)}
          />

          <Field
            label="활성화 코드"
            type="password"
            autoComplete="off"
            required
            maxLength={128}
            value={code}
            disabled={disabled}
            onChange={(e) => setCode(e.target.value)}
          />

          <Field
            label="새 비밀번호"
            type="password"
            autoComplete="new-password"
            required
            minLength={12}
            maxLength={72}
            value={password}
            disabled={disabled}
            onChange={(e) => setPassword(e.target.value)}
          />

          <Field
            label="비밀번호 확인"
            type="password"
            autoComplete="new-password"
            required
            minLength={12}
            maxLength={72}
            value={confirm}
            disabled={disabled}
            onChange={(e) => setConfirm(e.target.value)}
          />

          <p className="text-xs text-fixops-muted">
            세대 계정 활성화가 완료되면 자동으로 로그인됩니다.
          </p>

          {error && <Alert tone="error">{error}</Alert>}

          <Button type="submit" disabled={disabled} className="w-full">
            {busy ? "계정 활성화 중…" : "세대 계정 활성화"}
          </Button>
        </form>
      )}
    </AuthShell>
  );
}
export function EmailFindPage() {
  return (
    <AuthShell
      title="이메일 찾기"
      description="인증된 휴대전화 번호로 가입 이메일을 확인하세요."
      backTo="/login"
    >
      <EmailFindForm />
    </AuthShell>
  );
}
export function PasswordResetPage() {
  return (
    <AuthShell
      title="비밀번호 재설정"
      description="계정 보안을 위해 인증 후 비밀번호를 변경할 수 있습니다."
      backTo="/login"
    >
      <PasswordResetForm />
    </AuthShell>
  );
}
export function MemberHome() {
  return <MemberDashboardPage />;
}

export function OrganizationApply() {
  const { user } = useAuth();
  const navigate = useNavigate();
  const [name, setName] = useState("");
  const [kind, setKind] = useState("BUILDING");
  const [msg, setMsg] = useState("");
  const [error, setError] = useState("");
  const [items, setItems] = useState([]);
  const [pending, setPending] = useState(false);
  const [loadingItems, setLoadingItems] = useState(true);
  const [listError, setListError] = useState("");
  const submitLock = useRef(false);
  const listVersion = useRef(0);
  const pendingApplication = items.find((x) => x.status === "PENDING_APPROVAL");
  const canApply = canApplyOrganization(user);
  const displayKind = pendingApplication?.kind ?? kind;
  const steps =
    displayKind === "BUILDING"
      ? [
          "조직 개설 신청",
          "관리 대상 단지 등록",
          "단지 및 관리권 검증",
          "플랫폼 관리자 조직 승인",
        ]
      : ["조직 개설 신청", "플랫폼 관리자 심사", "조직 승인"];

  async function reload() {
    const version = ++listVersion.current;
    setLoadingItems(true);
    setListError("");
    try {
      const v = await api.myOrgs();
      if (version !== listVersion.current) return;
      if (!Array.isArray(v)) throw new Error("INVALID_RESPONSE");
      setItems(v);
    } catch (e) {
      if (version === listVersion.current) setListError(explain(e));
    } finally {
      if (version === listVersion.current) setLoadingItems(false);
    }
  }
  useEffect(() => {
    reload();
    return () => {
      listVersion.current++;
    };
  }, []);

  async function submit(e) {
    e.preventDefault();
    if (
      submitLock.current ||
      pendingApplication ||
      !canApply ||
      loadingItems ||
      listError ||
      !name.trim()
    )
      return;
    submitLock.current = true;
    setError("");
    setMsg("");
    setPending(true);
    try {
      const created = await api.applyOrg({ name: name.trim(), kind });
      if (created?.id != null) {
        setItems((previous) => [
          created,
          ...previous.filter((x) => String(x.id) !== String(created.id)),
        ]);
      }
      setName("");
      setMsg(
        "조직 개설 신청이 접수되었습니다. 플랫폼 관리자 승인 후 이용할 수 있습니다.",
      );
      if (kind === "BUILDING" && created?.id != null) {
        navigate(
          `/complexes/register?organizationId=${encodeURIComponent(created.id)}`,
        );
        return;
      }
      await reload();
    } catch (err) {
      setError(explain(err));
    } finally {
      submitLock.current = false;
      setPending(false);
    }
  }

  return (
    <>
      <PageHeader
        title="새로운 조직 개설"
        description="시설관리 조직 유형을 선택하고 개설을 신청하세요. 승인 후 최초 관리자 권한이 부여됩니다."
      />
      {canApply && (
        <div className="mb-6">
          <MyOnboardingInvitations />
        </div>
      )}
      <div className="grid items-start gap-5 xl:grid-cols-[minmax(0,1fr)_minmax(260px,340px)]">
        <Card className="grid gap-5 p-6 sm:p-7">
          <h2 className="text-lg font-bold">조직 개설 신청</h2>
          {loadingItems && (
            <p role="status" className="text-sm text-fixops-muted">
              기존 신청 상태 확인 중…
            </p>
          )}
          {listError && (
            <div className="grid gap-2">
              <Alert tone="error">{listError}</Alert>
              <Button type="button" variant="secondary" onClick={reload}>
                신청 상태 다시 확인
              </Button>
            </div>
          )}
          {msg && <Alert tone="success">{msg}</Alert>}
          {error && <Alert tone="error">{error}</Alert>}
          {!canApply ? (
            <Alert>현재 계정은 일반 조직 개설을 신청할 수 없습니다.</Alert>
          ) : pendingApplication ? (
            <div className="grid gap-3 rounded-xl border border-fixops-border bg-fixops-background p-4">
              <div className="flex flex-wrap items-center justify-between gap-2">
                <p className="font-semibold break-all">
                  {pendingApplication.name}
                </p>
                <StatusBadge status={pendingApplication.status} />
              </div>
              <p className="text-sm leading-6 text-fixops-muted">
                이미 심사 중인 조직 개설 신청이 있습니다. 기존 신청을 먼저
                진행해 주세요.
              </p>
              {pendingApplication.kind === "BUILDING" && (
                <LinkButton
                  to={`/complexes/register?organizationId=${encodeURIComponent(pendingApplication.id)}`}
                >
                  단지 등록 계속하기
                </LinkButton>
              )}
            </div>
          ) : (
            <form className="grid gap-5" onSubmit={submit}>
              <fieldset
                className="grid gap-3"
                disabled={pending || loadingItems || Boolean(listError)}
              >
                <legend className="mb-3 text-sm font-semibold">
                  조직 유형
                </legend>
                {[
                  {
                    value: "BUILDING",
                    title: "공동주택 · 아파트",
                    desc: "관리사무소, 위탁관리 조직 및 공동주택 시설관리",
                    requirement: "단지 등록 및 관리권 검증 필요",
                  },
                  {
                    value: "FACTORY",
                    title: "공장",
                    desc: "생산시설 및 사업장 설비 유지보수 관리",
                    requirement: "플랫폼 관리자 승인 필요",
                  },
                ].map((option) => (
                  <label
                    key={option.value}
                    className={`flex cursor-pointer items-start gap-3 rounded-xl border p-4 transition-colors focus-within:ring-2 focus-within:ring-fixops-primary/30 ${kind === option.value ? "border-fixops-primary bg-blue-50" : "border-fixops-border bg-white hover:border-fixops-primary"}`}
                  >
                    <input
                      type="radio"
                      name="organization-kind"
                      checked={kind === option.value}
                      onChange={() => setKind(option.value)}
                      className="mt-1 h-4 w-4 shrink-0 accent-fixops-primary"
                    />
                    <span className="grid min-w-0 gap-1">
                      <span className="text-sm font-semibold">
                        {option.title}
                      </span>
                      <span className="text-xs leading-5 text-fixops-muted">
                        {option.desc}
                      </span>
                      <span className="text-xs font-medium text-fixops-primary">
                        {option.requirement}
                      </span>
                    </span>
                  </label>
                ))}
              </fieldset>
              <Field
                label="조직명"
                required
                maxLength={200}
                value={name}
                onChange={(e) => setName(e.target.value)}
                disabled={pending}
                placeholder={
                  kind === "BUILDING"
                    ? "예: OO아파트 관리사무소"
                    : "예: OO공장 시설관리팀"
                }
              />
              <Alert>
                {kind === "BUILDING"
                  ? "조직 신청 후 단지 등록 화면으로 이동합니다. 관리권 검증과 조직 승인이 완료되어야 서비스를 이용할 수 있습니다."
                  : "조직 신청 후 플랫폼 관리자가 심사합니다. 승인 전에는 조직 운영 권한이 부여되지 않습니다."}
              </Alert>
              <div className="flex justify-end">
                <Button
                  type="submit"
                  disabled={
                    pending ||
                    loadingItems ||
                    Boolean(listError) ||
                    !name.trim()
                  }
                >
                  {pending
                    ? "신청 중…"
                    : kind === "BUILDING"
                      ? "신청 및 단지 등록"
                      : "조직 개설 신청"}
                </Button>
              </div>
            </form>
          )}
        </Card>
        <Card className="grid gap-4 p-5">
          <h2 className="font-bold">
            {displayKind === "BUILDING" ? "공동주택" : "공장"} 개설 절차
          </h2>
          <ol className="grid gap-3">
            {steps.map((step, i) => (
              <li key={step} className="flex items-center gap-3 text-sm">
                <span className="grid h-7 w-7 shrink-0 place-items-center rounded-full bg-blue-50 text-xs font-semibold text-fixops-primary">
                  {i + 1}
                </span>
                <span>{step}</span>
              </li>
            ))}
          </ol>
          <div className="border-t border-fixops-border pt-4">
            <p className="text-sm font-semibold">승인 후 최초 관리자</p>
            <p className="mt-1 text-xs leading-5 text-fixops-muted">
              조직이 승인되면 최초 ADMIN 권한이 부여됩니다. 권한 반영을 위해
              다시 로그인해야 할 수 있습니다.
            </p>
          </div>
        </Card>
      </div>
      <Card className="mt-7 p-6">
        <div className="flex flex-wrap items-center justify-between gap-3">
          <h2 className="text-lg font-bold">내 조직 개설 신청 내역</h2>
          <Button
            type="button"
            variant="secondary"
            disabled={loadingItems || pending}
            onClick={reload}
          >
            새로고침
          </Button>
        </div>
        <div className="mt-4 overflow-x-auto">
          <table className="w-full">
            <thead>
              <tr className="border-b border-fixops-border">
                <th className={titleCell}>조직명</th>
                <th className={titleCell}>유형</th>
                <th className={titleCell}>상태</th>
              </tr>
            </thead>
            <tbody>
              {items.map((x) => (
                <tr key={x.id} className="border-b border-fixops-border">
                  <td className={bodyCell}>{x.name}</td>
                  <td className={bodyCell}>
                    {x.kind === "BUILDING"
                      ? "공동주택"
                      : x.kind === "FACTORY"
                        ? "공장"
                        : x.kind}
                  </td>
                  <td className={bodyCell}>
                    <div className="flex flex-wrap items-center gap-2">
                      <StatusBadge status={x.status} />
                      {x.kind === "BUILDING" &&
                        x.status === "PENDING_APPROVAL" && (
                          <LinkButton
                            to={`/complexes/register?organizationId=${encodeURIComponent(x.id)}`}
                          >
                            단지 등록
                          </LinkButton>
                        )}
                    </div>
                  </td>
                </tr>
              ))}
            </tbody>
          </table>
          {!loadingItems && !listError && items.length === 0 && (
            <EmptyState title="조직 신청 내역이 없습니다." />
          )}
        </div>
      </Card>
    </>
  );
}
export function PlatformOrganizations() {
  const [items, setItems] = useState([]),
    [error, setError] = useState(""),
    [selected, setSelected] = useState(null),
    [busy, setBusy] = useState(false),
    [reason, setReason] = useState("");
  const SIZE = 10;
  const [page, setPage] = useState(0),
    [loading, setLoading] = useState(true),
    [loadError, setLoadError] = useState("");
  const requestVersion = useRef(0);
  const [decisionOpen, setDecisionOpen] = useState(false);
  const reload = async () => {
    const version = ++requestVersion.current;
    setLoading(true);
    setLoadError("");
    try {
      const v = await api.pendingOrgs();
      if (version !== requestVersion.current) return;
      if (!Array.isArray(v)) throw new Error("INVALID_RESPONSE");
      setItems(v);
      setPage((old) =>
        Math.min(old, Math.max(0, Math.ceil(v.length / SIZE) - 1)),
      );
    } catch (e) {
      if (version === requestVersion.current) {
        setItems([]);
        setLoadError(explain(e));
      }
    } finally {
      if (version === requestVersion.current) setLoading(false);
    }
  };
  useEffect(() => {
    reload();
    return () => {
      requestVersion.current++;
    };
  }, []);
  const decisionLock = useRef(false);
  function closeDecision() {
    if (decisionLock.current || busy) return;
    setDecisionOpen(false);
  }
  function clearDecision() {
    setSelected(null);
    setError("");
    setReason("");
  }
  async function confirm() {
    if (!decisionOpen || !selected || decisionLock.current || busy) return;
    if (!selected.approve && !reason.trim()) {
      setError("반려 사유를 입력해 주세요.");
      return;
    }
    decisionLock.current = true;
    setBusy(true);
    setError("");
    try {
      await api.decideOrg(selected.id, selected.approve, reason);
      setDecisionOpen(false);
      reload();
    } catch (e) {
      setError(explain(e));
    } finally {
      decisionLock.current = false;
      setBusy(false);
    }
  }
  return (
    <>
      <PageHeader
        title="조직 개설 관리"
        description="플랫폼 관리자가 접수된 조직의 개설 신청을 검토하고 결정합니다."
        action={
          <LinkButton to="/platform/complex-managements" variant="secondary">
            단지 관리권 심사
          </LinkButton>
        }
      />
      <PlatformReviewSection
        type="organization"
        blocked={busy || !!selected}
        onPending={reload}
      >
        <PlatformOnboardingInvitations />
        <Card className="overflow-hidden">
          <div className="flex items-center justify-between border-b border-fixops-border p-6">
            <h2 className="font-semibold">승인 대기 조직</h2>
            <Button
              variant="secondary"
              disabled={loading || busy}
              onClick={reload}
            >
              새로고침
            </Button>
          </div>
          {loading && (
            <p role="status" className="p-5 text-sm text-fixops-muted">
              조회 중…
            </p>
          )}
          {loadError && (
            <div className="p-5">
              <Alert tone="error">{loadError}</Alert>
            </div>
          )}
          {!loading && !loadError && (
            <DataTable
              label="승인 대기 조직"
              emptyTitle="대기 중인 조직 신청이 없습니다."
              rows={items.slice(page * SIZE, (page + 1) * SIZE)}
              columns={[
                [
                  "조직명",
                  (x) => <span className="font-semibold">{x.name}</span>,
                ],
                [
                  "산업 유형",
                  (x) =>
                    x.kind === "BUILDING"
                      ? "공동주택"
                      : x.kind === "FACTORY"
                        ? "공장"
                        : x.kind,
                ],
                [
                  "신청자 이름",
                  (x) => x.applicantName?.trim() || "이름 확인 불가",
                ],
                ["상태", (x) => <StatusBadge status={x.status || "PENDING"} />],
                [
                  "검토",
                  (x) => (
                    <div className="flex flex-wrap gap-2">
                      <Button
                        disabled={busy || !!selected}
                        onClick={() => {
                          setError("");
                          setReason("");
                          setSelected({
                            id: x.id,
                            name: x.name,
                            kind: x.kind,
                            approve: true,
                          });
                          setDecisionOpen(true);
                        }}
                      >
                        승인
                      </Button>
                      <Button
                        variant="secondary"
                        disabled={busy || !!selected}
                        onClick={() => {
                          setError("");
                          setReason("");
                          setSelected({
                            id: x.id,
                            name: x.name,
                            kind: x.kind,
                            approve: false,
                          });
                          setDecisionOpen(true);
                        }}
                      >
                        반려
                      </Button>
                    </div>
                  ),
                ],
              ]}
            />
          )}
          <div className="px-6 pb-5">
            <ListPager
              mode="offset"
              page={page}
              size={SIZE}
              total={items.length}
              loading={loading}
              error={loadError}
              busy={busy || !!selected}
              onPage={setPage}
              label="조직 승인 목록 페이지"
            />
          </div>
        </Card>
      </PlatformReviewSection>
      <Modal
        open={decisionOpen}
        title={selected?.approve ? "조직 개설 승인" : "조직 개설 반려"}
        description={`${selected?.name || ""} 조직에 대한 결정을 확인하세요.`}
        onClose={closeDecision}
        onExited={clearDecision}
        footer={
          <>
            <Button variant="secondary" disabled={busy} onClick={closeDecision}>
              취소
            </Button>
            <Button
              disabled={busy}
              variant={selected?.approve ? "primary" : "danger"}
              onClick={confirm}
            >
              {busy
                ? "처리 중…"
                : selected?.approve
                  ? "승인 확인"
                  : "반려 확인"}
            </Button>
          </>
        }
      >
        {selected?.approve ? (
          <div className="grid gap-4">
            <Alert>
              조직 승인 시 신청자에게 최초 관리자 권한이 부여됩니다.
            </Alert>
            {selected.kind === "BUILDING" && (
              <div className="grid gap-3 rounded-xl border border-fixops-border p-4">
                <h3 className="text-sm font-semibold">단지 관리권 심사</h3>
                <p className="text-sm leading-relaxed text-fixops-muted">
                  공동주택 조직은 단지 관리권 심사를 먼저 완료해야 합니다.
                </p>
                {busy ? (
                  <Button type="button" disabled className="w-full">
                    단지 심사로 이동
                  </Button>
                ) : (
                  <LinkButton
                    to="/platform/complex-managements"
                    variant="primary"
                    fullWidth
                    onClick={(event) => {
                      if (decisionLock.current) {
                        event.preventDefault();
                        return;
                      }
                      closeDecision();
                    }}
                  >
                    단지 심사로 이동
                  </LinkButton>
                )}
              </div>
            )}
          </div>
        ) : (
          <Field
            label="반려 사유"
            as="textarea"
            value={reason}
            onChange={(e) => setReason(e.target.value)}
            required
            placeholder="반려 사유를 입력하세요"
            disabled={busy}
          />
        )}
        {error && (
          <div role="alert" className="mt-4">
            <Alert tone="error">{error}</Alert>
          </div>
        )}
      </Modal>
    </>
  );
}
export function ProfilePage() {
  const { user, signOut, signOutAll, signingOut } = useAuth();
  const [confirmLogoutAll, setConfirmLogoutAll] = useState(false);
  const { tab, tabs, navigation } = useProfileTabs(
    user?.platformAdmin
      ? ["profile", "security", "notification"]
      : ["profile", "organization", "security", "notification"],
  );
  return (
    <>
      <PageHeader
        title="내 프로필·계정 설정"
        description="
          계정 및 조직 소속 정보를 확인하세요.
        "
      />

      {navigation}
      <div className="grid gap-7">
        <ProfileTabPanel tab="profile" active={tab}>
          <div className="grid gap-7">
            <Card className="p-7">
              <h2
                className="
              text-lg font-bold
            "
              >
                기본 정보
              </h2>

              <div
                className="
              mt-8 grid gap-6
            "
              >
                <AccountEditFields key={user?.id} kind="profile" user={user} />
                <PersonalLoginIdPanel key={user?.id} user={user} />

                <Field
                  label="이메일"
                  value={user?.email || ""}
                  disabled
                  readOnly
                />

                <Field
                  label="이메일 인증"
                  value={user?.emailVerified === true ? "인증 완료" : "미인증"}
                  disabled
                  readOnly
                />
                {user?.emailVerified !== true && (
                  <LinkButton to="/email-verification" variant="primary">
                    이메일 인증하기
                  </LinkButton>
                )}
                <Field
                  label="플랫폼 관리자"
                  value={user?.platformAdmin ? "예" : "아니오"}
                  disabled
                  readOnly
                />
              </div>
            </Card>

            <Card className="p-7">
              <MemberPhonePanel key={user?.id} user={user} />
            </Card>
          </div>
        </ProfileTabPanel>
        {tabs.includes("organization") && (
          <ProfileTabPanel tab="organization" active={tab}>
            <MyOrganizationsCard />
          </ProfileTabPanel>
        )}
        <ProfileTabPanel tab="security" active={tab}>
          <div className="grid gap-7">
            <Card className="p-7">
              <h2
                className="
              text-lg font-bold
            "
              >
                계정 보안
              </h2>

              <AccountEditFields key={user?.id} kind="password" user={user} />
              <SessionManagementPanel />
              <div
                className="
              mt-6 grid gap-6
            "
              >
                <div
                  className="
                flex flex-wrap
                items-center
                justify-between gap-4
              "
                >
                  <div>
                    <p
                      className="
                    text-sm font-semibold
                  "
                    >
                      현재 기기 로그아웃
                    </p>

                    <p
                      className="
                    mt-2 text-xs
                    text-fixops-muted
                  "
                    >
                      현재 로그인 세션만 종료합니다.
                    </p>
                  </div>

                  <Button
                    variant="secondary"
                    disabled={signingOut}
                    onClick={() => {
                      signOut().catch(console.error);
                    }}
                  >
                    로그아웃
                  </Button>
                </div>

                <div
                  className="
                border-t
                border-fixops-border
                pt-6
              "
                >
                  <div
                    className="
                  flex flex-wrap
                  items-center
                  justify-between gap-4
                "
                  >
                    <div>
                      <p
                        className="
                      text-sm font-semibold
                    "
                      >
                        모든 기기 로그아웃
                      </p>

                      <p
                        className="
                      mt-2 text-xs
                      text-fixops-muted
                    "
                      >
                        현재 계정의 모든 로그인 세션을 종료합니다.
                      </p>
                    </div>

                    <Button
                      variant="danger"
                      disabled={signingOut}
                      onClick={() => setConfirmLogoutAll(true)}
                    >
                      전체 로그아웃
                    </Button>
                  </div>
                </div>
              </div>
            </Card>
            <Card className="p-6">
              <h2 className="font-bold">계정 보안 안내</h2>

              <p
                className="
            mt-4 text-sm leading-6
            text-fixops-muted
          "
              >
                공용 PC 또는 사용하지 않는 기기의 로그인 세션을 종료하려면 모든
                기기 로그아웃 기능을 이용하세요.
              </p>
            </Card>
          </div>
        </ProfileTabPanel>
        <ProfileTabPanel tab="notification" active={tab}>
          <ProfileNotificationNotice />
        </ProfileTabPanel>
      </div>

      <Modal
        open={confirmLogoutAll}
        title="모든 기기 로그아웃"
        description="
          현재 계정으로 로그인된 모든 기기의
          세션을 종료합니다.
        "
        onClose={() => setConfirmLogoutAll(false)}
        footer={
          <>
            <Button
              variant="secondary"
              disabled={signingOut}
              onClick={() => setConfirmLogoutAll(false)}
            >
              취소
            </Button>

            <Button
              variant="danger"
              disabled={signingOut}
              onClick={async () => {
                try {
                  await signOutAll();
                } finally {
                  setConfirmLogoutAll(false);
                }
              }}
            >
              {signingOut ? "처리 중…" : "전체 로그아웃"}
            </Button>
          </>
        }
      >
        <Alert>
          현재 브라우저를 포함하여 로그인되어 있는 모든 기기에서 다시 로그인해야
          합니다.
        </Alert>
      </Modal>
    </>
  );
}
export function UnavailablePage({ title, description }) {
  return (
    <>
      <PageHeader
        title={title}
        description={
          description ||
          "해당 기능은 공통 디자인에 따라 준비되어 있으며 서버 API 연결 후 활성화됩니다."
        }
      />
      <Card className="p-8">
        <EmptyState
          title="서버 API 연동 대기"
          message="임의의 데이터나 저장 성공 메시지를 표시하지 않습니다."
        />
      </Card>
    </>
  );
}
