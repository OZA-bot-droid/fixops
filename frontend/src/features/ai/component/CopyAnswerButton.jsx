import { useEffect, useRef, useState } from "react";
import Icon from "../../../components/ui/Icon.jsx";
import { formatMessageTime } from "../util/messageTime.mjs";

export default function CopyAnswerButton({ content, createdAt }) {
  const messageTime = formatMessageTime(createdAt);
  const [status, setStatus] = useState("idle");
  const attemptRef = useRef(0);
  const copyingRef = useRef(false);

  // 답변 변경 또는 대화 전환 시 이전 복사 결과가 표시되지 않도록 한다.
  useEffect(() => {
    setStatus("idle");
    copyingRef.current = false;

    return () => {
      attemptRef.current += 1;
      copyingRef.current = false;
    };
  }, [content]);

  useEffect(() => {
    if (status !== "copied") return;

    const timeout = setTimeout(() => setStatus("idle"), 2000);
    return () => clearTimeout(timeout);
  }, [status]);

  async function handleCopy() {
    if (copyingRef.current) return;

    const attempt = ++attemptRef.current;
    copyingRef.current = true;
    setStatus("copying");

    try {
      // 화면에 표시된 답변의 원본 Markdown만 복사한다.
      // 내부 권한 정보와 별도의 출처 Metadata는 포함하지 않는다.
      if (typeof navigator.clipboard?.writeText !== "function") {
        throw new Error("CLIPBOARD_UNAVAILABLE");
      }

      await navigator.clipboard.writeText(content);

      if (attemptRef.current === attempt) setStatus("copied");
    } catch {
      if (attemptRef.current === attempt) setStatus("error");
    } finally {
      if (attemptRef.current === attempt) copyingRef.current = false;
    }
  }

  if (typeof content !== "string" || !content.trim()) return null;

  return (
    <div className="mt-3 flex flex-wrap items-center gap-2">
      <button
        type="button"
        onClick={handleCopy}
        disabled={status === "copying"}
        aria-label="AI 답변 복사"
        className="inline-flex min-h-9 items-center gap-1.5 rounded-md px-2 py-1 text-xs font-medium text-fixops-muted transition-colors hover:bg-white hover:text-fixops-text focus-visible:outline-2 focus-visible:outline-fixops-primary disabled:cursor-not-allowed disabled:opacity-50"
      >
        <Icon name={status === "copied" ? "check" : "clipboard"} size={16} />
        {status === "copied" ? "복사 완료" : status === "copying" ? "복사 중..." : "답변 복사"}
      </button>
      {messageTime && (
        <time dateTime={createdAt} title="답변 저장 시각 (KST)" className="text-xs text-fixops-muted">
          {messageTime} (KST)
        </time>
      )}
      <span role="status" className={status === "error" ? "text-xs text-red-600" : "sr-only"}>
        {status === "copied" ? "답변을 복사했습니다." : status === "error" ? "복사하지 못했습니다. 답변을 직접 선택하여 복사해 주세요." : ""}
      </span>
    </div>
  );
}
