import { useLayoutEffect, useRef } from "react";
import { activateDialog } from "./modalLifecycle.mjs";
export default function useDialogLifecycle(open, onClose) {
  const dialogRef = useRef(null);
  const closeRef = useRef(onClose);
  // Render-time snapshot is read-only and precedes React's commit/autofocus.
  const activeBeforeCommit = typeof document !== "undefined" ? document.activeElement : null;
  useLayoutEffect(() => { closeRef.current = onClose; }, [onClose]);
  useLayoutEffect(() => {
    if (!open || !dialogRef.current) return;
    return activateDialog(dialogRef.current, () => closeRef.current?.(), activeBeforeCommit);
  }, [open]);
  return dialogRef;
}
