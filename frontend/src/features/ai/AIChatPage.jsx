import { useToast } from "../../components/ui/ToastProvider";
import { aiCapabilities } from "./aiPermissionPolicy.mjs";
import { useEffect, useRef, useState } from "react";
import { PageHeader } from "../../components/layout/AppLayout";
import Icon from "../../components/ui/Icon";
import RagSources from "./RagSources";
import {
  startConversationStream,
  fetchConversations,
  fetchConversationDetail,
  sendConversationMessageStream,
  deleteConversation,
  renameConversation,
} from "./conversationApi";
import { Button } from "../../components/ui/index";
import { useOrganization } from "../member/OrganizationProvider";
import DocumentManagementModal from "./DocumentManagementModal";
import { explainError } from "../../api/errors";
import { createPortal } from "react-dom";
import ConversationActionModal from "./ConversationActionModal";

function getAIChatErrorMessage(error) {
  const code = error?.code ?? error?.response?.data?.error?.code ?? error?.message;
  const streamMessages = {
    REQUEST_IN_PROGRESS: "기존 요청이 아직 처리 중입니다. 잠시 후 다시 시도해 주세요.",
    IDEMPOTENCY_KEY_REUSE: "요청 키와 메시지가 일치하지 않습니다.",
    CHAT_CONFLICT: "대화 상태가 변경되었습니다. 대화 내역을 확인해 주세요.",
    STREAM_IDLE_TIMEOUT: "서버 응답이 지연되어 연결을 종료했습니다.",
    STREAM_TOTAL_TIMEOUT: "응답 제한 시간을 초과했습니다.",
    STREAM_INCOMPLETE: "답변 완료 전에 연결이 종료되었습니다.",
    AI_TIMEOUT: "AI 응답 시간이 초과되었습니다.",
    DEPENDENCY_UNAVAILABLE: "연결된 서비스를 일시적으로 사용할 수 없습니다.",
    RATE_LIMITED: "요청 제한에 도달했습니다. 잠시 후 다시 시도해 주세요.",
    ACCESS_DENIED: "대화에 접근할 권한이 없습니다.",
    UNAUTHENTICATED: "인증이 만료되었습니다. 로그인 상태를 확인해 주세요.",
    INVALID_REQUEST: "요청 내용을 확인해 주세요.",
    RESOURCE_NOT_FOUND: "대화를 찾을 수 없습니다.",
  };
  if (Object.hasOwn(streamMessages, code)) return streamMessages[code];

  if (code === "AI_PROVIDER_UNAVAILABLE") {
    return "AI 응답 서비스를 일시적으로 사용할 수 없습니다.";
  }

  if (code === "DATABASE_POOL_UNAVAILABLE") {
    return "데이터베이스 연결이 일시적으로 부족합니다.";
  }

  if (code === "MCP_CONNECTION_UNAVAILABLE") {
    return "업무 정보 조회 서비스를 일시적으로 사용할 수 없습니다.";
  }

  return explainError(error);
}

export default function AIChatPage() {
  const { activeOrganizationId, activeComplexId, activeRole } = useOrganization();
  return <ScopedAIChatPage key={JSON.stringify([activeOrganizationId, activeComplexId, activeRole])} />;
}

