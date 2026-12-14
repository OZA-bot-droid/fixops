import useModalPresence from "../../../components/ui/useModalPresence.js";
import { useId } from "react";
import { createPortal } from "react-dom";
import useDialogLifecycle from "../../../components/ui/useDialogLifecycle.js";
import RagDocumentPanel from "./RagDocumentPanel.jsx";
import { Button, ModalCloseButton } from "../../../components/ui/index.jsx";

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
  const {present,state,finish}=useModalPresence(open && canRead);
  const dialogRef = useDialogLifecycle(open && canRead, onClose);

  if (!present || !canRead) return null;

  return createPortal(
    <div
      data-modal-motion={state}
      onAnimationEnd={finish}
      className="fixops-motion-overlay fixed inset-0 z-50 flex items-center justify-center bg-slate-900/40 p-2 sm:p-4"
      onMouseDown={(event) => {
        if (open && event.target === event.currentTarget) {
          onClose();
        }
      }}
    >
      <section
        ref={dialogRef}
        inert={!open}
        role="dialog"
        aria-modal="true"
        aria-labelledby={titleId}
        tabIndex={-1}
        className="fixops-motion-dialog flex h-[calc(100dvh-16px)] w-full max-w-[560px] flex-col overflow-hidden rounded-2xl bg-white shadow-2xl sm:h-[85dvh] sm:max-h-[800px]"
      >
        {/* Header */}
        <header className="fixops-modal-header shrink-0 px-4 pb-3 pt-4 sm:px-7 sm:pb-5 sm:pt-7">
          <div className="fixops-modal-heading">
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

          <ModalCloseButton onClose={onClose} disabled={!open} />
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
    </div>,
    document.body,
  );
}