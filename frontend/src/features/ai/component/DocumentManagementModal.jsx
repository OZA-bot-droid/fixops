import { useEffect, useId, useRef } from "react";
import RagDocumentPanel from "./RagDocumentPanel.jsx";
import { Button } from "../../../components/ui/index.jsx";
import Icon from "../../../components/ui/Icon.jsx";

export default function DocumentManagementModal({
  open,
  onClose,
  organizationId,
  complexId,
  organizationKind,
  role,
  canRead = false,
  canWrite = false,
}) {
  const titleId = useId();
  const dialogRef = useRef(null);
  const closeButtonRef = useRef(null);

  useEffect(() => {
    if (!open || !canRead) return;

    const previousFocus = document.activeElement;
    const previousOverflow = document.body.style.overflow;

    document.body.style.overflow = "hidden";
    closeButtonRef.current?.focus();

    function handleKeyDown(event) {
      if (event.defaultPrevented) return;

      const nestedDialog =
        dialogRef.current?.querySelector('[role="dialog"]');

      if (event.key === "Escape") {
        if (nestedDialog) return;

        event.preventDefault();
        onClose();
        return;
      }

      if (event.key !== "Tab") return;

      const dialog = nestedDialog ?? dialogRef.current;
      if (!dialog) return;

      const elements = Array.from(
        dialog.querySelectorAll(
          'button:not([disabled]), input:not([disabled]), ' +
          'select:not([disabled]), textarea:not([disabled]), ' +
          'a[href], [tabindex]:not([tabindex="-1"])'
        )
      ).filter((element) =>
        element.tabIndex >= 0 &&
        !element.closest('[inert], [aria-hidden="true"]') &&
        element.getClientRects().length > 0
      );

      if (elements.length === 0) {
        event.preventDefault();
        dialog.focus();
        return;
      }

      const first = elements[0];
      const last = elements[elements.length - 1];

      if (
        event.shiftKey &&
        (document.activeElement === first ||
          document.activeElement === dialog)
      ) {
        event.preventDefault();
        last.focus();
      } else if (
        !event.shiftKey &&
        (document.activeElement === last ||
          !dialog.contains(document.activeElement))
      ) {
        event.preventDefault();
        first.focus();
      }
    }

    document.addEventListener("keydown", handleKeyDown);

    return () => {
      document.removeEventListener("keydown", handleKeyDown);
      document.body.style.overflow = previousOverflow;

      if (previousFocus?.isConnected) {
        previousFocus.focus();
      }
    };
  }, [open, onClose, canRead]);

  if (!open || !canRead) return null;

  return (
    <div
      className="fixed inset-0 z-50 flex items-center justify-center bg-slate-900/40 p-2 sm:p-4"
      onMouseDown={(event) => {
        if (event.target === event.currentTarget) {
          onClose();
        }
      }}
    >
      <section
        ref={dialogRef}
        role="dialog"
        aria-modal="true"
        aria-labelledby={titleId}
        tabIndex={-1}
        className="flex h-[calc(100dvh-16px)] w-full max-w-[560px] flex-col overflow-hidden rounded-2xl bg-white shadow-2xl sm:h-[85dvh] sm:max-h-[800px]"
      >
        {/* Header */}
        <header className="flex shrink-0 items-start justify-between gap-2 px-4 pb-3 pt-4 sm:gap-4 sm:px-7 sm:pb-5 sm:pt-7">
          <div>
            <h2
              id={titleId}
              className="text-xl font-bold text-fixops-text"
            >
              PDF 문서 관리
            </h2>

            <p className="mt-2 text-xs text-fixops-muted">
              AI 점검에 사용할 설비 매뉴얼을 관리합니다.
            </p>
          </div>

          <Button variant="icon" size="icon"
            ref={closeButtonRef}
            type="button"
            onClick={onClose}
            aria-label="닫기"
          >
            <Icon name="close" size={20} />
          </Button>
        </header>

        {/* Content */}
        <div className="min-h-0 flex-1 overflow-y-auto overscroll-contain border-t border-fixops-border px-4 py-4 sm:px-7 sm:py-6">
          <RagDocumentPanel
            key={JSON.stringify([organizationId, complexId, organizationKind, role])}
            organizationId={organizationId}
            complexId={complexId}
            organizationKind={organizationKind}
            role={role}
            canRead={canRead}
            canWrite={canWrite}
          />
        </div>

        {/* Footer */}
        <footer className="flex shrink-0 justify-end border-t border-fixops-border px-4 py-3 sm:px-7 sm:py-5">
          <Button variant="secondary" size="md"
            type="button"
            onClick={onClose}
          >
            닫기
          </Button>
        </footer>
      </section>
    </div>
  );
}