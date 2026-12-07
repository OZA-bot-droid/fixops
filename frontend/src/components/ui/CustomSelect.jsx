import { useEffect, useId, useLayoutEffect, useRef, useState } from "react";
import { createPortal } from "react-dom";
import Icon from "./Icon";
import { selectStyles } from "./selectStyles";

// Controlled, single-value presentation component. Form behavior lives in SelectField.
export default function CustomSelect({
  id: givenId,
  label = "항목",
  options = [],
  value,
  onValueChange,
  variant = "default",
  searchable = false,
  placeholder = "선택",
  emptyMessage = "선택 가능한 항목이 없습니다.",
  icon,
  onRefresh,
  loading = false,
  error = "",
  invalid = false,
  required = false,
  disabled = false,
  className = "",
  describedBy,
  triggerRef,
  "aria-label": ariaLabel,
  "aria-labelledby": labelledBy,
}) {
  const generatedId = useId();
  const id = givenId || generatedId;
  const styles = selectStyles[variant] || selectStyles.default;
  const context = variant === "context";
  const root = useRef(null),
    localTrigger = useRef(null),
    popup = useRef(null);
  const search = useRef(null),
    list = useRef(null),
    refresh = useRef(null);
  const [open, setOpen] = useState(false);
  const [mounted, setMounted] = useState(false);
  const [shown, setShown] = useState(false);
  const [query, setQuery] = useState("");
  const [active, setActive] = useState(-1);
  const [position, setPosition] = useState(null);
  const [portalHost, setPortalHost] = useState(null);
  const typeahead = useRef({ text: "", time: 0 });
  const normalizedValue = String(value ?? "");
  const selected = options.find((o) => String(o.value) === normalizedValue);
  const filtered = options.filter((o) =>
    `${o.label} ${o.description ?? ""}`
      .toLocaleLowerCase()
      .includes(query.trim().toLocaleLowerCase()),
  );
  const available = filtered
    .map((o, i) => (o.disabled ? -1 : i))
    .filter((i) => i >= 0);
  const unavailable = disabled || (!onRefresh && (loading || !!error));
  const listId = `${id}-listbox`,
    panelId = `${id}-popup`;

  function close(restore = false) {
    setOpen(false);
    if (restore) localTrigger.current?.focus({ preventScroll: true });
  }
  function show(fromEnd = false) {
    if (unavailable) return;
    setQuery("");
    const indices = options
      .map((o, i) => (o.disabled ? -1 : i))
      .filter((i) => i >= 0);
    const selectedIndex = options.findIndex(
      (o) => !o.disabled && String(o.value) === normalizedValue,
    );
    setActive(
      selectedIndex >= 0
        ? selectedIndex
        : ((fromEnd ? indices.at(-1) : indices[0]) ?? -1),
    );
    setPortalHost(
      root.current?.closest('[role="dialog"][aria-modal="true"]') ||
        document.body,
    );
    setPosition(null);
    setMounted(true);
    setOpen(true);
  }
  function commit(option) {
    if (!option || option.disabled || unavailable || loading || error) return;
    if (onValueChange?.(String(option.value)) !== false) close(true);
  }
  useEffect(() => {
    if (unavailable) setOpen(false);
  }, [unavailable]);
  useLayoutEffect(() => {
    if (!mounted) return;
    if (open) {
      const frame = requestAnimationFrame(() => setShown(true));
      return () => cancelAnimationFrame(frame);
    }
    setShown(false);
    const timeout = setTimeout(() => {
      setMounted(false);
      setPosition(null);
    }, 170);
    return () => clearTimeout(timeout);
  }, [open, mounted]);
  useLayoutEffect(() => {
    if (!open || !mounted || !portalHost) return;
    function place() {
      const trigger = localTrigger.current;
      if (!trigger || !popup.current) return;
      const rect = trigger.getBoundingClientRect();
      const vv = window.visualViewport;
      const leftEdge = vv?.offsetLeft ?? 0,
        topEdge = vv?.offsetTop ?? 0;
      const viewportWidth = vv?.width ?? document.documentElement.clientWidth;
      const viewportHeight =
        vv?.height ?? document.documentElement.clientHeight;
      const rightEdge = leftEdge + viewportWidth,
        bottomEdge = topEdge + viewportHeight;
      if (
        rect.bottom < topEdge ||
        rect.top > bottomEdge ||
        rect.right < leftEdge ||
        rect.left > rightEdge
      ) {
        close();
        return;
      }
      const margin = 8,
        gap = 6;
      const width = Math.min(
        Math.max(rect.width, context ? 280 : 0),
        Math.max(0, viewportWidth - margin * 2),
      );
      const left = Math.max(
        leftEdge + margin,
        Math.min(rect.left, rightEdge - margin - width),
      );
      const below = Math.max(0, bottomEdge - rect.bottom - gap - margin);
      const above = Math.max(0, rect.top - topEdge - gap - margin);
      const chrome =
        popup.current.scrollHeight - (list.current?.clientHeight ?? 0);
      const desired =
        chrome + Math.min(list.current?.scrollHeight ?? 0, styles.maxHeight);
      const up = below < desired && above > below;
      const space = up ? above : below;
      // On extremely short screens use the available viewport, rather than clipping every option.
      const overlay = space < 112;
      const maxHeight = Math.max(
        0,
        overlay ? viewportHeight - margin * 2 : space,
      );
      const next = {
        left,
        width,
        maxHeight,
        up: up && !overlay,
        top: overlay ? topEdge + margin : up ? undefined : rect.bottom + gap,
        bottom:
          !overlay && up ? window.innerHeight - rect.top + gap : undefined,
      };
      setPosition((old) =>
        old && Object.keys(next).every((k) => old[k] === next[k]) ? old : next,
      );
    }
    place();
    const observer =
      typeof ResizeObserver !== "undefined" ? new ResizeObserver(place) : null;
    observer?.observe(localTrigger.current);
    observer?.observe(popup.current);
    window.addEventListener("resize", place);
    window.addEventListener("scroll", place, true);
    window.visualViewport?.addEventListener("resize", place);
    window.visualViewport?.addEventListener("scroll", place);
    return () => {
      observer?.disconnect();
      window.removeEventListener("resize", place);
      window.removeEventListener("scroll", place, true);
      window.visualViewport?.removeEventListener("resize", place);
      window.visualViewport?.removeEventListener("scroll", place);
    };
  }, [open, mounted, portalHost, context, styles.maxHeight]);
  useEffect(() => {
    if (!open) return;
    const outside = (e) => {
      if (
        !root.current?.contains(e.target) &&
        !popup.current?.contains(e.target)
      )
        close();
    };
    document.addEventListener("pointerdown", outside);
    document.addEventListener("focusin", outside);
    return () => {
      document.removeEventListener("pointerdown", outside);
      document.removeEventListener("focusin", outside);
    };
  }, [open]);
  const ready = !!position;
  useEffect(() => {
    if (open && ready && shown)
      (searchable ? search.current : list.current)?.focus({
        preventScroll: true,
      });
  }, [open, ready, shown, searchable]);
  useEffect(() => {
    if (open && shown && active >= 0) {
      const el = list.current?.children[active];
      if (el?.getAttribute("role") === "option") {
        const parent = list.current;
        const a = el.getBoundingClientRect(),
          b = parent.getBoundingClientRect();
        if (a.top < b.top) parent.scrollTop -= b.top - a.top;
        else if (a.bottom > b.bottom) parent.scrollTop += a.bottom - b.bottom;
      }
    }
  }, [open, shown, active]);
  useEffect(() => {
    if (open && !available.includes(active)) setActive(available[0] ?? -1);
  }, [open, active, available.join(",")]);

  function handleKey(e) {
    if (e.nativeEvent?.isComposing || e.keyCode === 229) return;
    if (!open) {
      if (["ArrowDown", "ArrowUp"].includes(e.key)) {
        e.preventDefault();
        show(e.key === "ArrowUp");
      }
      return;
    }
    if (e.key === "Escape") {
      e.preventDefault();
      e.stopPropagation();
      close(true);
      return;
    }
    if (e.key === "Tab") {
      const stops = [refresh.current, search.current, list.current].filter(
        (el) => el && !el.disabled,
      );
      const index = stops.indexOf(document.activeElement);
      const next = index + (e.shiftKey ? -1 : 1);
      if (index >= 0 && stops[next]) {
        e.preventDefault();
        stops[next].focus();
      } else if (index === -1 && !e.shiftKey && stops.length) {
        e.preventDefault();
        stops[0].focus();
      } else {
        close(true);
      } // normal Tab traversal resumes from the trigger
      return;
    }
    const typing = e.target === search.current;
    if (e.target === localTrigger.current && ["Enter", " "].includes(e.key))
      return;
    if (
      e.target === refresh.current &&
      !["ArrowDown", "ArrowUp"].includes(e.key)
    )
      return;
    if (typing && ["Home", "End", " "].includes(e.key)) return;
    if (["ArrowDown", "ArrowUp", "Home", "End"].includes(e.key)) {
      e.preventDefault();
      if (!available.length) return;
      const index = available.indexOf(active);
      const next =
        e.key === "Home"
          ? available[0]
          : e.key === "End"
            ? available.at(-1)
            : e.key === "ArrowDown"
              ? available[Math.min(index + 1, available.length - 1)]
              : available[
                  index < 0 ? available.length - 1 : Math.max(index - 1, 0)
                ];
      setActive(next);
      list.current?.focus({ preventScroll: true });
    } else if (
      e.key === "Enter" ||
      (e.key === " " && e.target === list.current)
    ) {
      e.preventDefault();
      commit(filtered[active]);
    } else if (
      !typing &&
      e.target === list.current &&
      e.key.length === 1 &&
      !e.ctrlKey &&
      !e.metaKey &&
      !e.altKey
    ) {
      const now = Date.now();
      const prefix =
        (now - typeahead.current.time < 700 ? typeahead.current.text : "") +
        e.key.toLocaleLowerCase();
      typeahead.current = { text: prefix, time: now };
      const match = available.find((i) =>
        String(filtered[i].label).toLocaleLowerCase().startsWith(prefix),
      );
      if (match != null) {
        e.preventDefault();
        setActive(match);
      }
    }
  }
  const display = error
    ? "조회 실패"
    : loading && !(context && normalizedValue && selected)
      ? "조회 중…"
      : (selected?.label ?? placeholder);
  const popupStyle = position
    ? {
        left: position.left,
        width: position.width,
        top: position.top,
        bottom: position.bottom,
        maxHeight: position.maxHeight,
        transformOrigin: position.up ? "bottom" : "top",
      }
    : { left: 0, top: 0, visibility: "hidden" };
  return (
    <div ref={root} className="relative min-w-0 w-full">
      <button
        id={id}
        ref={(node) => {
          localTrigger.current = node;
          if (triggerRef) triggerRef.current = node;
        }}
        type="button"
        disabled={unavailable}
        aria-label={
          labelledBy ? undefined : ariaLabel || `${label}: ${display}`
        }
        aria-labelledby={labelledBy}
        aria-describedby={describedBy}
        aria-busy={loading || undefined}
        aria-haspopup="dialog"
        aria-expanded={open}
        aria-controls={mounted ? panelId : undefined}
        aria-invalid={invalid || !!error || undefined}
        onClick={() => (open ? close(true) : show())}
        onKeyDown={handleKey}
        className={`flex w-full min-w-0 items-center gap-2 rounded-[9px] border bg-white text-left text-fixops-text transition-colors duration-150 hover:bg-fixops-background focus-visible:border-fixops-primary disabled:cursor-not-allowed disabled:opacity-50 motion-reduce:transition-none ${styles.trigger} ${invalid || error ? "border-fixops-danger" : open ? "border-fixops-primary ring-2 ring-fixops-primary/10" : "border-fixops-border"} ${className}`}
      >
        {context && (
          <span className="flex h-8 w-8 shrink-0 items-center justify-center rounded-md bg-fixops-background text-fixops-primary">
            <Icon name={selected?.icon || icon} size={18} />
          </span>
        )}
        <span className="min-w-0 flex-1">
          {context && (
            <span className="block text-[11px] leading-4 text-fixops-muted">
              {label}
            </span>
          )}
          <span
            title={String(display)}
            className={`block truncate ${context ? "font-semibold leading-5" : ""}`}
          >
            {display}
          </span>
        </span>
        <Icon
          name="chevron"
          size={variant === "compact" ? 14 : 16}
          className={`text-fixops-muted transition-transform duration-150 motion-reduce:transition-none ${open ? "rotate-180" : ""}`}
        />
      </button>
      {mounted &&
        portalHost &&
        createPortal(
          <div
            ref={popup}
            id={panelId}
            role="dialog"
            aria-label={`${label} 선택`}
            aria-hidden={!open}
            inert={!open}
            onKeyDown={handleKey}
            style={popupStyle}
            className={`fixed z-[70] flex min-w-0 flex-col overflow-y-auto overscroll-contain rounded-xl border border-fixops-border bg-white p-2 text-fixops-text shadow-lg transition-[opacity,translate] duration-150 ease-out motion-reduce:transition-none ${open && shown ? "translate-y-0 opacity-100" : `${position?.up ? "translate-y-1" : "-translate-y-1"} opacity-0 pointer-events-none`}`}
          >
            {(context || onRefresh) && (
              <div className="flex shrink-0 items-center justify-between gap-2 px-2 py-1">
                <span className="text-[13px] font-semibold">{label} 변경</span>
                {onRefresh && (
                  <button
                    ref={refresh}
                    type="button"
                    aria-disabled={loading}
                    onClick={() => {
                      if (!loading) onRefresh();
                    }}
                    aria-label={`${label} 목록 다시 조회`}
                    title="다시 조회"
                    className="flex h-8 w-8 items-center justify-center rounded-md text-fixops-muted hover:bg-fixops-background hover:text-fixops-primary"
                  >
                    <Icon
                      name="refresh"
                      size={16}
                      className={
                        loading ? "animate-spin motion-reduce:animate-none" : ""
                      }
                    />
                  </button>
                )}
              </div>
            )}
            {searchable && (
              <div className="relative my-1 shrink-0">
                <Icon
                  name="search"
                  size={16}
                  className="pointer-events-none absolute left-3 top-3 text-fixops-muted"
                />
                <input
                  ref={search}
                  type="search"
                  aria-label={`${label} 검색`}
                  aria-controls={listId}
                  placeholder={`${label} 검색`}
                  value={query}
                  onChange={(e) => {
                    setQuery(e.target.value);
                    setActive(-1);
                  }}
                  className="h-10 w-full rounded-[9px] border border-fixops-border bg-white pl-9 pr-3 text-[13px] placeholder:text-fixops-muted focus:border-fixops-primary"
                />
              </div>
            )}
            {error && (
              <p
                role="alert"
                className="break-words px-2 py-2 text-xs text-fixops-danger"
              >
                {String(error)}
              </p>
            )}
            {loading && (
              <p role="status" className="p-3 text-[13px] text-fixops-muted">
                조회 중…
              </p>
            )}
            <div
              ref={list}
              id={listId}
              role="listbox"
              aria-label={label}
              aria-required={required || undefined}
              aria-activedescendant={
                active >= 0 && !loading && !error && filtered[active]
                  ? `${listId}-${active}`
                  : undefined
              }
              tabIndex={0}
              style={{ maxHeight: styles.maxHeight }}
              className="min-h-0 overflow-y-auto overscroll-contain rounded-md"
            >
              {!loading &&
                !error &&
                filtered.map((o, i) => {
                  const checked = String(o.value) === normalizedValue;
                  return (
                    <div
                      key={`${o.value}-${i}`}
                      id={`${listId}-${i}`}
                      role="option"
                      aria-selected={checked}
                      aria-disabled={!!o.disabled}
                      onMouseDown={(e) => e.preventDefault()}
                      onClick={() => commit(o)}
                      className={`flex w-full items-center gap-2 rounded-[9px] px-3 py-2 text-left ${styles.option} ${o.disabled ? "cursor-not-allowed opacity-50" : "cursor-pointer hover:bg-fixops-background"} ${checked ? "bg-fixops-primary/10 text-fixops-primary font-medium" : "text-fixops-text"} ${active === i && !o.disabled ? "ring-1 ring-inset ring-fixops-primary/40" : ""}`}
                    >
                      {(o.icon || context) && (
                        <Icon
                          name={o.icon || icon}
                          size={16}
                          className="text-fixops-muted"
                        />
                      )}
                      <span className="min-w-0 flex-1 break-words">
                        {o.label}
                        {o.description && (
                          <span className="block text-[11px] font-normal text-fixops-muted">
                            {o.description}
                          </span>
                        )}
                      </span>
                      {checked && <Icon name="check" size={16} />}
                    </div>
                  );
                })}
            </div>
            {!loading && !error && !filtered.length && (
              <p
                role="status"
                className="p-3 text-center text-xs text-fixops-muted"
              >
                {query.trim() ? "검색 결과가 없습니다." : emptyMessage}
              </p>
            )}
            {context && (
              <p className="mt-2 shrink-0 border-t border-fixops-border px-2 pt-2 text-[11px] text-fixops-muted">
                {options.filter((o) => String(o.value) !== "").length}개 항목
              </p>
            )}
          </div>,
          portalHost,
        )}
    </div>
  );
}
