import { useEffect, useId } from "react";
import SelectField from "./SelectField";
export { default as CustomSelect } from "./CustomSelect";
import { buttonBase, buttonVariants, buttonSizes } from "./buttonStyles";
export { default as LinkButton } from "./LinkButton";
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
  const classes = `fixops-field-control h-[46px] w-full rounded-[9px] border bg-white px-4 text-[13px] text-fixops-text outline-none transition placeholder:text-fixops-muted focus:border-fixops-primary focus:ring-2 focus:ring-blue-100 ${error ? "border-fixops-danger" : "border-fixops-border"} ${className}`;
  // fixops-v61: keep validation semantics consistent across native fields.
  const invalid = !!error || props["aria-invalid"] === true || props["aria-invalid"] === "true";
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
export function StatusBadge({ status }) {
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
      {Object.hasOwn(names, status) ? names[status] : (typeof status === "string" && status ? status : "—")}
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
export function Modal({ open, onClose, title, description, children, footer }) {
  useEffect(() => {
    if (!open) return;
    const onKey = (e) => {
      if (e.key === "Escape") onClose?.();
    };
    window.addEventListener("keydown", onKey);
    return () => window.removeEventListener("keydown", onKey);
  }, [open, onClose]);
  if (!open) return null;
  return (
    <div
      role="presentation"
      className="fixops-modal-overlay fixed inset-0 z-50 grid place-items-center bg-slate-900/55 p-4"
      onMouseDown={(e) => {
        if (e.target === e.currentTarget) onClose?.();
      }}
    >
      <section
        role="dialog"
        aria-modal="true"
        aria-label={title}
        className="fixops-modal-dialog w-full max-w-[640px] rounded-2xl bg-white p-7 shadow-2xl"
      >
        <header className="flex items-start justify-between gap-3">
          <div>
            <h2 className="text-xl font-bold">{title}</h2>
            {description && (
              <p className="mt-2 text-sm text-fixops-muted">{description}</p>
            )}
          </div>
          <button
            type="button"
            onClick={onClose}
            aria-label="닫기"
            className="text-2xl text-fixops-muted"
          >
            ×
          </button>
        </header>
        <div className="my-5 border-t border-fixops-border" />
        {children}
        {footer && (
          <div className="fixops-modal-footer mt-6 flex justify-end gap-2 border-t border-fixops-border pt-5">
            {footer}
          </div>
        )}
      </section>
    </div>
  );
}
