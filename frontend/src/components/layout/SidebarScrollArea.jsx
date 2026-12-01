import Icon from "../ui/Icon";
import { useCallback, useEffect, useRef, useState } from "react";

function ScrollIndicator({ direction, visible, onClick }) {
  const up = direction === -1;
  return (
    <button
      type="button"
      disabled={!visible}
      aria-hidden={!visible}
      tabIndex={visible ? 0 : -1}
      aria-label={up ? "메뉴 위로 스크롤" : "메뉴 아래로 스크롤"}
      onClick={onClick}
      className={`flex h-6 w-full shrink-0 items-center justify-center rounded-[9px] text-[#b2bed1] hover:bg-fixops-sidebar-active/60 ${visible ? "" : "invisible"}`}
    >
      <Icon name={up ? "chevron-up" : "chevron"} size={16} />
    </button>
  );
}

export default function SidebarScrollArea({ children, revealKey }) {
  const navRef = useRef(null);
  const contentRef = useRef(null);
  const [state, setState] = useState({ up: false, down: false });
  const update = useCallback(() => {
    const el = navRef.current;
    if (!el) return;
    const max = Math.max(0, el.scrollHeight - el.clientHeight);
    const next = { up: el.scrollTop > 2, down: max - el.scrollTop > 2 };
    setState((old) =>
      old.up === next.up && old.down === next.down ? old : next,
    );
  }, []);
  useEffect(() => {
    const el = navRef.current;
    const content = contentRef.current;
    if (!el || !content) return;
    const observer =
      typeof ResizeObserver === "function" ? new ResizeObserver(update) : null;
    observer?.observe(el);
    observer?.observe(content);
    window.addEventListener("resize", update);
    update();
    return () => {
      observer?.disconnect();
      window.removeEventListener("resize", update);
    };
  }, [update]);
  useEffect(() => {
    const el = navRef.current;
    if (!el) return;
    // 아코디언 높이 전환이 끝난 후 활성 링크가 보이도록 보정한다.
    const reveal = () => {
      const active = el.querySelector('[aria-current="page"]');
      if (active && !active.closest("[inert]")) {
        const area = el.getBoundingClientRect();
        const item = active.getBoundingClientRect();
        if (item.top < area.top) el.scrollTop += item.top - area.top;
        else if (item.bottom > area.bottom)
          el.scrollTop += item.bottom - area.bottom;
      }
      update();
    };
    const reduced = window.matchMedia(
      "(prefers-reduced-motion: reduce)",
    ).matches;
    const frame = requestAnimationFrame(reveal);
    const timer = reduced ? null : window.setTimeout(reveal, 280);
    const cancelReveal = () => {
      if (timer !== null) window.clearTimeout(timer);
    };
    el.addEventListener("wheel", cancelReveal, { passive: true });
    el.addEventListener("touchstart", cancelReveal, { passive: true });
    el.addEventListener("pointerdown", cancelReveal, { passive: true });
    return () => {
      cancelAnimationFrame(frame);
      cancelReveal();
      el.removeEventListener("wheel", cancelReveal);
      el.removeEventListener("touchstart", cancelReveal);
      el.removeEventListener("pointerdown", cancelReveal);
    };
  }, [revealKey, update]);
  function scroll(direction) {
    navRef.current?.scrollBy({
      top: direction * 150,
      behavior: window.matchMedia("(prefers-reduced-motion: reduce)").matches
        ? "instant"
        : "smooth",
    });
  }
  return (
    <div className="mt-6 flex min-h-0 flex-1 flex-col">
      <ScrollIndicator
        direction={-1}
        visible={state.up}
        onClick={() => scroll(-1)}
      />
      <nav
        ref={navRef}
        onScroll={update}
        aria-label="주요 메뉴"
        tabIndex={0}
        className="min-h-0 flex-1 overflow-y-auto overscroll-contain [scrollbar-width:none] [&::-webkit-scrollbar]:hidden"
      >
        <div ref={contentRef} className="grid gap-3">
          {children}
        </div>
      </nav>
      <ScrollIndicator
        direction={1}
        visible={state.down}
        onClick={() => scroll(1)}
      />
    </div>
  );
}
