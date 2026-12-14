import { useLayoutEffect, useRef } from "react";

// Only route pathname changes animate. Do not key/remount the outlet.
export default function PageTransition({ pathname, children, enabled = true }) {
  const element = useRef(null);
  const previous = useRef(pathname);

  useLayoutEffect(() => {
    const changed = previous.current !== pathname;
    previous.current = pathname;
    if (!changed || !enabled || !element.current?.animate) return;
    const preference = window.matchMedia?.("(prefers-reduced-motion: reduce)");
    if (preference?.matches) return;
    // Opacity only: no transform or retained animation fill that could alter
    // fixed positioning or stacking after the transition.
    const animation = element.current.animate(
      [
        { opacity: 0, transform: "translateY(12px)" },
        { opacity: 1, transform: "translateY(0)" },
      ],
      {
        duration: 350,
        easing: "cubic-bezier(0.16, 1, 0.3, 1)",
      },
    );
    const handlePreference = (event) => {
      if (event.matches) animation.cancel();
    };
    preference?.addEventListener?.("change", handlePreference);
    return () => {
      preference?.removeEventListener?.("change", handlePreference);
      animation.cancel();
    };
  }, [enabled, pathname]);

  return (
    <div ref={element} className="min-w-0">
      {children}
    </div>
  );
}
