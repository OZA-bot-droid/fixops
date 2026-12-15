import { useEffect, useRef, useState } from "react";
import { useToast } from "../../../components/ui/ToastProvider";
import { useOrganization } from "../../member/OrganizationProvider.jsx";
import { aiCapabilities } from "../aiPermissionPolicy.mjs";
import {
  createConversation,
  fetchConversations,
  fetchConversationDetail,
  sendConversationMessageStream,
  resumeConversationMessageStream,
  deleteConversation,
  renameConversation,
} from "../api/conversationApi.js";
import { bookingConfirmationApi } from "../api/bookingConfirmationApi.js";
import {
  bookingCandidate, matchesBookingProposal,
  cancellationCandidate, cancellationReason, cancellationPrepareBody,
  matchesCancellationProposal, matchesCancellationReceipt,
} from "../util/bookingCard.mjs";
import { getAIErrorMessage } from "../util/errors.js";
import { createStreamDisplayBuffer } from "../util/streamDisplayBuffer.mjs";
import { getSnapshot, getGeneration, subscribe } from "../../../api/authSession.js";
import { readPendingStream, savePendingStream, clearPendingStream, streamScope } from "../util/pendingStream.mjs";

// 채팅 화면과 독립적으로 현재 업무 범위의 대화 및 SSE 연결을 관리한다.
export default function useAIChatSession(enabled = true) {
  const {
    activeOrganizationId, // Header에서 선택한 조직 ID
    activeComplexId, // 선택한 단지 ID. 없으면 null
    activeOrganizationKind, // FACTORY 또는 BUILDING
    activeRole, // 현재 조직에서의 사용자 역할
    hasAdminPermission,
    adminPermissionsLoading,
    adminPermissionsError,
  } = useOrganization();

  const organizationId = activeOrganizationId;
  const complexId = activeComplexId;
  const capabilities = aiCapabilities({
    activeRole,
    activeOrganizationId,
    activeOrganizationKind,
    activeComplexId,
    hasAdminPermission,
    adminPermissionsLoading,
    adminPermissionsError,
  });

  const resumeScope = streamScope(getSnapshot(), organizationId, complexId, activeRole);
  const [conversations, setConversations] = useState([]);
  const [conversationQuery, setConversationQuery] = useState("");
  const [activeId, setActiveId] = useState(null);
  const [historyMessages, setMessages] = useState([]);
  const [requests, setRequests] = useState({});
  const requestsRef = useRef({});
  const activeKey = String(activeId ?? "draft");
  const currentRequest = requests[activeKey];
  const messages = currentRequest?.messages ?? historyMessages;

  // 현재 대화에서 해결되지 않은 실패 메시지 확인
  const failedMessage = currentRequest?.messages.find(
    (item) => item.failed,
  );
  const failedMessageId = failedMessage?.id ?? null;
  const hasFailedMessage = failedMessageId !== null;

  const [loadingHistory, setLoadingHistory] = useState(true);
  const [historyLoaded, setHistoryLoaded] = useState(false);
  const [loadingMessages, setLoadingMessages] = useState(false);
  const [message, setMessage] = useState("");
  const [sending, setSending] = useState(false);
  const [error, setError] = useState("");
  const [managingConversation, setManagingConversation] = useState(false); // 생성 및 삭제 중 화면 버튼 상태에 반영
  const streamContent = currentRequest?.streamContent ?? "";
  const statusText =
    currentRequest?.statusText ?? "AI가 응답을 생성하고 있습니다...";
  const activeSending = currentRequest?.sending === true;

  const streamControllerRef = useRef(null);
  const sendingRef = useRef(false); // 중복 요청 방지
  const managingRef = useRef(false); // 새 대화 생성 및 삭제의 중복 실행을 즉시 차단
  const activeIdRef = useRef(null);

  const activeConversation = conversations.find(
    (conversation) => conversation.id === activeId,
  );

  const { notify } = useToast();
  const toastMounted = useRef(false);
  useEffect(() => {
    toastMounted.current = true;
    return () => {
      toastMounted.current = false;
    };
  }, []);

  function updateRequest(key, update) {
    const next = {
      ...requestsRef.current,
      [key]: update(requestsRef.current[key]),
    };
    requestsRef.current = next;
    setRequests(next);
  }
  function clearRequest(key) {
    const next = { ...requestsRef.current };
    delete next[key];
    requestsRef.current = next;
    setRequests(next);
  }

  function selectConversation(id) {
    if (activeIdRef.current !== id) {
      setMessages([]);
      setLoadingMessages(id !== null);

      if (id !== null) {
        const key = String(id);
        const request = requestsRef.current[key];

        // 생성 중인 답변은 유지하고 완료된 서버 이력은 재조회
        if (request && !request.sending) {
          const failedMessages = request.messages.filter(
            (item) => item.failed,
          );

          if (failedMessages.length > 0) {
            updateRequest(key, (previous) => ({
              ...previous,
              messages: failedMessages,
            }));
          } else {
            clearRequest(key);
          }
        }
      }
    }

    activeIdRef.current = id;
    setActiveId(id);
  }

  useEffect(() => {
    const generation = getGeneration();
    return subscribe(() => {
      if (getGeneration() !== generation || getSnapshot().status !== "authenticated") {
        clearPendingStream(resumeScope);
        streamControllerRef.current?.abort(new Error("AUTH_STATE_CHANGED"));
      }
    });
  }, [resumeScope]);

  useEffect(
    () => () => {
      streamControllerRef.current?.abort(new Error("CHAT_SCOPE_CHANGED"));
    },
    [],
  );

  useEffect(() => {
    if (!enabled) return;

    const controller = new AbortController();

    async function loadHistory() {
      setLoadingHistory(true);
      setHistoryLoaded(false);
      setConversations([]);
      selectConversation(null);
      setMessages([]);

      try {
        const data = await fetchConversations({
          organizationId: Number(organizationId),
          complexId,
          signal: controller.signal,
        });

        if (controller.signal.aborted) return;

        setConversations(data);
        setHistoryLoaded(true);
      } catch (err) {
        if (!controller.signal.aborted) {
          setError(getAIErrorMessage(err));
        }
      } finally {
        if (!controller.signal.aborted) setLoadingHistory(false);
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

    return () => controller.abort();
  }, [enabled, organizationId, complexId]);

  const restoredScopeRef = useRef(null);
  useEffect(() => {
    if (!enabled || loadingHistory || !historyLoaded || !capabilities.chat || !resumeScope ||
        restoredScopeRef.current === resumeScope || sendingRef.current) return;
    restoredScopeRef.current = resumeScope;
    const pending = readPendingStream(resumeScope);
    if (!pending) return;
    if (conversations.some((item) => String(item.id) === pending.conversationId)) {
      void resumePending(pending);
    } else {
      clearPendingStream(resumeScope, pending.requestKey);
    }
  }, [enabled, loadingHistory, historyLoaded, capabilities.chat, resumeScope, conversations]);

  useEffect(() => {
    if (!enabled) return;

    if (!activeId) {
      setMessages([]);
      setLoadingMessages(false);
      return;
    }

    const key = String(activeId);

    // 현재 답변을 생성 중인 대화만 상세 조회 생략
    if (requestsRef.current[key]?.sending) {
      setLoadingMessages(false);
      return;
    }

    const controller = new AbortController();

    async function loadMessages() {
      setLoadingMessages(true);
      setMessages([]);

      // 이전 서버 이력을 다시 표시하지 않고 실패 메시지만 유지
      const request = requestsRef.current[key];

      if (request) {
        const failedMessages = request.messages.filter(
          (item) => item.failed,
        );

        if (failedMessages.length > 0) {
          updateRequest(key, (previous) => ({
            ...previous,
            messages: failedMessages,
          }));
        } else {
          clearRequest(key);
        }
      }

      try {
        const detail = await fetchConversationDetail({
          organizationId: Number(organizationId),
          conversationId: activeId,
          signal: controller.signal,
        });

        if (
          controller.signal.aborted ||
          activeIdRef.current !== activeId ||
          requestsRef.current[key]?.sending
        ) {
          return;
        }

        const serverMessages = detail.messages ?? [];

        const failedMessages =
          requestsRef.current[key]?.messages.filter(
            (item) => item.failed,
          ) ?? [];

        setMessages(serverMessages);

        // 최신 서버 이력과 로컬 실패 메시지를 함께 표시
        if (failedMessages.length > 0) {
          updateRequest(key, (previous) => ({
            ...previous,
            messages: [
              ...serverMessages,
              ...failedMessages,
            ],
          }));
        } else {
          clearRequest(key);
        }
      } catch (err) {
        if (
          !controller.signal.aborted &&
          activeIdRef.current === activeId
        ) {
          setError(getAIErrorMessage(err));
        }
      } finally {
        if (
          !controller.signal.aborted &&
          activeIdRef.current === activeId
        ) {
          setLoadingMessages(false);
        }
      }
    }

    loadMessages();

    return () => controller.abort();
  }, [enabled, activeId, organizationId, failedMessageId]);

  async function resumePending(pending) {
    const key = pending.conversationId;
    const controller = new AbortController();
    streamControllerRef.current = controller;
    sendingRef.current = true;
    setSending(true);
    setError("");
    updateRequest(key, () => ({
      messages: [], sending: true, streamContent: "", error: "",
      statusText: "이전 AI 응답에 다시 연결하고 있습니다...",
    }));
    selectConversation(key);
    const buffer = createStreamDisplayBuffer((chunk) => {
      if (!controller.signal.aborted && requestsRef.current[key]?.sending) {
        updateRequest(key, (previous) => ({
          ...previous, streamContent: previous.streamContent + chunk,
        }));
      }
    });
    const stop = () => buffer.stop();
    controller.signal.addEventListener("abort", stop, { once: true });

    try {
      // 기존 이력을 먼저 표시한다. 현재 ACL이 적용된 서버 응답만 사용한다.
      const detail = await fetchConversationDetail({
        organizationId: Number(organizationId), conversationId: key,
        signal: controller.signal,
      });
      controller.signal.throwIfAborted();
      updateRequest(key, (previous) => ({ ...previous, messages: detail.messages ?? [] }));
      // 저장 전 질문은 인증된 재접속 SSE에서만 받는다.
      const pendingId = `pending-${pending.requestKey}`;
      const result = await resumeConversationMessageStream({
        organizationId: Number(organizationId), conversationId: key,
        requestKey: pending.requestKey, signal: controller.signal,
        onPendingUser: (content) => {
          if (controller.signal.aborted) return;
          updateRequest(key, (previous) => ({
            ...previous,
            messages: [...previous.messages.filter((item) => item.id !== pendingId), {
              id: pendingId, role: "user", content, sources: [], pending: true,
            }],
          }));
        },
        onDelta: (chunk) => buffer.push(chunk),
        onStatus: ({ stage }) => {
          if (!controller.signal.aborted) updateRequest(key, (previous) => ({
            ...previous,
            statusText: stage === "tool_running"
              ? "업무 정보를 확인하고 있습니다..."
              : "AI 응답을 이어서 받고 있습니다...",
          }));
        },
      });
      controller.signal.throwIfAborted();
      buffer.stop();
      // 완료 후 현재 ACL이 적용된 이력을 다시 읽는다. 메시지 쌍을 중복 추가하지 않는다.
      const latest = await fetchConversationDetail({
        organizationId: Number(organizationId), conversationId: key,
        signal: controller.signal,
      });
      controller.signal.throwIfAborted();
      updateRequest(key, (previous) => ({
        ...previous, messages: latest.messages ?? [],
        streamContent: "",
      }));
      clearPendingStream(resumeScope, pending.requestKey);
      setConversations((previous) => previous.map((item) =>
        String(item.id) === key
          ? { ...item, updated_at: result.assistant_message.created_at }
          : item,
      ).sort((x, y) => new Date(y.updated_at) - new Date(x.updated_at)));
    } catch (err) {
      buffer.stop();
      if (!controller.signal.aborted) {
        updateRequest(key, (previous) => ({ ...previous, messages: [], streamContent: "" }));
        const status = err.response?.status;
        // 권한 거부/없는 요청은 자동 재실행하지 않는다.
        if (err.retryable === false || [401, 403, 404].includes(status) ||
            ["ACCESS_DENIED", "UNAUTHENTICATED", "RESOURCE_NOT_FOUND"].includes(err.code)) {
          clearPendingStream(resumeScope, pending.requestKey);
        }
        if (activeIdRef.current === key) {
          setError(status === 404
            ? "이전 응답을 연결할 수 없습니다. 대화 이력을 확인해 주세요."
            : getAIErrorMessage(err));
        }
        // 이전에 읽은 이력도 권한 변경 가능성이 있으므로 폐기하고 재조회한다.
        try {
          const latest = await fetchConversationDetail({
            organizationId: Number(organizationId), conversationId: key,
            signal: controller.signal,
          });
          if (!controller.signal.aborted) updateRequest(key, (previous) => ({
            ...previous, messages: latest.messages ?? [], streamContent: "",
          }));
        } catch {
          if (!controller.signal.aborted) updateRequest(key, (previous) => ({
            ...previous, messages: [], streamContent: "",
          }));
        }
      }
    } finally {
      buffer.stop();
      controller.signal.removeEventListener("abort", stop);
      if (streamControllerRef.current === controller) {
        streamControllerRef.current = null;
        sendingRef.current = false;
        if (!controller.signal.aborted) {
          setSending(false);
          setLoadingMessages(false);
          updateRequest(key, (previous) => ({
            ...previous, sending: false, streamContent: "",
          }));
        }
      }
    }
  }

  function startNewChat() {
    if (loadingHistory || managingConversation || managingRef.current)
      return false;

    const orgId = organizationId == null ? null : Number(organizationId);

    if (!Number.isSafeInteger(orgId) || orgId <= 0) {
      setError("유효한 조직 ID가 필요합니다.");
      return false;
    }

    // 아직 DB에 저장된 대화방을 생성하지 않는다.
    // activeId === null 은 신규 대화 작성 상태를 뜻한다.
    if (!sendingRef.current) clearRequest("draft");
    setConversationQuery("");
    selectConversation(null);
    setMessages([]);
    setMessage("");
    setError("");

    return true;
  }

  // 삭제 기능과 동일한 상태 잠금 구조를 사용
  async function handleRenameConversation(conversation, title) {
    if (managingRef.current || loadingHistory) {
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
      if (toastMounted.current)
        notify("대화 이름을 수정했습니다.", { tone: "success" });
    } finally {
      managingRef.current = false;
      setManagingConversation(false);
    }
  }

  async function handleDeleteConversation(conversationId) {
    if (
      loadingHistory ||
      managingRef.current ||
      requestsRef.current[String(conversationId)]?.sending
    ) {
      throw new Error("응답 생성 또는 대화 관리 작업이 진행 중입니다.");
    }

    managingRef.current = true;
    setManagingConversation(true);

    try {
      await deleteConversation({
        organizationId: Number(organizationId),
        conversationId,
      });

      setConversations((previous) =>
        previous.filter((conversation) => conversation.id !== conversationId),
      );
      clearRequest(String(conversationId));
      if (toastMounted.current)
        notify("대화를 삭제했습니다.", { tone: "success" });

      if (activeIdRef.current === conversationId) {
        selectConversation(null);
        setMessages([]);
      }
    } finally {
      managingRef.current = false;
      setManagingConversation(false);
    }
  }

  function handleSuggestedQuestion(question) {
    if (
      !enabled ||
      !capabilities.chat ||
      activeIdRef.current !== activeId ||
      loadingHistory ||
      loadingMessages ||
      sendingRef.current ||
      managingRef.current
    )
      return false;

    // 추천 질문은 입력창에만 채우고 실제 전송은 사용자가 결정한다.
    setMessage(question);
    return true;
  }

  function discardFailedMessage(messageId) {
    if (
      sendingRef.current ||
      managingRef.current ||
      loadingHistory ||
      loadingMessages ||
      activeIdRef.current !== activeId
    ) {
      return;
    }

    const request = requestsRef.current[activeKey];

    if (!request) return;

    const target = request.messages.find(
      (item) => item.id === messageId && item.failed,
    );

    if (!target) return;

    updateRequest(activeKey, (previous) => ({
      ...previous,
      messages: previous.messages.filter(
        (item) => item.id !== messageId,
      ),
      error: "",
    }));

    setError("");
  }

  // Only live messages carry a local proposal. Historical messages never execute a booking.
  function changeBookingCard(messageId, update) {
    const key = String(activeIdRef.current ?? "draft");
    const request = requestsRef.current[key];
    const item = request?.messages.find((m) => m.id === messageId && m.bookingCard);
    if (!item) return null;
    const card = update(item.bookingCard);
    if (!card) return null;
    updateRequest(key, (previous) => ({
      ...previous,
      messages: previous.messages.map((m) => m.id === messageId ? { ...m, bookingCard: card } : m),
    }));
    return { key, card };
  }

  // Collect a missing reason before preparing a cancellation. Prepare does not cancel.
  async function prepareCancellationCard(messageId, value) {
    const reason = cancellationReason(value);
    if (!reason || !enabled || !capabilities.bookingHint || sendingRef.current) return;
    const claim = changeBookingCard(messageId, (card) => {
      if (!card.cancellation || card.proposal || card.busy || card.dismissed || card.result
        || card.organizationId !== Number(organizationId)
        || card.complexId !== (complexId == null ? null : Number(complexId))) return null;
      return { ...card, busy: true, draftError: "", cancellation: { ...card.cancellation, reason } };
    });
    if (!claim) return;
    const { key, card } = claim;
    let next;
    try {
      const proposal = await bookingConfirmationApi.prepare(card.organizationId,
        cancellationPrepareBody(card.cancellation, card.complexId));
      if (!matchesCancellationProposal(card.cancellation, proposal)) throw new Error("Invalid cancellation proposal");
      next = { ...card, busy: false, proposal };
    } catch {
      next = { ...card, busy: false, draftError: "취소할 예약을 확인하지 못했습니다. 예약 번호와 취소 권한을 확인해 주세요." };
    }
    const request = requestsRef.current[key];
    if (!toastMounted.current || !request?.messages.some((m) =>
      m.id === messageId && m.bookingCard === card)) return;
    updateRequest(key, (previous) => ({
      ...previous,
      messages: previous.messages.map((m) => m.id === messageId ? { ...m, bookingCard: next } : m),
    }));
  }

  async function confirmBookingCard(messageId) {
    if (!enabled || !capabilities.bookingHint || sendingRef.current) return;
    const claim = changeBookingCard(messageId, (card) => {
      if (card.busy || card.result || card.dismissed || !card.proposal
        || card.organizationId !== Number(organizationId)
        || card.complexId !== (complexId == null ? null : Number(complexId))
        || !(Date.parse(card.proposal.expiresAt) > Date.now())) return null;
      return { ...card, busy: true };
    });
    if (!claim) return;
    const { key, card } = claim;
    let result;
    try {
      result = await bookingConfirmationApi.confirm(card.organizationId, card.proposal.proposalId, card.complexId);
      if (!result || !["SUCCEEDED", "FAILED", "UNKNOWN"].includes(result.state)
        || (result.state === "SUCCEEDED" && card.proposal.operation === "cancel_schedule"
          && !matchesCancellationReceipt(card.proposal, result.receipt))) result = { state: "UNKNOWN" };
    } catch {
      // A transport error may follow a committed write. Never retry automatically.
      result = { state: "UNKNOWN" };
    }
    const request = requestsRef.current[key];
    if (!toastMounted.current || !request?.messages.some((m) =>
      m.id === messageId && m.bookingCard?.proposal?.proposalId === card.proposal.proposalId)) return;
    updateRequest(key, (previous) => ({
      ...previous,
      messages: previous.messages.map((m) => m.id === messageId
        ? { ...m, bookingCard: { ...m.bookingCard, busy: false, result } } : m),
    }));
  }

  function dismissBookingCard(messageId) {
    changeBookingCard(messageId, (card) => card.busy ? null : { ...card, dismissed: true });
  }

  async function sendMessage(content, failedMessageId = null) {
    const text = content.trim();

    if (
      !enabled ||
      !text ||
      activeIdRef.current !== activeId ||
      sendingRef.current ||
      managingRef.current ||
      sending ||
      managingConversation ||
      loadingHistory ||
      loadingMessages
    )
      return;

    const failedItem = messages.find(
      (item) => item.id === failedMessageId && item.failed,
    );

    // 실패 요청이 남아 있으면 신규 질문 전송 방지
    if (
      failedMessageId === null &&
      requestsRef.current[activeKey]?.messages.some(
        (item) => item.failed,
      )
    ) {
      setError(
        "실패한 메시지를 다시 전송하거나 제거해 주세요.",
      );
      return;
    }

    // 유효하지 않은 실패 메시지 재시도 방지
    if (
      failedMessageId !== null &&
      (!failedItem || failedItem.retryable === false)
    ) {
      return;
    }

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

    const temporaryId = `pending-${crypto.randomUUID()}`;

    // 서버 응답 전 사용자 메시지를 화면에 표시
    const pendingMessage = {
      id: temporaryId,
      role: "user",
      content: text,
      sources: [],
      pending: true,
    };

    let key = activeKey;
    const requestKey = failedItem?.requestKey ?? crypto.randomUUID();
    const streamController = new AbortController();
    streamControllerRef.current = streamController;
    sendingRef.current = true;
    setSending(true);
    setError("");

    if (failedMessageId === null) setMessage("");
    updateRequest(key, () => ({
      messages:
        failedMessageId === null
          ? [...messages.map((item) => item.bookingCard && !item.bookingCard.result && (!item.bookingCard.busy || !item.bookingCard.proposal)
              ? { ...item, bookingCard: { ...item.bookingCard, dismissed: true } } : item), pendingMessage]
          : messages.map((item) =>
              item.id === failedMessageId ? pendingMessage : item,
            ),
      sending: true,
      streamContent: "",
      error: "",
    }));

    let conversationId = activeId;
    const updateMessages = (update) =>
      updateRequest(key, (previous) => ({
        ...previous,
        messages: update(previous.messages),
      }));
    // 요청별 출력 Buffer: SSE 수신 및 서버 저장과 독립적으로 화면만 갱신한다.
    const displayBuffer = createStreamDisplayBuffer((chunk) => {
      if (streamController.signal.aborted || !requestsRef.current[key]?.sending) return;
      updateRequest(key, (previous) => ({
        ...previous,
        streamContent: previous.streamContent + chunk,
      }));
    });
    const stopDisplay = () => displayBuffer.stop();
    streamController.signal.addEventListener("abort", stopDisplay, { once: true });
    const onDelta = (chunk) => {
      if (!streamController.signal.aborted) displayBuffer.push(chunk);
    };

    const onStatus = ({ stage, tool }) => {
      const labels = {
        search_parts: "부품을 검색하고 있습니다...",
        get_part_stock: "재고 수량을 확인하고 있습니다...",
        get_low_stock_parts: "부족한 재고를 확인하고 있습니다...",
        search_assets: "설비를 검색하고 있습니다...",
        get_asset_info: "설비 상세 정보를 확인하고 있습니다...",
        search_facility_manuals: "관련 문서를 검색하고 있습니다...",
        list_facility_documents: "등록된 문서를 확인하고 있습니다...",
        search_work_orders: "작업지시를 검색하고 있습니다...",
        get_my_work_orders: "담당 작업지시를 확인하고 있습니다...",
        get_work_order: "작업지시 상세 정보를 확인하고 있습니다...",
        get_available_slots: "방문 가능 시간 후보를 확인하고 있습니다...",
      };
      const statusText =
        stage === "tool_running"
          ? (labels[tool] ?? "업무 정보를 확인하고 있습니다...")
          : stage === "generating_answer"
            ? "조회 결과를 바탕으로 답변을 생성하고 있습니다..."
            : "AI가 응답을 생성하고 있습니다...";
      updateRequest(key, (previous) => ({ ...previous, statusText }));
    };

    try {
      // 1. 신규 대화일 때만 채팅방 생성
      if (!conversationId) {
        const created = await createConversation({
          title: Array.from(text).slice(0, 200).join(""),
          signal: streamController.signal,
          organizationId: orgId,
          complexId: selectedComplexId,
          requestKey,
        });

        streamController.signal.throwIfAborted();
        conversationId = created.id;

        const previousKey = key;
        key = String(conversationId);

        // 임시 요청을 실제 대화방의 요청 상태로 이동
        updateRequest(key, () => ({
          ...requestsRef.current[previousKey],
          messages: [pendingMessage],
        }));

        clearRequest(previousKey);

        // AI 응답 완료를 기다리지 않고 대화 목록에 반영
        setConversations((previous) => [
          created,
          ...previous.filter((item) => item.id !== conversationId),
        ]);

        // 사용자가 다른 대화로 이동하지 않은 경우에만 선택
        if (activeIdRef.current === null) {
          selectConversation(conversationId);
        }
      }

      // 새로고침 시 복원할 식별자만 저장한다. 질문이나 답변 본문은 저장하지 않는다.
      savePendingStream(resumeScope, { conversationId: String(conversationId), requestKey });

      // 2. 생성된 대화방 또는 기존 대화방에 메시지 전송
      const result = await sendConversationMessageStream({
        onDelta,
        onStatus,
        signal: streamController.signal,
        organizationId: orgId,
        conversationId,
        message: text,
        requestKey,
      });

      // 완료된 서버 메시지가 정본이므로 남은 출력 Buffer는 폐기한다.
      // 추가 대기 없이 전체 답변을 표시하고 중복 출력도 방지한다.
      displayBuffer.stop();
      clearPendingStream(resumeScope, requestKey);
      let assistant = result.assistant_message;
      const cancel = capabilities.bookingHint ? cancellationCandidate(text) : null;
      const candidate = capabilities.bookingHint && !cancel ? bookingCandidate(text, assistant) : null;
      if (cancel && !streamController.signal.aborted) {
        try {
          const status = await bookingConfirmationApi.status(orgId, streamController.signal);
          if (status?.enabled === true) {
            streamController.signal.throwIfAborted();
            const bookingComplexId = complexId == null ? null : Number(complexId);
            const card = { cancellation: cancel, organizationId: orgId, complexId: bookingComplexId, busy: false };
            // With an explicit reason, prepare immediately; otherwise collect it in the card.
            if (cancel.reason) {
              try {
                const proposal = await bookingConfirmationApi.prepare(orgId,
                  cancellationPrepareBody(cancel, bookingComplexId), streamController.signal);
                if (!matchesCancellationProposal(cancel, proposal)) throw new Error("Invalid cancellation proposal");
                card.proposal = proposal;
              } catch {
                card.draftError = "취소할 예약을 확인하지 못했습니다. 예약 번호와 취소 권한을 확인해 주세요.";
              }
            }
            assistant = { ...assistant, bookingCard: card };
          }
        } catch {
          assistant = { ...assistant, bookingCard: { error: "예약 취소 기능을 확인하지 못했습니다. 상단 방문 예약 버튼을 이용해 주세요." } };
        }
      } else if (candidate && !streamController.signal.aborted) {
        try {
          const status = await bookingConfirmationApi.status(orgId, streamController.signal);
          if (status?.enabled === true) {
            streamController.signal.throwIfAborted();
            const bookingComplexId = complexId == null ? null : Number(complexId);
            const proposal = await bookingConfirmationApi.prepare(orgId, {
              complex_id: bookingComplexId,
              operation: "create_schedule",
              work_order_id: candidate.workOrderId,
              date: candidate.date,
              start_at: candidate.startAt,
              reason: null,
            }, streamController.signal);
            if (matchesBookingProposal(candidate, proposal)) {
              assistant = { ...assistant, bookingCard: {
                proposal, organizationId: orgId, complexId: bookingComplexId, busy: false,
              } };
            } else {
              assistant = { ...assistant, bookingCard: { error: "방문 시간이 변경되었습니다. 다시 조회해 주세요." } };
            }
          }
        } catch {
          assistant = { ...assistant, bookingCard: { error: "예약 내용을 확인하지 못했습니다. 다시 조회하거나 상단 방문 예약 버튼을 이용해 주세요." } };
        }
      }
      streamController.signal.throwIfAborted();

      // 3. 임시 메시지를 실제 서버 메시지로 교체
      updateMessages((previous) => {
        // 임시 메시지 제거
        const withoutPending = previous.filter(
          (item) => item.id !== temporaryId,
        );

        // 서버 메시지 ID를 기준으로 중복 제거
        const messagesById = new Map(
          withoutPending.map((item) => [item.id, item]),
        );

        // 서버에서 반환된 최신 메시지를 우선 적용
        for (const item of [
          result.user_message,
          assistant,
        ]) {
          messagesById.set(item.id, item);
        }

        return Array.from(messagesById.values()).sort(
          (a, b) =>
            (a.sequence_number ?? Infinity) -
            (b.sequence_number ?? Infinity),
        );
      });

      // 4. 대화 수정 시간 및 목록 순서 갱신
      setConversations((previous) => {
        const updated = previous.map((conversation) => {
          if (conversation.id !== conversationId) {
            return conversation;
          }

          return {
            ...conversation,
            updated_at: new Date().toISOString(),
          };
        });

        return updated.sort(
          (a, b) => new Date(b.updated_at) - new Date(a.updated_at),
        );
      });
    } catch (requestError) {
      displayBuffer.stop();
      if (streamController.signal.aborted) return;
      if (requestError.retryable === false || [401, 403, 404].includes(requestError.response?.status)) {
        clearPendingStream(resumeScope, requestKey);
      }

      // SSE 연결 실패만으로 DB 저장 여부를 판단하지 않는다.
      // 재시도할 때 동일한 Idempotency Key를 사용한다.
      updateMessages((previous) =>
        previous.map((item) =>
          item.id === temporaryId
            ? {
                ...item,
                pending: false,
                failed: true,
                // !== false : 네트워크 연결 종료나 Frontend 자체의 시간 초과처럼 서버에서 retryable 값을 받지 못하는 오류에서도 기존 재전송 기능 유지를 위함
                retryable: requestError.retryable !== false,
                requestKey,
              }
            : item,
        ),
      );

      updateRequest(key, (previous) => ({
        ...previous,
        error: getAIErrorMessage(requestError),
      }));
    } finally {
      displayBuffer.stop();
      streamController.signal.removeEventListener("abort", stopDisplay);
      if (streamControllerRef.current === streamController)
        streamControllerRef.current = null;
      if (streamController.signal.aborted) {
        sendingRef.current = false;
      } else {
        sendingRef.current = false;
        setSending(false);
        if (requestsRef.current[key])
          updateRequest(key, (previous) => ({
            ...previous,
            sending: false,
            streamContent: "",
          }));
      }
    }
  }

  return {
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
    startNewChat,
    handleRenameConversation,
    handleDeleteConversation,
    handleSuggestedQuestion,
    sendMessage,
    confirmBookingCard,
    prepareCancellationCard,
    dismissBookingCard,
    hasFailedMessage,
    discardFailedMessage,
  };
}
