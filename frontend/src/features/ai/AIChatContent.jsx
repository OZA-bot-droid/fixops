import { useAIChat } from "./AIChatProvider.jsx";
import { useCallback, useEffect, useMemo, useRef, useState } from "react";
import { createPortal } from "react-dom";
import Icon from "../../components/ui/Icon.jsx";
import RagSources from "./component/RagSources.jsx";
import { Button } from "../../components/ui/index.jsx";
import DocumentManagementModal from "./component/DocumentManagementModal.jsx";
import AssistantMessage from "./component/AssistantMessage.jsx";
import CopyAnswerButton from "./component/CopyAnswerButton.jsx";
import SuggestedQuestions from "./component/SuggestedQuestions.jsx";
import AIActionModal from "./component/AIActionModal.jsx";
import BookingConfirmationCard from "./component/BookingConfirmationCard.jsx";
import BookingConfirmationModal from "./component/BookingConfirmationModal.jsx";
import { bookingConfirmationApi } from "./api/bookingConfirmationApi.js";

export default function AIChatContent({ compact = false, visible = true }) {
  const {
    organizationId,
    complexId,
    activeOrganizationKind,
    activeRole,
    capabilities,
    conversations,
    conversationQuery,
    setConversationQuery,
    activeId,
    messages,
    requests,
    currentRequest,
    loadingHistory,
    loadingMessages,
    message,
    setMessage,
    sending,
    error,
    setError,
    managingConversation,
    streamContent,
    statusText,
    activeSending,
    selectConversation,
    startNewChat: resetChat,
    handleRenameConversation,
    handleDeleteConversation,
    handleSuggestedQuestion: applySuggestedQuestion,
    sendMessage,
    confirmBookingCard,
    prepareCancellationCard,
    dismissBookingCard,
    hasFailedMessage,
    discardFailedMessage,
  } = useAIChat();

  const [bookingScope, setBookingScope] = useState(null);
  const [bookingModal, setBookingModal] = useState(null);
  const bookingScopeKey = String(organizationId) + ":" + String(complexId) + ":" + activeRole;
  const bookingEnabled = capabilities.bookingHint && bookingScope === bookingScopeKey;
  useEffect(() => {
    setBookingScope(null);
    setBookingModal(null);
    if (!visible || !organizationId || !capabilities.bookingHint) return;
    const controller = new AbortController();
    bookingConfirmationApi.status(organizationId, controller.signal)
      .then((data) => {
        if (!controller.signal.aborted && data?.enabled === true) setBookingScope(bookingScopeKey);
      })
      .catch(() => {});
    return () => controller.abort();
  }, [visible, organizationId, complexId, activeRole, capabilities.bookingHint, bookingScopeKey]);

  const [documentModalOpen, setDocumentModalOpen] = useState(false);
  const closeDocumentModal = useCallback(() => setDocumentModalOpen(false), []);
  const [mobileHistoryOpen, setMobileHistoryOpen] = useState(false);

  // 패널이 닫히거나 표시 방식이 바뀌면 화면 전용 메뉴만 정리한다.
  useEffect(() => {
    setConversationMenu(null);
    setConversationAction(null);
    setDocumentModalOpen(false);
    setMobileHistoryOpen(false);
  }, [visible, compact]);

  // 문서 조회 권한이 없는 경우 문서 관리 Modal 닫기
  useEffect(() => {
    if (!capabilities.documentRead) {
      setDocumentModalOpen(false);
    }
  }, [capabilities.documentRead]);
  const normalizedQuery = conversationQuery
    .trim()
    .normalize("NFC")
    .toLocaleLowerCase("ko-KR");
  // 서버에서 권한 검증을 마친 현재 조직·단지의 목록만 제목으로 검색한다.
  const filteredConversations = useMemo(() => {
    if (!normalizedQuery) return conversations;
    return conversations.filter((conversation) =>
      String(conversation.title ?? "")
        .normalize("NFC")
        .toLocaleLowerCase("ko-KR")
        .includes(normalizedQuery),
    );
  }, [conversations, normalizedQuery]);
  const [conversationMenu, setConversationMenu] = useState(null);
  const [conversationAction, setConversationAction] = useState(null);
  const [chatAreaHeight, setChatAreaHeight] = useState(null);
  const [listScroll, setListScroll] = useState({ up: false, down: false });
  const [showBottomButton, setShowBottomButton] = useState(false);
  const stickToBottomRef = useRef(true);
  const chatAreaRef = useRef(null);
  const conversationListRef = useRef(null);
  const conversationMenuRef = useRef(null);
  const messagesRef = useRef(null);
  const textareaRef = useRef(null);
  useEffect(() => {
    if (!visible) return;

    const textarea = textareaRef.current;
    if (!textarea) return;

    textarea.style.height = "auto";

    const nextHeight = Math.min(textarea.scrollHeight, 180);

    textarea.style.height = `${nextHeight}px`;
    textarea.style.overflowY = textarea.scrollHeight > 180 ? "auto" : "hidden";
  }, [message, visible, compact]);

  // 조직 또는 단지 변경 시 열려 있던 메뉴를 닫음
  useEffect(() => {
    setConversationMenu(null);
  }, [organizationId, complexId]);

  // 메뉴 닫기 이벤트
  useEffect(() => {
    if (!conversationMenu) return;

    function handlePointerDown(event) {
      if (conversationMenuRef.current?.contains(event.target)) {
        return;
      }

      if (event.target.closest("[data-conversation-menu-trigger]")) {
        return;
      }

      setConversationMenu(null);
    }

    function handleKeyDown(event) {
      if (
        event.key === "Escape" &&
        !event.defaultPrevented &&
        !event.isComposing &&
        !event.repeat &&
        event.keyCode !== 229 &&
        !document.querySelector('[role="dialog"]')
      ) {
        event.preventDefault();
        setConversationMenu(null);
      }
    }

    // 화면이 이동하면 기존 위치 정보가 유효하지 않으므로 닫음
    function handleScroll() {
      setConversationMenu(null);
    }

    function handleResize() {
      setConversationMenu(null);
    }

    document.addEventListener("pointerdown", handlePointerDown);
    document.addEventListener("keydown", handleKeyDown);
    window.addEventListener("scroll", handleScroll, true);
    window.addEventListener("resize", handleResize);

    return () => {
      document.removeEventListener("pointerdown", handlePointerDown);
      document.removeEventListener("keydown", handleKeyDown);
      window.removeEventListener("scroll", handleScroll, true);
      window.removeEventListener("resize", handleResize);
    };
  }, [conversationMenu]);

  useEffect(() => {
    if (!visible || compact) return;

    const updateChatAreaHeight = () => {
      const area = chatAreaRef.current;
      if (!area) return;

      // 채팅 영역이 문서에서 시작하는 실제 위치
      const documentTop = area.getBoundingClientRect().top + window.scrollY;

      // AppLayout의 main 하단 여백도 계산
      const main = area.closest("main");

      const bottomPadding = main
        ? parseFloat(window.getComputedStyle(main).paddingBottom) || 0
        : 0;

      // 브라우저에서 실제 남은 높이
      const availableHeight = window.innerHeight - documentTop - bottomPadding;

      // 작은 화면에서는 최소 높이를 유지
      setChatAreaHeight(Math.max(480, Math.floor(availableHeight)));
    };

    updateChatAreaHeight();

    window.addEventListener("resize", updateChatAreaHeight);

    return () => {
      window.removeEventListener("resize", updateChatAreaHeight);
    };
  }, [visible, compact]);

  useEffect(() => {
    if (!visible) return;

    const element = conversationListRef.current;
    if (!element) return;

    const observer = new ResizeObserver(updateListScroll);
    observer.observe(element);

    // 목록 개수 변경도 반영
    updateListScroll();

    return () => observer.disconnect();
  }, [
    filteredConversations.length,
    normalizedQuery,
    chatAreaHeight,
    loadingHistory,
    mobileHistoryOpen,
    visible,
    compact,
  ]);

  function handleConversationQuery(value) {
    setConversationQuery(value);
    setConversationMenu(null);
    if (conversationListRef.current) conversationListRef.current.scrollTop = 0;
  }

  // 채팅방이 변경되면 새 채팅방의 끝을 보여준다.
  useEffect(() => {
    stickToBottomRef.current = true;
    setShowBottomButton(false);
  }, [activeId]);

  // 새 메시지가 추가되었을 때 사용자가 하단에 있었던
  // 경우에만 자동으로 아래로 이동한다.
  useEffect(() => {
    if (!visible) return;

    if (stickToBottomRef.current) {
      scrollMessagesToBottom("instant");
    } else {
      updateMessagesScroll();
    }
  }, [messages.length, sending, activeId, visible, compact]);

  useEffect(() => {
    if (visible && activeSending && stickToBottomRef.current) {
      scrollMessagesToBottom("instant");
    }
  }, [streamContent, activeSending, visible]);

  function updateMessagesScroll() {
    const element = messagesRef.current;
    if (!element) return;

    const distance =
      element.scrollHeight - element.scrollTop - element.clientHeight;

    const atBottom = distance <= 40;

    stickToBottomRef.current = atBottom;
    setShowBottomButton(!atBottom);
  }

  function scrollMessagesToBottom(behavior = "smooth") {
    const element = messagesRef.current;
    if (!element) return;

    stickToBottomRef.current = true;
    setShowBottomButton(false);

    element.scrollTo({
      top: element.scrollHeight,
      behavior,
    });
  }

  function updateListScroll() {
    const element = conversationListRef.current;
    if (!element) return;

    const maxScroll = Math.max(0, element.scrollHeight - element.clientHeight);

    const next = {
      up: element.scrollTop > 2,
      down: element.scrollTop < maxScroll - 2,
    };

    setListScroll((previous) =>
      previous.up === next.up && previous.down === next.down ? previous : next,
    );
  }

  function moveConversationList(direction) {
    conversationListRef.current?.scrollBy({
      top: direction * 180,
      behavior: "smooth",
    });
  }

  function toggleConversationMenu(event, conversationId) {
    if (conversationMenu?.id === conversationId) {
      setConversationMenu(null);
      return;
    }

    const rect = event.currentTarget.getBoundingClientRect();

    const menuWidth = 160;
    const menuHeight = 92;
    const margin = 8;
    const gap = 6;

    // 오른쪽 공간이 부족하면 왼쪽으로 표시
    const openLeft = window.innerWidth - rect.right < menuWidth + gap + margin;

    const left = openLeft
      ? Math.max(margin, rect.left - menuWidth - gap)
      : rect.right + gap;

    // 버튼의 위쪽을 기준으로 정렬
    // 화면 아래쪽에서는 메뉴가 잘리지 않도록 보정
    const top = Math.max(
      margin,
      Math.min(rect.top, window.innerHeight - menuHeight - margin),
    );

    setConversationMenu({
      id: conversationId,
      top,
      left,
    });
  }

  function startNewChat() {
    if (!resetChat()) return;
    handleConversationQuery("");
    textareaRef.current?.focus();
  }

  function handleSuggestedQuestion(question) {
    if (applySuggestedQuestion(question)) textareaRef.current?.focus();
  }

  async function handleSubmit(event) {
    event.preventDefault();
    return sendMessage(message);
  }

  function handleKeyDown(event) {
    if (
      event.key === "Enter" &&
      !event.shiftKey &&
      !event.nativeEvent.isComposing &&
      !window.matchMedia("(pointer: coarse)").matches
    ) {
      event.preventDefault();
      event.currentTarget.form?.requestSubmit();
    }
  }

  return (
    <section className={compact ? "flex h-full min-h-0 flex-col" : undefined}>
      {visible && conversationAction && (
        <AIActionModal
          key={`${conversationAction.action}-${conversationAction.conversation.id}`}
          action={conversationAction.action}
          target={conversationAction.conversation}
          onClose={() => setConversationAction(null)}
          onConfirm={(title) => {
            if (conversationAction.action === "rename") {
              return handleRenameConversation(
                conversationAction.conversation,
                title,
              );
            }

            return handleDeleteConversation(conversationAction.conversation.id);
          }}
        />
      )}

      <div
        ref={chatAreaRef}
        className={
          compact
            ? "flex min-h-0 min-w-0 flex-1 flex-col gap-2"
            : "grid min-w-0 grid-cols-1 gap-3 lg:gap-5 lg:h-[var(--chat-area-height)] lg:grid-cols-[285px_minmax(0,1fr)]"
        }
        style={{
          "--chat-area-height":
            chatAreaHeight === null
              ? "max(1000px, calc(100dvh - 270px))"
              : `${chatAreaHeight}px`,
        }}
      >
        {/* 대화 목록 */}
        <aside
          className={`flex min-h-0 min-w-0 flex-col overflow-hidden rounded-[14px] border border-fixops-border bg-white p-2 ${compact ? "shrink-0" : "lg:py-4 lg:h-full"}`}
        >
          <div className="flex items-center justify-between gap-2 px-2">
            <div className="flex min-w-0 items-center gap-1">
              <h2 className="text-[17px] font-bold">대화 목록</h2>
              <button
                type="button"
                aria-label={
                  mobileHistoryOpen ? "대화 목록 접기" : "대화 목록 펼치기"
                }
                aria-expanded={mobileHistoryOpen}
                aria-controls="ai-conversation-list"
                onClick={() => {
                  setConversationMenu(null);
                  setMobileHistoryOpen((open) => !open);
                }}
                className={`flex h-6 w-6 shrink-0 items-center justify-center rounded-lg text-fixops-muted hover:bg-slate-100 ${compact ? "" : "lg:hidden"}`}
              >
                <Icon
                  name="chevron-right"
                  size={18}
                  className={`transition-transform duration-250 ease-in-out motion-reduce:transition-none ${mobileHistoryOpen ? "rotate-90" : ""}`}
                />
              </button>
            </div>

            <Button
              variant="primary"
              size="sm"
              type="button"
              onClick={startNewChat}
              disabled={managingConversation || loadingHistory}
            >
              + 새 대화
            </Button>
          </div>

          <div
            id="ai-conversation-list"
            className={`${mobileHistoryOpen ? "flex" : "hidden"} min-h-0 flex-col ${compact ? "h-[min(50dvh,400px)]" : "h-[400px] lg:flex lg:h-auto lg:flex-1"}`}
          >
            <div className="shrink-0 px-2 pt-3">
              <div className="flex items-center gap-2 rounded-lg border border-fixops-border bg-white px-3 focus-within:border-fixops-primary forced-colors:focus-within:outline-2">
                <Icon name="search" size={16} className="text-fixops-muted" />
                <input
                  type="text"
                  aria-label="대화 제목 검색"
                  data-fixops-input="custom"
                  placeholder="대화 제목 검색"
                  value={conversationQuery}
                  maxLength={200}
                  disabled={loadingHistory}
                  onChange={(event) =>
                    handleConversationQuery(event.target.value)
                  }
                  onKeyDown={(event) => {
                    if (
                      event.key === "Escape" &&
                      !event.defaultPrevented &&
                      !event.nativeEvent.isComposing &&
                      !event.repeat &&
                      event.nativeEvent.keyCode !== 229 &&
                      conversationQuery &&
                      !conversationMenu
                    ) {
                      event.preventDefault();
                      handleConversationQuery("");
                    }
                  }}
                  className="h-10 min-w-0 flex-1 border-0 bg-transparent text-sm text-fixops-text !outline-none !ring-0 shadow-none placeholder:text-fixops-muted disabled:opacity-50"
                />
                {conversationQuery && (
                  <button
                    type="button"
                    aria-label="대화 검색어 지우기"
                    onClick={() => handleConversationQuery("")}
                    className="flex h-8 w-8 shrink-0 items-center justify-center rounded-md text-fixops-muted hover:bg-slate-100 focus-visible:outline-2 focus-visible:outline-fixops-primary"
                  >
                    <Icon name="close" size={14} />
                  </button>
                )}
              </div>
              {!loadingHistory && normalizedQuery && (
                <p role="status" className="mt-2 text-xs text-fixops-muted">
                  검색 결과 {filteredConversations.length}건
                </p>
              )}
            </div>

            <button
              type="button"
              aria-label="대화 목록 위로 이동"
              disabled={!listScroll.up}
              onClick={() => moveConversationList(-1)}
              className={`flex h-6 shrink-0 items-center justify-center rounded-lg text-fixops-muted hover:bg-slate-100 my-1 ${listScroll.up ? "" : "invisible"}
              `}
            >
              <Icon name="chevron-up" size={16} />
            </button>

            <div
              ref={conversationListRef}
              onScroll={updateListScroll}
              className="min-h-0 flex-1 overflow-y-auto overscroll-y-auto px-2 scrollbar-none [&::-webkit-scrollbar]:hidden"
            >
              <div className="flex flex-col gap-3">
                {loadingHistory && (
                  <p className="text-sm text-fixops-muted">
                    대화 목록을 불러오는 중...
                  </p>
                )}

                {!loadingHistory && conversations.length === 0 && (
                  <p className="text-sm text-fixops-muted">
                    저장된 대화가 없습니다. 첫 질문을 입력하면 대화가
                    시작됩니다.
                  </p>
                )}

                {!loadingHistory &&
                  conversations.length > 0 &&
                  filteredConversations.length === 0 && (
                    <p className="text-sm text-fixops-muted">
                      검색어와 일치하는 대화가 없습니다.
                    </p>
                  )}

                {!loadingHistory &&
                  filteredConversations.map((conversation) => (
                    <div
                      key={conversation.id}
                      className={`flex items-center rounded-lg ${
                        conversation.id === activeId
                          ? "bg-[#eaf1ff]"
                          : "bg-fixops-background hover:bg-[#eaf1ff]"
                      }`}
                    >
                      <button
                        type="button"
                        disabled={managingConversation}
                        onClick={() => {
                          if (activeId === conversation.id) return;
                          selectConversation(conversation.id);
                          setError("");
                        }}
                        className="min-h-12 min-w-0 flex-1 cursor-pointer truncate rounded-lg p-2 text-left text-sm"
                      >
                        {conversation.title}
                      </button>

                      <button
                        type="button"
                        data-conversation-menu-trigger
                        disabled={managingConversation || loadingHistory}
                        onClick={(event) => {
                          toggleConversationMenu(event, conversation.id);
                        }}
                        aria-label={`${conversation.title} 메뉴`}
                        aria-haspopup="menu"
                        aria-expanded={conversationMenu?.id === conversation.id}
                        className="
                          mr-2 flex h-11 w-11 shrink-0 cursor-pointer lg:h-8 lg:w-8
                          items-center justify-center
                          rounded-lg text-lg font-bold text-slate-500
                          transition-colors hover:bg-slate-200
                          hover:text-slate-800 disabled:opacity-40
                        "
                      >
                        <span aria-hidden="true">···</span>
                      </button>
                    </div>
                  ))}
              </div>
            </div>

            <button
              type="button"
              aria-label="대화 목록 아래로 이동"
              disabled={!listScroll.down}
              onClick={() => moveConversationList(1)}
              className={`
                flex h-6 shrink-0 items-center justify-center
                rounded-lg text-fixops-muted hover:bg-slate-100 my-1
                ${listScroll.down ? "" : "invisible"}
              `}
            >
              <Icon name="chevron" size={16} />
            </button>

            <div className="shrink-0 border-t border-fixops-border px-2 pt-4 pb-2">
              <p className="text-xs leading-relaxed text-fixops-muted">
                대화 내역은 서버에 저장되며 다시 로그인해도 유지됩니다.
              </p>
            </div>
          </div>
        </aside>

        {/* 채팅 패널 */}
        <div
          className={`flex min-h-0 min-w-0 flex-col overflow-hidden rounded-[14px] border border-fixops-border bg-white ${compact ? "flex-1" : "h-[max(360px,70dvh)] lg:h-full"}`}
        >
          <div className="flex shrink-0 flex-wrap items-center justify-between gap-3 border-b border-fixops-border py-2 px-4 sm:px-7 sm:py-5">
            <h2 className="text-[19px] font-bold">
              <Icon name="sparkles" className="inline-block mr-3" />
              <span>FixOps AI Assistant</span>
            </h2>

            {bookingEnabled && (
              <Button variant="secondary" disabled={sending} onClick={() => setBookingModal({})}>
                방문 예약
              </Button>
            )}
            {capabilities.documentRead && (
              <Button
                variant="secondary"
                onClick={() => setDocumentModalOpen(true)}
                disabled={!organizationId}
                title="문서 관리"
                aria-label="문서 관리"
                className="max-sm:px-3 border-0 sm:border"
              >
                <Icon name="file-search" className="sm:hidden" />
                <span className="hidden sm:inline">문서 관리</span>
              </Button>
            )}
          </div>

          {/* 메시지 영역 */}
          <div className="relative flex min-h-0 flex-1 flex-col">
            <div
              ref={messagesRef}
              onScroll={updateMessagesScroll}
              className="flex min-h-0 flex-1 flex-col gap-4 overflow-y-auto overscroll-y-auto px-3 py-4 sm:gap-6 sm:px-6 sm:py-6"
              role="log"
              aria-label="AI 채팅 메시지"
              aria-live="polite"
            >
              {loadingMessages && (
                <p className="text-sm text-fixops-muted">
                  이전 대화를 불러오는 중...
                </p>
              )}

              {capabilities.chat &&
                activeId === null &&
                messages.length === 0 &&
                !loadingHistory &&
                !loadingMessages &&
                !sending &&
                !managingConversation &&
                !error && (
                  <SuggestedQuestions
                    onSelect={handleSuggestedQuestion}
                    compact={compact}
                    role={activeRole}
                  />
                )}

              {messages.map((item) => (
                <div
                  key={item.id}
                  className={`max-w-[95%] sm:max-w-[85%] min-w-0 whitespace-pre-wrap break-words rounded-[13px] px-3 py-3 sm:px-5 sm:py-5 text-[14px] leading-7 ${
                    item.role === "user"
                      ? "ml-auto bg-[#eaf1ff]"
                      : "mr-auto bg-fixops-background"
                  }`}
                >
                  <div>
                    {item.role === "assistant" ? (
                      <AssistantMessage content={item.content} />
                    ) : (
                      item.content
                    )}
                  </div>

                  {/* 서버가 재전송 불가능하다고 명시한 오류에 대해서는 재전송 버튼을 표시하지 않음 */}
                  {item.failed && (
                    <>
                      <p className="mt-2 text-xs text-red-600">
                        응답을 정상적으로 받지 못했습니다.
                      </p>

                      <div className="mt-2 flex flex-wrap gap-2">
                        {item.retryable !== false && (
                          <button
                            type="button"
                            disabled={
                              sending ||
                              managingConversation ||
                              loadingHistory ||
                              loadingMessages
                            }
                            onClick={() =>
                              sendMessage(item.content, item.id)
                            }
                            className="
                              inline-flex cursor-pointer items-center
                              rounded-md border border-fixops-border
                              bg-white px-2.5 py-1
                              text-xs font-semibold text-fixops-primary
                              transition-colors hover:bg-fixops-background
                              disabled:cursor-not-allowed disabled:opacity-50
                            "
                          >
                            다시 전송
                          </button>
                        )}

                        <button
                          type="button"
                          disabled={
                            sending ||
                            managingConversation ||
                            loadingHistory ||
                            loadingMessages
                          }
                          onClick={() =>
                            discardFailedMessage(item.id)
                          }
                          className="
                            inline-flex cursor-pointer items-center
                            rounded-md border border-fixops-border
                            bg-white px-2.5 py-1
                            text-xs font-semibold text-fixops-muted
                            transition-colors hover:bg-fixops-background
                            disabled:cursor-not-allowed disabled:opacity-50
                          "
                          title="실패한 메시지 표시만 제거합니다."
                        >
                          제거
                        </button>
                      </div>
                    </>
                  )}

                  {item.role === "assistant" && (
                    <>
                      {visible && bookingEnabled && item.bookingCard && (
                        <BookingConfirmationCard
                          card={item.bookingCard}
                          onConfirm={() => confirmBookingCard(item.id)}
                          onPrepareCancellation={(reason) => prepareCancellationCard(item.id, reason)}
                          onDismiss={() => dismissBookingCard(item.id)}
                        />
                      )}
                      <RagSources sources={item.sources} />
                      <CopyAnswerButton content={item.content} createdAt={item.created_at} />
                    </>
                  )}
                </div>
              ))}

              {activeSending && (
                <div className="mr-auto min-w-0 max-w-[95%] whitespace-pre-wrap break-words rounded-[13px] bg-fixops-background px-3 py-3 sm:max-w-[85%] sm:px-5 sm:py-4 text-sm text-fixops-text">
                  {streamContent || <span role="status">{statusText}</span>}
                </div>
              )}
            </div>

            {showBottomButton && (
              <button
                type="button"
                onClick={() => scrollMessagesToBottom()}
                aria-label="최신 메시지로 이동"
                className="
                  absolute bottom-4 left-1/2 z-10
                  flex h-9 w-9 -translate-x-1/2
                  items-center justify-center
                  rounded-full border border-fixops-border
                  bg-white text-fixops-text shadow-md
                  transition hover:bg-slate-100
                "
              >
                <span aria-hidden="true" className="text-lg">
                  ↓
                </span>
              </button>
            )}
          </div>

          {/* 오류 */}
          {(error || currentRequest?.error) && (
            <div
              role="alert"
              className="mx-3 mb-3 break-words rounded-lg border border-red-200 bg-red-50 px-4 py-3 text-sm text-red-700"
            >
              {error || currentRequest?.error}
            </div>
          )}

          {/* 입력창 */}
          <form
            onSubmit={handleSubmit}
            className="
              mx-4 mb-4 flex shrink-0 items-center gap-2
              rounded-[22px] border border-fixops-border
              bg-fixops-background p-2 shadow-sm
              transition-colors
              focus-within:border-fixops-primary
              sm:mx-6 sm:mb-6
            "
          >
            <textarea
              ref={textareaRef}
              value={message}
              onChange={(event) => setMessage(event.target.value)}
              onKeyDown={handleKeyDown}
              maxLength={4000}
              rows={1}
              placeholder={
                hasFailedMessage
                  ? "실패한 메시지를 먼저 처리해 주세요."
                  : "무엇이든 질문해보세요..."
              }
              aria-label="AI에게 질문"
              aria-busy={sending}
              className="
                min-h-[42px] min-w-0 flex-1 resize-none
                !border-0 bg-transparent
                px-3 py-2.5 text-base leading-6 sm:text-[14px]
                text-fixops-text
                !outline-none !ring-0 shadow-none
                focus:!border-0 focus:!outline-none
                focus:!ring-0 focus:shadow-none
                focus-visible:!outline-none
                placeholder:text-fixops-muted
              "
            />

            <button
              type="submit"
              disabled={
                sending ||
                managingConversation ||
                loadingHistory ||
                loadingMessages ||
                hasFailedMessage ||
                !message.trim()
              }
              className="
                flex h-11 shrink-0 items-center justify-center sm:h-10
                rounded-full bg-fixops-primary px-5
                text-xs font-bold text-white
                hover:bg-fixops-primary-hover
                disabled:cursor-not-allowed
                disabled:opacity-50
              "
            >
              {sending ? "전송 중" : "전송"}
            </button>
          </form>
        </div>

        {visible && bookingEnabled && bookingModal && (
          <BookingConfirmationModal
            key={bookingScopeKey}
            organizationId={organizationId}
            complexId={complexId}
            initial={bookingModal}
            onClose={() => setBookingModal(null)}
          />
        )}
        <DocumentManagementModal
          open={visible && documentModalOpen && capabilities.documentRead}
          onClose={closeDocumentModal}
          organizationId={organizationId}
          complexId={complexId}
          organizationKind={activeOrganizationKind}
          role={activeRole}
          canRead={capabilities.documentRead}
          canWrite={capabilities.documentWrite}
        />
      </div>

      {visible &&
        conversationMenu &&
        createPortal(
          <div
            ref={conversationMenuRef}
            role="menu"
            aria-label="대화 관리"
            className="fixed z-100 w-40 overflow-hidden rounded-xl border border-slate-200 bg-white p-1 shadow-lg"
            style={{
              top: conversationMenu.top,
              left: conversationMenu.left,
            }}
          >
            <button
              type="button"
              role="menuitem"
              className="flex w-full items-center rounded-lg px-3 py-2 text-left text-sm text-slate-700 hover:bg-slate-100"
              onClick={() => {
                const conversation = conversations.find(
                  (item) => item.id === conversationMenu.id,
                );

                setConversationMenu(null);

                if (conversation) {
                  setConversationAction({
                    action: "rename",
                    conversation,
                  });
                }
              }}
            >
              제목 수정
            </button>

            <button
              type="button"
              role="menuitem"
              disabled={requests[String(conversationMenu.id)]?.sending === true}
              title={
                requests[String(conversationMenu.id)]?.sending
                  ? "응답 생성이 끝난 후 삭제할 수 있습니다."
                  : undefined
              }
              className="flex w-full items-center rounded-lg px-3 py-2 text-left text-sm text-red-600 hover:bg-red-50 disabled:cursor-not-allowed disabled:opacity-40"
              onClick={() => {
                const conversation = conversations.find(
                  (item) => item.id === conversationMenu.id,
                );

                setConversationMenu(null);

                if (conversation) {
                  setConversationAction({
                    action: "delete",
                    conversation,
                  });
                }
              }}
            >
              삭제
            </button>
          </div>,
          document.body,
        )}
    </section>
  );
}
