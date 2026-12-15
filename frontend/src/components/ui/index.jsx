import { useEffect, useId, useRef, useState } from "react";
import useModalPresence from "./useModalPresence";
import useDialogLifecycle from "./useDialogLifecycle";
import SelectField from "./SelectField";
import Icon from "./Icon";
export { default as CustomSelect } from "./CustomSelect";
import { buttonBase, buttonVariants, buttonSizes } from "./buttonStyles";
export { default as LinkButton } from "./LinkButton";
export { default as Icon } from "./Icon";
export { default as AuthBackButton } from "./AuthBackButton";
export function Button({
  variant = "primary",
  size = "md",
  className = "",
  type = "button",
  ...props
}) {
  return (
    <button
      type={type}
      className={`${buttonBase} ${buttonVariants[variant] ?? buttonVariants.primary} ${buttonSizes[size] ?? buttonSizes.md} ${className}`}
      {...props}
    />
  );
}
export function Card({ children, className = "", ...props }) {
  return (
    <section
      className={`fixops-card rounded-2xl border border-fixops-border bg-white ${className}`}
      {...props}
    >
      {children}
    </section>
  );
}
export function Field({
  label,
  as = "input",
  hint,
  error,
  className = "",
  id: givenId,
  ...props
}) {
  const internalId = useId();
  const id = givenId || internalId;
  const [passwordVisible, setPasswordVisible] = useState(false);

  const isPassword = as === "input" && props.type === "password";

  useEffect(() => {
    setPasswordVisible(false);
  }, [props.type, props.disabled, props.readOnly]);
  const classes = `fixops-field-control fixops-input-control h-[46px] w-full px-4 text-[13px] placeholder:text-fixops-muted ${className}`;
  // fixops-v61: keep validation semantics consistent across native fields.
  const invalid =
    !!error ||
    props["aria-invalid"] === true ||
    props["aria-invalid"] === "true";
  const describedBy =
    [props["aria-describedby"], hint && `${id}-hint`, error && `${id}-error`]
      .filter(Boolean)
      .join(" ") || undefined;
  return (
    <div className="grid min-w-0 gap-2">
      <label htmlFor={id} className="text-[13px] font-semibold">
        {label}
      </label>
      {as === "select" ? (
        <SelectField
          {...props}
          id={id}
          label={label}
          className={className}
          nativeClassName={classes}
          invalid={
            !!error ||
            props["aria-invalid"] === true ||
            props["aria-invalid"] === "true"
          }
          describedBy={describedBy}
        />
      ) : as === "textarea" ? (
        <textarea
          id={id}
          className={`${classes} min-h-28 py-3`}
          {...props}
          aria-describedby={describedBy}
          aria-invalid={invalid || undefined}
        />
      ) : isPassword ? (
        <div className="relative min-w-0">
          <input
            id={id}
            {...props}
            type={passwordVisible ? "text" : "password"}
            className={`${classes} pr-14!`}
            aria-describedby={describedBy}
            aria-invalid={invalid || undefined}
          />

          <Button
            type="button"
            variant="icon"
            size="icon"
            disabled={props.disabled || props.readOnly}
            className="
        absolute right-1 top-1/2
        size-10! -translate-y-1/2
        rounded-[9px]
        focus-visible:outline-2
        focus-visible:outline-fixops-primary
      "
            onClick={() => setPasswordVisible((v) => !v)}
            aria-label={passwordVisible ? "비밀번호 숨기기" : "비밀번호 표시"}
            aria-controls={id}
          >
            <Icon name={passwordVisible ? "eye-off" : "eye"} size={20} />
          </Button>
        </div>
      ) : (
        <input
          id={id}
          className={classes}
          {...props}
          aria-describedby={describedBy}
          aria-invalid={invalid || undefined}
        />
      )}
      {hint && (
        <p id={`${id}-hint`} className="text-xs text-fixops-muted">
          {hint}
        </p>
      )}
      {error && (
        <p
          id={`${id}-error`}
          className="text-xs text-fixops-danger"
          role="alert"
        >
          {error}
        </p>
      )}
    </div>
  );
}
const tones = {
  PENDING_VERIFICATION: "bg-blue-50 text-blue-700",
  PENDING_REVIEW: "bg-amber-50 text-amber-700",
  PENDING_APPROVAL: "bg-amber-50 text-amber-700",
  MANUAL_REVIEW: "bg-amber-50 text-amber-700",
  VERIFIED: "bg-emerald-50 text-emerald-700",
  ENDED: "bg-slate-100 text-slate-600",
  REVOKED: "bg-slate-100 text-slate-600",
  INVALID: "bg-red-50 text-red-700",
  PREVIEW: "bg-blue-50 text-blue-700",
  COMPLETE: "bg-emerald-50 text-emerald-700",
  PENDING: "bg-amber-50 text-amber-700",
  APPROVED: "bg-emerald-50 text-emerald-700",
  REJECTED: "bg-red-50 text-red-700",
  ACTIVE: "bg-emerald-50 text-emerald-700",
  INACTIVE: "bg-slate-100 text-slate-600",
  REPORTED: "bg-blue-50 text-blue-700",
  ASSIGNED: "bg-indigo-50 text-indigo-700",
  IN_PROGRESS: "bg-amber-50 text-amber-700",
  COMPLETED: "bg-emerald-50 text-emerald-800",
  CANCELLED: "bg-slate-100 text-slate-600",
  COUNTER_PROPOSED: "bg-amber-50 text-amber-700",
  CONFIRMED: "bg-emerald-50 text-emerald-800",
  EXPIRED: "bg-slate-100 text-slate-600",
  ACCEPTED: "bg-emerald-50 text-emerald-800",
  SUPERSEDED: "bg-slate-100 text-slate-600",
  MOVED_OUT: "bg-slate-100 text-slate-600",
};
export function StatusBadge({ status, label }) {
  const names = {
    PENDING_VERIFICATION: "연락처 인증 대기",
    PENDING_REVIEW: "심사 대기",
    PENDING_APPROVAL: "승인 대기",
    MANUAL_REVIEW: "수동 심사",
    VERIFIED: "검증 완료",
    ENDED: "관리 종료",
    REVOKED: "권한 회수",
    NONE: "권한 없음",
    INVALID: "검증 실패",
    PREVIEW: "확정 대기",
    COMPLETE: "반영 완료",
    STAGING: "검증 중",
    PENDING: "승인 대기",
    APPROVED: "승인 완료",
    REJECTED: "반려",
    ACTIVE: "활성",
    INACTIVE: "비활성",
    REPORTED: "접수",
    ASSIGNED: "배정 완료",
    IN_PROGRESS: "작업 중",
    COMPLETED: "완료",
    CANCELLED: "취소",
    COUNTER_PROPOSED: "대체 제안",
    CONFIRMED: "확정",
    EXPIRED: "만료",
    ACCEPTED: "수락",
    SUPERSEDED: "대체됨",
    MOVED_OUT: "퇴거",
  };
  return (
    <span
      className={`inline-flex rounded-full px-3 py-1 text-xs font-semibold ${Object.hasOwn(tones, status) ? tones[status] : "bg-slate-100 text-slate-700"}`}
    >
      {label ??
        (Object.hasOwn(names, status)
          ? names[status]
          : typeof status === "string" && status
            ? status
            : "—")}
    </span>
  );
}
export function Alert({ children, tone = "info" }) {
  const style = {
    info: "bg-blue-50 text-blue-800 border-blue-100",
    success: "bg-emerald-50 text-emerald-800 border-emerald-100",
    error: "bg-red-50 text-red-800 border-red-100",
    warning: "bg-amber-50 text-amber-900 border-amber-200",
  };
  return (
    <div
      role={tone === "error" ? "alert" : "status"}
      className={`rounded-xl border px-4 py-3 text-[13px] ${Object.hasOwn(style, tone) ? style[tone] : style.info}`}
    >
      {children}
    </div>
  );
}
export function EmptyState({ title = "표시할 데이터가 없습니다.", message }) {
  return (
    <div className="py-16 text-center">
      <p className="font-semibold text-fixops-text">{title}</p>
      {message && <p className="mt-2 text-sm text-fixops-muted">{message}</p>}
    </div>
  );
}
export function ModalCloseButton({ onClose, disabled = false }) {
  return (
    <Button
      variant="icon"
      size="icon"
      type="button"
      className="fixops-modal-close"
      onClick={onClose}
      disabled={disabled}
      aria-label="닫기"
    >
      <Icon name="close" size={20} />
    </Button>
  );
}
export function Modal({
  open,
  onClose,
  onExited,
  title,
  description,
  children,
  footer,
  size = "default",
  dialogClassName = "",
  contentClassName = "",
}) {
  const { present, state, finish } = useModalPresence(open);
  const dialogRef = useDialogLifecycle(open, onClose);
  const wasOpen = useRef(false);
  useEffect(() => {
    if (open) wasOpen.current = true;
    else if (!present && wasOpen.current) {
      wasOpen.current = false;
      onExited?.();
    }
  }, [onExited, open, present]);
  if (!present) return null;
  return (
    <div
      role="presentation"
      data-modal-motion={state}
      onAnimationEnd={finish}
      className="fixops-modal-overlay fixed inset-0 z-50 grid place-items-center bg-slate-900/55 p-4"
      onMouseDown={(e) => {
        if (open && e.target === e.currentTarget) onClose?.();
      }}
    >
      <section
        ref={dialogRef}
        inert={!open}
        aria-hidden={!open ? true : undefined}
        tabIndex={-1}
        role="dialog"
        aria-modal="true"
        aria-label={title}
        className={`fixops-modal-dialog ${size === "wide" ? "fixops-modal-dialog-wide w-full max-w-5xl" : "w-full max-w-[640px]"} rounded-2xl bg-white p-7 shadow-2xl ${dialogClassName}`}
      >
        <header className="fixops-modal-header">
          <div className="fixops-modal-heading">
            <h2 className="text-xl font-bold">{title}</h2>
            {description && (
              <p className="mt-2 text-sm text-fixops-muted">{description}</p>
            )}
          </div>
          <ModalCloseButton onClose={onClose} disabled={!open} />
        </header>
        <div className="my-5 border-t border-fixops-border" />
        {contentClassName ? (
          <div className={contentClassName}>{children}</div>
        ) : (
          children
        )}
        {footer && (
          <div className="fixops-modal-footer mt-6 flex justify-end gap-2 border-t border-fixops-border pt-5">
            {footer}
          </div>
        )}
      </section>
    </div>
  );
}
