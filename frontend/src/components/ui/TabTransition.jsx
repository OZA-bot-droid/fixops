import { useLayoutEffect, useRef } from "react";

// Relative top avoids a transformed containing block for fixed-position controls.
export const TAB_MOTION = { duration: 250, easing: "cubic-bezier(0.16, 1, 0.3, 1)", distance: 8 };
export function useTabMotion(value, enabled = true) {
  const ref = useRef(null);
  const previous = useRef(value);
  useLayoutEffect(() => {
    const changed = !Object.is(previous.current, value);
    previous.current = value;
    const node = ref.current;
    if (!enabled || !changed || !node?.animate) return;
    const preference = window.matchMedia?.("(prefers-reduced-motion: reduce)");
    if (preference?.matches) return;
    const animation = node.animate([
      { opacity: 0, top: `${TAB_MOTION.distance}px` },
      { opacity: 1, top: "0px" },
    ], { duration: TAB_MOTION.duration, easing: TAB_MOTION.easing, fill: "none" });
    const stop = event => { if (event.matches) animation.cancel(); };
    preference?.addEventListener?.("change", stop);
    return () => {
      preference?.removeEventListener?.("change", stop);
      animation.cancel();
    };
  }, [value, enabled]);
  return ref;
}

export default function TabTransition({ value, enabled = true, className = "", children }) {
  const ref = useTabMotion(value, enabled);
  return <div ref={ref} className={`relative min-w-0 ${className}`}>{children}</div>;
}
