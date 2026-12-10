import { createContext, useCallback, useContext, useEffect, useMemo, useRef, useState } from "react";
import { createPortal } from "react-dom";
import { addToast, removeToast, TOAST_DURATION } from "./toastPolicy.mjs";

import { createToastCorrelation } from "./toastCorrelation.mjs";

const ToastContext = createContext(null);
const styles = {
  success: ["border-emerald-200 bg-emerald-50 text-emerald-900", "완료", "✓"],
  info: ["border-blue-200 bg-blue-50 text-blue-900", "안내", "ⓘ"],
  warning: ["border-amber-200 bg-amber-50 text-amber-900", "주의", "!"],
  error: ["border-red-200 bg-red-50 text-red-900", "오류", "!"],
};
function ToastItem({ item, dismiss }) {
  const [hovered, setHovered] = useState(false);
  const [focused, setFocused] = useState(false);
  const duration = TOAST_DURATION[item.tone];
  useEffect(() => {
    if (duration == null || hovered || focused) return;
    const timer = window.setTimeout(() => dismiss(item.id), duration);
    return () => window.clearTimeout(timer);
  }, [duration, hovered, focused, item.id, dismiss]);
  const [style, label, symbol] = styles[item.tone];
  return (
    <div className={`pointer-events-auto flex min-w-0 items-start gap-3 rounded-xl border p-3 shadow-lg ${style}`}
      onMouseEnter={() => setHovered(true)} onMouseLeave={() => setHovered(false)}
      onFocusCapture={() => setFocused(true)} onBlurCapture={e => { if (!e.currentTarget.contains(e.relatedTarget)) setFocused(false); }}>
      <span aria-hidden="true" className="mt-1 shrink-0 font-bold">{symbol}</span>
      <div className="min-w-0 flex-1 break-words text-sm" role={item.announce ? (item.tone === "error" || item.tone === "warning" ? "alert" : "status") : undefined}>
        <p className="font-semibold">{label}</p><p className="mt-1">{item.message}</p>
      </div>
      <button type="button" aria-label={`${label} 알림 닫기`} className="inline-flex size-11 shrink-0 items-center justify-center rounded-lg hover:bg-black/5" onClick={() => dismiss(item.id)}>×</button>
    </div>
  );
}
export function ToastProvider({ children }) {
  const [items, setItems] = useState([]);
  const sequence = useRef(0);
  const mounted = useRef(false);
  useEffect(() => { mounted.current = true; return () => { mounted.current = false; }; }, []);
  const correlation = useRef(null);
  if (!correlation.current) correlation.current = createToastCorrelation();
  const dismiss = useCallback(id => setItems(old => removeToast(old, id)), []);
  const notify = useCallback((message, options = {}) => {
    if (!mounted.current || typeof message !== "string" || !message.trim() || !correlation.current(options.correlationKey)) return;
    const candidate = { id: ++sequence.current, message, tone: options.tone, announce: options.announce };
    setItems(old => addToast(old, candidate));
  }, []);
  const value = useMemo(() => ({ notify, dismiss }), [notify, dismiss]);
  return <ToastContext.Provider value={value}>
    {children}
    {items.length > 0 && createPortal(
      <div aria-label="업무 처리 알림" className="pointer-events-none fixed inset-x-3 bottom-[max(1rem,env(safe-area-inset-bottom))] z-[60] mx-auto grid max-h-[45dvh] max-w-md gap-2 overflow-y-auto overscroll-contain sm:inset-x-6">
        {items.map(item => <ToastItem key={item.id} item={item} dismiss={dismiss} />)}
      </div>, document.body)}
  </ToastContext.Provider>;
}
export function useToast() {
  const value = useContext(ToastContext);
  if (!value) throw new Error("useToast requires ToastProvider");
  return value;
}