function ScopedAIChatPage() {
  const { notify } = useToast();
  const toastMounted = useRef(false);
  useEffect(() => { toastMounted.current = true; return () => { toastMounted.current = false; }; }, []);
  const {
    activeOrganizationId, // Header에서 선택한 조직 ID
    activeComplexId, // 선택한 단지 ID. 없으면 null
    activeOrganizationKind, // FACTORY 또는 BUILDING
    activeRole, // 현재 조직에서의 사용자 역할
    hasAdminPermission, adminPermissionsLoading, adminPermissionsError,
  } = useOrganization();

  const organizationId = activeOrganizationId;
  const complexId = activeComplexId;
  const capabilities = aiCapabilities({activeRole,activeOrganizationId,activeOrganizationKind,activeComplexId,hasAdminPermission,adminPermissionsLoading,adminPermissionsError});

  const [documentModalOpen, setDocumentModalOpen] = useState(false);
  useEffect(() => { if (!capabilities.documentRead) setDocumentModalOpen(false); }, [capabilities.documentRead]);
  const [conversations, setConversations] = useState([]);
  const [activeId, setActiveId] = useState(null);
  const [historyMessages, setMessages] = useState([]);
  const [requests, setRequests] = useState({});
  const requestsRef = useRef({});
  const activeKey = String(activeId ?? "draft");
  const currentRequest = requests[activeKey];
  const messages = currentRequest?.messages ?? historyMessages;
  function updateRequest(key, update) {
    const next = { ...requestsRef.current, [key]: update(requestsRef.current[key]) };
    requestsRef.current = next;
    setRequests(next);
  }
  function clearRequest(key) {
    const next = { ...requestsRef.current };
    delete next[key];
    requestsRef.current = next;
    setRequests(next);
  }
  const [loadingHistory, setLoadingHistory] = useState(true);
  const [loadingMessages, setLoadingMessages] = useState(false);
  const [message, setMessage] = useState("");
  const [sending, setSending] = useState(false);
  const [error, setError] = useState("");
  const [managingConversation, setManagingConversation] = useState(false); // 생성 및 삭제 중 화면 버튼 상태에 반영
  const [conversationMenu, setConversationMenu] = useState(null);
  const [conversationAction, setConversationAction] = useState(null);
  const [chatAreaHeight, setChatAreaHeight] = useState(null);
  const [listScroll, setListScroll] = useState({ up: false, down: false });
  const [showBottomButton, setShowBottomButton] = useState(false);
  const streamContent = currentRequest?.streamContent ?? "";
  const statusText = currentRequest?.statusText ?? "AI가 응답을 생성하고 있습니다...";
  const activeSending = currentRequest?.sending === true;

  const stickToBottomRef = useRef(true);
  const chatAreaRef = useRef(null);
  const conversationListRef = useRef(null);
  const conversationMenuRef = useRef(null);
  const messagesRef = useRef(null);
  const textareaRef = useRef(null);
  const streamControllerRef = useRef(null);
  useEffect(() => () => {
    streamControllerRef.current?.abort(new Error("CHAT_SCOPE_CHANGED"));
  }, []);
  const sendingRef = useRef(false); // 중복 요청 방지
  const managingRef = useRef(false); // 새 대화 생성 및 삭제의 중복 실행을 즉시 차단
  const skipInitialLoadRef = useRef(null); // 첫 메시지 전송으로 방금 생성된 대화방은 기존 메시지 조회를 생략해 임시 메시지가 사라지지 않도록 한다.
  const activeIdRef = useRef(null);
  function selectConversation(id) {
    activeIdRef.current = id;
    setActiveId(id);
  }

  const activeConversation = conversations.find(
    (conversation) => conversation.id === activeId,
  );

  useEffect(() => {
    let cancelled = false;

    async function loadHistory() {
      setLoadingHistory(true);
      setConversations([]);
      selectConversation(null);
      setMessages([]);

      try {
        const data = await fetchConversations({
          organizationId: Number(organizationId),
          complexId,
        });

        if (cancelled) return;

        setConversations(data);
      } catch (err) {
        if (!cancelled) {
          setError(explainError(err));
        }
      } finally {
        if (!cancelled) setLoadingHistory(false);
      }
    }

    if (Number(organizationId) > 0) {
      loadHistory();
    } else {
      setConversations([]);
      selectConversation(null);
      setMessages([]);
      setLoadingHistory(false);
    }

    return () => {
      cancelled = true;
    };
  }, [organizationId, complexId]);

  useEffect(() => {
    if (!activeId) {
      setMessages([]);
      setLoadingMessages(false);
      return;
    }

    const key = String(activeId);
    if (requestsRef.current[key]?.sending || requestsRef.current[key]?.messages.some((item) => item.failed)) {
      setLoadingMessages(false);
      return;
    }
    // 첫 메시지를 보내기 위해 방금 생성한 대화방이면
    // 서버 조회로 임시 사용자 메시지를 덮어쓰지 않는다.
    if (skipInitialLoadRef.current === activeId) {
      skipInitialLoadRef.current = null;
      setLoadingMessages(false);
      return;
    }

    // API 요청 취소 및 오래된 응답 방지
    // 오래된 응답이 React 상태를 변경하는 것을 방지하는 데 도움
    const controller = new AbortController();
    async function loadMessages() {
      setLoadingMessages(true);
      setMessages([]);

      try {
        const detail = await fetchConversationDetail({
          organizationId: Number(organizationId),
          conversationId: activeId,
          signal: controller.signal,
        });

        if (!controller.signal.aborted) {
          setMessages(detail.messages ?? []);
          clearRequest(key);
        }
      } catch (err) {
        if (!controller.signal.aborted) {
          setError(getAIChatErrorMessage(err));
        }
      } finally {
        if (!controller.signal.aborted) setLoadingMessages(false);
      }
    }

    loadMessages();
    return () => controller.abort();
  }, [activeId, organizationId]);

  useEffect(() => {
    const textarea = textareaRef.current;
    if (!textarea) return;

    textarea.style.height = "auto";

    const nextHeight = Math.min(textarea.scrollHeight, 180);

    textarea.style.height = `${nextHeight}px`;
    textarea.style.overflowY = textarea.scrollHeight > 180 ? "auto" : "hidden";
  }, [message]);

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
      if (event.key === "Escape") {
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
  }, []);

  useEffect(() => {
    const element = conversationListRef.current;
    if (!element) return;

    const observer = new ResizeObserver(updateListScroll);
    observer.observe(element);

    // 목록 개수 변경도 반영
    updateListScroll();

    return () => observer.disconnect();
  }, [conversations.length, chatAreaHeight, loadingHistory]);

  // 채팅방이 변경되면 새 채팅방의 끝을 보여준다.
  useEffect(() => {
    stickToBottomRef.current = true;
    setShowBottomButton(false);
  }, [activeId]);

  // 새 메시지가 추가되었을 때 사용자가 하단에 있었던
  // 경우에만 자동으로 아래로 이동한다.
  useEffect(() => {
    if (stickToBottomRef.current) {
      scrollMessagesToBottom("instant");
    } else {
      updateMessagesScroll();
    }
  }, [messages.length, sending, activeId]);

  useEffect(() => {
    if (activeSending && stickToBottomRef.current) {
      scrollMessagesToBottom("instant");
    }
  }, [streamContent, activeSending]);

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

  async function startNewChat() {
    if (
      loadingHistory ||
      loadingMessages ||
      managingConversation ||
      managingRef.current
    )
      return;

    const orgId = organizationId == null ? null : Number(organizationId);

    if (!Number.isSafeInteger(orgId) || orgId <= 0) {
      setError("유효한 조직 ID가 필요합니다.");
      return;
    }

    // 아직 DB에 저장된 대화방을 생성하지 않는다.
    // activeId === null 은 신규 대화 작성 상태를 뜻한다.
    if (!sendingRef.current) clearRequest("draft");
    selectConversation(null);
    setMessages([]);
    setMessage("");
    setError("");

    textareaRef.current?.focus();
  }

  // 삭제 기능과 동일한 상태 잠금 구조를 사용
  async function handleRenameConversation(conversation, title) {
    if (
      sendingRef.current ||
      managingRef.current ||
      loadingHistory ||
      loadingMessages
    ) {
      throw new Error("다른 작업이 진행 중입니다.");
    }

    const trimmedTitle = title.trim();

    if (!trimmedTitle || trimmedTitle.length > 200) {
      throw new Error("대화 이름은 1~200자로 입력해 주세요.");
    }

    if (trimmedTitle === conversation.title) return;

    managingRef.current = true;
    setManagingConversation(true);

    try {
      const updated = await renameConversation({
        organizationId: Number(organizationId),
        conversationId: conversation.id,
        title: trimmedTitle,
      });

      setConversations((previous) =>
        previous
          .map((item) => (item.id === updated.id ? updated : item))
          .sort((a, b) => new Date(b.updated_at) - new Date(a.updated_at)),
      );
      if (toastMounted.current) notify("대화 이름을 수정했습니다.", { tone: "success" });
    } finally {
      managingRef.current = false;
      setManagingConversation(false);
    }
  }

  async function handleDeleteConversation(conversationId) {
    if (
      sending ||
      loadingHistory ||
      loadingMessages ||
      sendingRef.current ||
      managingRef.current
    )
      return;

    managingRef.current = true;
    setManagingConversation(true);

    try {
      await deleteConversation({
        organizationId: Number(organizationId),
        conversationId,
      });

      const remaining = conversations.filter(
        (conversation) => conversation.id !== conversationId,
      );

      setConversations(remaining);
      clearRequest(String(conversationId));
      if (toastMounted.current) notify("대화를 삭제했습니다.", { tone: "success" });

      if (activeId === conversationId) {
        selectConversation(remaining[0]?.id ?? null);
        setMessages([]);
      }
    } finally {
      managingRef.current = false;
      setManagingConversation(false);
    }
  }

  async function handleSubmit(event) {
    event.preventDefault();
    return sendMessage(message);
  }

  async function sendMessage(content, failedMessageId = null) {
    const text = content.trim();

    if (
      !text ||
      sendingRef.current ||
      managingRef.current ||
      sending ||
      managingConversation ||
      loadingHistory ||
      loadingMessages
    )
      return;

    const orgId = Number(organizationId);

    if (!Number.isSafeInteger(orgId) || orgId <= 0) {
      setError("유효한 조직 ID가 필요합니다.");
      return;
    }

    // 기존 대화방을 선택한 상태인데
    // 대화 목록에서 찾을 수 없는 경우 전송하지 않는다.
    if (activeId && !activeConversation) {
      setError("대화방을 확인할 수 없습니다.");
      return;
    }

    // 신규 대화일 때만 단지 범위를 검사한다.
    let selectedComplexId = null;

    if (!activeId) {
      selectedComplexId = complexId == null ? null : Number(complexId);

      if (
        selectedComplexId !== null &&
        (!Number.isSafeInteger(selectedComplexId) || selectedComplexId <= 0)
      ) {
        setError("유효한 단지 ID가 필요합니다.");
        return;
      }

      if (activeOrganizationKind === "BUILDING" && selectedComplexId === null) {
        setError("단지를 먼저 선택해 주세요.");
        return;
      }
    }

    // 서버 응답 전 사용자 메시지를 화면에 표시
    const temporaryId = `pending-${crypto.randomUUID()}`;

    // 서버가 응답하기 전에 화면에 먼저 표시할 메시지
    const pendingMessage = {
      id: temporaryId,
      role: "user",
      content: text,
      sources: [],
      pending: true,
    };

    const key = activeKey;
    const failedItem = messages.find((item) => item.id === failedMessageId);
    const requestKey = failedItem?.requestKey ?? crypto.randomUUID();
    const streamController = new AbortController();
    streamControllerRef.current = streamController;
    sendingRef.current = true;
    setSending(true);
    setError("");
    if (failedMessageId === null) setMessage("");
    updateRequest(key, () => ({
      messages: failedMessageId === null
        ? [...messages, pendingMessage]
        : messages.map((item) => item.id === failedMessageId ? pendingMessage : item),
      sending: true, streamContent: "", error: "",
    }));
    let conversationId = activeId;
    const updateMessages = (update) => updateRequest(key, (previous) => ({
      ...previous, messages: update(previous.messages),
    }));
    const onDelta = (chunk) => updateRequest(key, (previous) => ({
      ...previous, streamContent: previous.streamContent + chunk,
    }));

    const onStatus = ({ stage, tool }) => {
      const labels = {
        search_parts: "부품을 검색하고 있습니다...",
        get_part_stock: "재고 수량을 확인하고 있습니다...",
        get_low_stock_parts: "부족한 재고를 확인하고 있습니다...",
        search_facility_manuals: "관련 문서를 검색하고 있습니다...",
        list_facility_documents: "등록된 문서를 확인하고 있습니다...",
        get_available_slots: "방문 가능 시간 후보를 확인하고 있습니다...",
      };
      const statusText = stage === "tool_running"
        ? labels[tool] ?? "업무 정보를 확인하고 있습니다..."
        : stage === "generating_answer"
          ? "조회 결과를 바탕으로 답변을 생성하고 있습니다..."
          : "AI가 응답을 생성하고 있습니다...";
      updateRequest(key, (previous) => ({ ...previous, statusText }));
    };

    try {
      // 1. 신규 대화일 때만 채팅방 생성
      if (!conversationId) {
        const started = await startConversationStream({
          onDelta,
          onStatus,
          signal: streamController.signal,
          organizationId: orgId,
          complexId: selectedComplexId,
          message: text,
          requestKey,
        });

        const created = started.conversation;
        conversationId = created.id;

        // 새 activeId에 대한 최초 조회가 이미 받은 메시지를 덮어쓰지 않도록 처리
        if (activeIdRef.current === null) skipInitialLoadRef.current = conversationId;

        // 동일 멱등성 키의 완료 응답이 다시 온 경우도 대비
        setConversations((previous) => [
          created,
          ...previous.filter((item) => item.id !== conversationId),
        ]);

        updateRequest(String(conversationId), () => ({
          messages: [started.user_message, started.assistant_message],
          sending: false, streamContent: "", error: "",
        }));
        if (activeIdRef.current === null) selectConversation(conversationId);
        clearRequest(key);

        // 신규 대화 처리를 완료했으므로
        // 아래 기존 메시지 전송 로직은 실행하지 않음
        return;
      }

      // 2. 기존 또는 새로 생성된 채팅방에 전송
      const result = await sendConversationMessageStream({
        onDelta,
        onStatus,
        signal: streamController.signal,
        organizationId: orgId,
        conversationId,
        message: text,
        requestKey,
      });

      // 3. 임시 메시지를 실제 서버 메시지로 교체
      updateMessages((previous) => {
        // 임시 메시지 제거
        const withoutPending = previous.filter(
          (item) => item.id !== temporaryId,
        );

        // 서버 메시지 ID를 기준으로 중복 제거
        const knownIds = new Set(withoutPending.map((item) => item.id));

        const newMessages = [
          result.user_message,
          result.assistant_message,
        ].filter((item) => !knownIds.has(item.id));

        return [...withoutPending, ...newMessages].sort(
          (a, b) =>
            (a.sequence_number ?? Infinity) - (b.sequence_number ?? Infinity),
        );
      });

      // 4. 기존 서버의 자동 제목 정책과 목록 순서 유지
      // 사용자 지정 제목 기능 구현 시 자동 변경 제거 예정
      setConversations((previous) => {
        const updated = previous.map((conversation) => {
          if (conversation.id !== conversationId) {
            return conversation;
          }

          return {
            ...conversation,
            title:
              conversation.title === "새 대화"
                ? text.slice(0, 200)
                : conversation.title,
            updated_at: new Date().toISOString(),
          };
        });

        return updated.sort(
          (a, b) => new Date(b.updated_at) - new Date(a.updated_at),
        );
      });
    } catch (requestError) {
      if (streamController.signal.aborted) return;
      // SSE 연결 실패만으로 DB 저장 여부를 판단하지 않는다.
      // 재시도할 때 동일한 Idempotency Key를 사용한다.
      updateMessages((previous) =>
        previous.map((item) =>
          item.id === temporaryId
            ? {
                ...item,
                pending: false,
                failed: true,
                requestKey,
              }
            : item,
        ),
      );

      updateRequest(key, (previous) => ({
        ...previous,
        error:
          getAIChatErrorMessage(requestError) +
          " 다시 시도하면 동일한 요청 키로 처리합니다.",
      }));
    } finally {
      if (streamControllerRef.current === streamController) streamControllerRef.current = null;
      if (streamController.signal.aborted) {
        sendingRef.current = false;
      } else {
      sendingRef.current = false;
      setSending(false);
      if (requestsRef.current[key]) updateRequest(key, (previous) => ({ ...previous, sending: false, streamContent: "" }));
      }
    }
  }

  function handleKeyDown(event) {
    if (
      event.key === "Enter" &&
      !event.shiftKey &&
      !event.nativeEvent.isComposing
    ) {
      event.preventDefault();
      event.currentTarget.form?.requestSubmit();
    }
  }

  return (
    <section>
      {conversationAction && (
        <ConversationActionModal
          key={`${conversationAction.action}-${conversationAction.conversation.id}`}
          action={conversationAction.action}
          conversation={conversationAction.conversation}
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

      <PageHeader
        title="AI 점검·채팅센터"
        description="설비 매뉴얼과 과거 점검 이력을 기반으로 AI가 답합니다."
      />

      <div
        ref={chatAreaRef}
        className="
          grid min-w-0 gap-5
          grid-cols-1
          lg:h-[var(--chat-area-height)]
          lg:grid-cols-[285px_minmax(0,1fr)]
        "
        style={{
          "--chat-area-height":
            chatAreaHeight === null
              ? "max(480px, calc(100dvh - 270px))"
              : `${chatAreaHeight}px`,
        }}
      >
        {/* 대화 목록 */}
        <aside className="flex h-[300px] min-h-0 min-w-0 flex-col overflow-hidden rounded-[14px] border border-fixops-border bg-white p-[14px] lg:h-full">
          <div className="flex items-center justify-between gap-2 px-2 py-3">
            <h2 className="text-[17px] font-bold">대화 목록</h2>

            <Button
              variant="primary"
              size="sm"
              type="button"
              onClick={startNewChat}
              disabled={
                managingConversation ||
                loadingHistory ||
                loadingMessages
              }
            >
              + 새 대화
            </Button>
          </div>

          <button
            type="button"
            aria-label="대화 목록 위로 이동"
            disabled={!listScroll.up}
            onClick={() => moveConversationList(-1)}
            className={`
              flex h-6 shrink-0 items-center justify-center
              rounded-lg text-fixops-muted hover:bg-slate-100
              ${listScroll.up ? "" : "invisible"}
            `}
          >
            <Icon name="chevron-up" size={16} />
          </button>

          <div
            ref={conversationListRef}
            onScroll={updateListScroll}
            className="
              min-h-0 flex-1 overflow-y-auto overscroll-y-auto
              [scrollbar-width:none]
              [&::-webkit-scrollbar]:hidden
              pl-3 pr-2
            "
          >
            <div className="flex flex-col gap-3">
              {loadingHistory && (
                <p className="text-sm text-fixops-muted">
                  대화 목록을 불러오는 중...
                </p>
              )}

              {!loadingHistory && conversations.length === 0 && (
                <p className="text-sm text-fixops-muted">
                  저장된 대화가 없습니다. 첫 질문을 입력하면 대화가 시작됩니다.
                </p>
              )}

              {!loadingHistory &&
                conversations.map((conversation) => (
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
                      disabled={
                        loadingMessages || managingConversation
                      }
                      onClick={() => {
                        selectConversation(conversation.id);
                        setError("");
                      }}
                      className="
                      min-h-12 min-w-0 flex-1 cursor-pointer
                      truncate rounded-lg px-2 py-2
                      text-left text-sm
                      disabled:cursor-not-allowed
                    "
                    >
                      {conversation.title}
                    </button>

                    <button
                      type="button"
                      data-conversation-menu-trigger
                      disabled={
                        sending ||
                        managingConversation ||
                        loadingHistory ||
                        loadingMessages
                      }
                      onClick={(event) => {
                        toggleConversationMenu(event, conversation.id);
                      }}
                      aria-label={`${conversation.title} 메뉴`}
                      aria-haspopup="menu"
                      aria-expanded={conversationMenu?.id === conversation.id}
                      className="
                      mr-2 flex h-8 w-8 shrink-0 cursor-pointer
                      items-center justify-center
                      rounded-lg text-lg font-bold text-slate-500
                      transition-colors hover:bg-slate-200
                      hover:text-slate-800
                      disabled:cursor-not-allowed disabled:opacity-40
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
              rounded-lg text-fixops-muted hover:bg-slate-100 mb-1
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
        </aside>

        {/* 채팅 패널 */}
        <div className="flex h-[max(560px,75dvh)] min-h-0 min-w-0 flex-col overflow-hidden rounded-[14px] border border-fixops-border bg-white lg:h-full">
          <div className="flex shrink-0 flex-wrap items-center justify-between gap-3 border-b border-fixops-border px-4 py-4 sm:px-7 sm:py-5">
            <h2 className="text-[19px] font-bold">✧ FixOps AI Assistant</h2>

            {capabilities.documentRead && (
              <Button
                variant="secondary"
                onClick={() => setDocumentModalOpen(true)}
                disabled={!organizationId}
              >
                문서 관리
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

              {messages.map((item) => (
                <div
                  key={item.id}
                  className={`max-w-[85%] whitespace-pre-wrap break-words rounded-[13px] px-5 py-5 text-[14px] leading-7 ${
                    item.role === "user"
                      ? "ml-auto bg-[#eaf1ff]"
                      : "mr-auto bg-fixops-background"
                  }`}
                >
                  <div>{item.content}</div>

                  {item.failed && (
                    <button
                      type="button"
                      disabled={
                        sending ||
                        managingConversation ||
                        loadingHistory ||
                        loadingMessages
                      }
                      onClick={() => sendMessage(item.content, item.id)}
                      className="
                        inline-flex cursor-pointer items-center
                        rounded-md border border-fixops-border
                        bg-white px-2.5 py-1 mt-2
                        text-xs font-semibold text-fixops-primary
                        transition-colors hover:bg-fixops-background
                        disabled:cursor-not-allowed
                      "
                    >
                      다시 전송
                    </button>
                  )}

                  {item.role === "assistant" && (
                    <RagSources sources={item.sources} />
                  )}
                </div>
              ))}

              {activeSending && (
                <div className="mr-auto max-w-[85%] whitespace-pre-wrap break-words rounded-[13px] bg-fixops-background px-5 py-4 text-sm text-fixops-text">
                  {streamContent || statusText}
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
              className="mx-6 mb-3 rounded-lg border border-red-200 bg-red-50 px-4 py-3 text-sm text-red-700"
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
              placeholder="무엇이든 질문해보세요..."
              aria-label="AI에게 질문"
              aria-busy={sending}
              className="
                min-h-[42px] min-w-0 flex-1 resize-none
                !border-0 bg-transparent
                px-3 py-2.5 text-[14px] leading-6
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
                !message.trim()
              }
              className="
                flex h-10 shrink-0 items-center justify-center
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

        <DocumentManagementModal
          open={documentModalOpen && capabilities.documentRead}
          onClose={() => setDocumentModalOpen(false)}
          organizationId={organizationId}
          complexId={complexId}
          organizationKind={activeOrganizationKind}
          role={activeRole}
          canRead={capabilities.documentRead}
          canWrite={capabilities.documentWrite}
        />
      </div>

      {conversationMenu &&
        createPortal(
          <div
            ref={conversationMenuRef}
            role="menu"
            aria-label="대화 관리"
            className="
            fixed z-[100] w-40 overflow-hidden
            rounded-xl border border-slate-200
            bg-white p-1 shadow-lg
          "
            style={{
              top: conversationMenu.top,
              left: conversationMenu.left,
            }}
          >
            <button
              type="button"
              role="menuitem"
              className="
              flex w-full items-center rounded-lg
              px-3 py-2 text-left text-sm
              text-slate-700 hover:bg-slate-100
            "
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
              className="
              flex w-full items-center rounded-lg
              px-3 py-2 text-left text-sm
              text-red-600 hover:bg-red-50
            "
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
