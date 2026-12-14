import { useEffect, useLayoutEffect, useRef, useState } from "react";
import { Link } from "react-router-dom";
import Icon from "../../components/ui/Icon.jsx";
import AIChatContent from "./AIChatContent.jsx";
import AIChatProvider from "./AIChatProvider.jsx";

const MIN_WIDTH = 320;
const MAX_WIDTH = 720;
const PANEL_WIDTH = 460;
const HANDLE_WIDTH = 36;
const MOBILE_QUERY = "(max-width: 639px)";

function clampWidth(value) {
  const maxWidth = Math.min(MAX_WIDTH, window.innerWidth - HANDLE_WIDTH);
  return Math.min(maxWidth, Math.max(MIN_WIDTH, value));
}

function useMobileDrawer() {
  const [mobile, setMobile] = useState(
    () => window.matchMedia(MOBILE_QUERY).matches,
  );

  useEffect(() => {
    const query = window.matchMedia(MOBILE_QUERY);
    const update = () => setMobile(query.matches);
    update();
    query.addEventListener("change", update);
    return () => query.removeEventListener("change", update);
  }, []);

  return mobile;
}

// 페이지 전환과 Drawer 닫기에서 채팅 컴포넌트를 Unmount하지 않는다.
export default function AIChatDrawer({ fullPage }) {
  const mobile = useMobileDrawer();
  const [open, setOpen] = useState(false);
  const [started, setStarted] = useState(fullPage);
  const [width, setWidth] = useState(PANEL_WIDTH);
  const [resizing, setResizing] = useState(false);
  const resizeRef = useRef(null);
  const toggleRef = useRef(null);
  const closeRef = useRef(null);
  const previousFullPage = useRef(fullPage);
  const fullPageChanged = previousFullPage.current !== fullPage;
  const visible = fullPage || open;

  // AI 전체 페이지와 패널 모드 사이를 이동할 때만 자동 닫힘 전환을 건너뛴다.
  useLayoutEffect(() => {
    previousFullPage.current = fullPage;
  }, [fullPage]);

  // 모바일은 전체 화면을 사용하고, 데스크톱만 손잡이 공간을 확보한다.
  const panelWidth = mobile
    ? "100%"
    : `min(${width}px, calc(100vw - ${HANDLE_WIDTH}px))`;
  const handleOffset = open ? panelWidth : "0px";

  useEffect(() => {
    if (fullPage) {
      setStarted(true);
      setOpen(false);
    }
  }, [fullPage]);

  useEffect(() => {
    if (fullPage || mobile || !open) {
      resizeRef.current = null;
      setResizing(false);
    }
  }, [fullPage, mobile, open]);

  useEffect(() => {
    if (open && !fullPage) closeRef.current?.focus();
  }, [open, fullPage]);

  useEffect(() => {
    if (!open || fullPage) return;

    function handleEscape(event) {
      if (
        event.key !== "Escape" ||
        event.defaultPrevented ||
        event.isComposing ||
        event.keyCode === 229 ||
        event.repeat
      ) {
        return;
      }

      // 열린 모달이나 메뉴의 Escape 처리를 우선한다.
      const overlays = document.querySelectorAll('[role="dialog"], [role="menu"]');
      if (Array.from(overlays).some((element) =>
        !element.closest('[inert], [aria-hidden="true"]') &&
        element.getClientRects().length > 0 &&
        window.getComputedStyle(element).visibility === "visible"
      )) {
        return;
      }

      event.preventDefault();
      closeDrawer();
    }

    window.addEventListener("keydown", handleEscape);

    return () => {
      window.removeEventListener("keydown", handleEscape);
    };
  }, [open, fullPage]);

  function openDrawer() {
    setStarted(true);
    setOpen(true);
  }

  function closeDrawer() {
    setOpen(false);
    requestAnimationFrame(() => toggleRef.current?.focus());
  }

  // 왼쪽 경계선에서만 너비 조절을 허용한다.
  function startResize(event) {
    if (!event.isPrimary || event.button !== 0 || resizeRef.current) return;
    resizeRef.current = {
      pointerId: event.pointerId,
      startX: event.clientX,
      startWidth:
        event.currentTarget.parentElement.getBoundingClientRect().width,
    };
    event.currentTarget.setPointerCapture(event.pointerId);
    setResizing(true);
    event.preventDefault();
  }

  function resize(event) {
    const drag = resizeRef.current;
    if (drag?.pointerId !== event.pointerId) return;
    setWidth(clampWidth(drag.startWidth + drag.startX - event.clientX));
  }

  function stopResize(event) {
    if (resizeRef.current?.pointerId !== event.pointerId) return;
    resizeRef.current = null;
    setResizing(false);
  }

  return (
    <>
      {!fullPage && !(mobile && open) && (
        <button
          ref={toggleRef}
          type="button"
          aria-label={open ? "AI 채팅 닫기" : "AI 채팅 열기"}
          aria-expanded={open}
          aria-controls="fixops-ai-chat-drawer"
          title={open ? "AI 채팅 닫기" : "AI 채팅 열기"}
          onClick={open ? closeDrawer : openDrawer}
          style={{
            right: handleOffset,
            maxWidth: `calc(100vw - ${handleOffset})`,
          }}
          className={`
            group fixed top-1/2 z-[45]
            flex h-12 w-9 -translate-y-1/2
            select-none items-center gap-3
            overflow-hidden rounded-l-xl
            bg-fixops-primary pl-2
            text-sm font-semibold text-white shadow-lg
            hover:bg-fixops-primary-hover
            ${fullPageChanged || resizing ? "transition-none" : "transition-[right,width,background-color,max-width] duration-300 ease-out"}
            motion-reduce:transition-none
            ${open ? "" : "hover:w-36"}
          `}
        >
          <Icon name="sparkles" size={20} />
          {!open && (
            <span className="whitespace-nowrap opacity-0 transition-opacity duration-200 group-hover:opacity-100 motion-reduce:transition-none">
              AI 점검센터
            </span>
          )}
        </button>
      )}

      <div
        id="fixops-ai-chat-drawer"
        role={fullPage ? undefined : "complementary"}
        aria-label={fullPage ? undefined : "AI 채팅 패널"}
        aria-hidden={!visible || undefined}
        inert={!visible}
        className={
          fullPage
            ? "min-w-0"
            : `
              fixed inset-y-0 right-0 z-40
              flex flex-col border-l border-fixops-border bg-fixops-background
              motion-reduce:transition-none
              ${fullPageChanged || resizing ? "transition-none" : "transition-transform duration-300 ease-out"}
              ${visible ? "shadow-2xl" : ""}
              ${visible ? "" : "pointer-events-none"}
            `
        }
        style={
          fullPage
            ? undefined
            : {
                width: panelWidth,
                transform: open ? "translateX(0)" : "translateX(100%)",
              }
        }
      >
        {!fullPage && open && !mobile && (
          <div
            role="separator"
            aria-label="AI 패널 너비 조절"
            aria-orientation="vertical"
            aria-valuemin={MIN_WIDTH}
            aria-valuemax={Math.min(
              MAX_WIDTH,
              window.innerWidth - HANDLE_WIDTH,
            )}
            aria-valuenow={clampWidth(width)}
            tabIndex={0}
            className="absolute inset-y-0 left-0 z-10 w-2 cursor-col-resize touch-none hover:bg-fixops-primary/30 focus-visible:bg-fixops-primary/30"
            onPointerDown={startResize}
            onPointerMove={resize}
            onPointerUp={stopResize}
            onPointerCancel={stopResize}
            onLostPointerCapture={stopResize}
            onKeyDown={(event) => {
              if (!["ArrowLeft", "ArrowRight"].includes(event.key)) return;
              event.preventDefault();
              setWidth((previous) =>
                clampWidth(
                  clampWidth(previous) + (event.key === "ArrowLeft" ? 24 : -24),
                ),
              );
            }}
          />
        )}
        {!fullPage && (
          <header className="flex shrink-0 items-center justify-between gap-2 border-b border-fixops-border bg-white px-4 py-3">
            <h2 className="flex min-w-0 flex-1 items-center gap-2 text-base font-bold">
              <Icon name="sparkles" className="text-fixops-primary" />
              AI 점검센터
            </h2>
            <div className="flex items-center gap-2">
              <Link
                to="/ai"
                className="rounded-lg px-3 py-2 text-sm text-fixops-muted hover:bg-fixops-background"
              >
                전체 화면
              </Link>
              <button
                ref={closeRef}
                type="button"
                aria-label="AI 패널 닫기"
                onClick={closeDrawer}
                className="flex size-10 items-center justify-center rounded-lg text-fixops-muted hover:bg-fixops-background"
              >
                <Icon name="close" />
              </button>
            </div>
          </header>
        )}
        <div className={fullPage ? "min-w-0" : "min-h-0 min-w-0 flex-1 p-2"}>
          {(started || visible) && (
            <AIChatProvider>
              <AIChatContent compact={!fullPage} visible={visible} />
            </AIChatProvider>
          )}
        </div>
      </div>
    </>
  );
}
