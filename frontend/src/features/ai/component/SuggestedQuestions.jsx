import Icon from "../../../components/ui/Icon.jsx";

// 실제 구현된 조회 Tool 범위 내의 질문 예시이며 접근 권한을 부여하지 않는다.
function getQuestions(role) {
  return [
    {
      title: "설비 검색",
      icon: "settings",
      prompt: "등록된 급수펌프 설비 정보를 알려줘.",
    },
    {
      title: "부품 재고 조회",
      icon: "boxes",
      prompt: "안전재고 미만인 부품을 알려줘.",
    },
    {
      title: "작업지시 조회",
      icon: "clipboard",
      prompt:
        role === "TECHNICIAN"
          ? "나에게 배정된 작업지시를 알려줘."
          : "현재 진행 중인 작업지시를 알려줘.",
    },
    {
      title: "방문 가능 시간 조회",
      icon: "calendar",
      prompt: "작업지시의 방문 가능 시간을 확인하고 싶어.",
    },
  ];
}

export default function SuggestedQuestions({
  onSelect,
  compact = false,
  role,
}) {
  const questions = getQuestions(role);
  return (
    <div className="mx-auto my-auto w-full max-w-2xl py-4 sm:py-6">
      <div className="mb-5 text-center">
        <Icon
          name="sparkles"
          size={28}
          className="mx-auto mb-3 text-fixops-primary"
        />
        <h3 className="text-lg font-bold text-fixops-text sm:text-xl">
          무엇을 도와드릴까요?
        </h3>
        <p className="mt-2 text-sm text-fixops-muted">
          업무에 필요한 질문을 선택하거나 직접 입력해 보세요.
        </p>
      </div>

      <div
        className={`grid grid-cols-1 gap-2 ${compact ? "" : "sm:grid-cols-2 sm:gap-3"}`}
      >
        {questions.map(({ title, icon, prompt }) => (
          <button
            key={title}
            type="button"
            onClick={() => onSelect(prompt)}
            className="flex min-w-0 flex-col items-start gap-2 rounded-xl border border-fixops-border bg-white p-3 text-left transition-colors hover:border-fixops-primary hover:bg-fixops-background focus-visible:outline-2 focus-visible:outline-fixops-primary sm:p-4"
          >
            <span className="flex items-center gap-2 text-sm font-semibold text-fixops-text">
              <Icon name={icon} size={18} className="text-fixops-primary" />
              {title}
            </span>
            <span className="break-words text-xs leading-relaxed text-fixops-muted">
              {prompt}
            </span>
          </button>
        ))}
      </div>

      <p className="mt-3 text-center text-xs leading-relaxed text-fixops-muted">
        실제 조회 가능 여부는 현재 권한과 등록된 데이터에 따라 달라집니다.
      </p>
    </div>
  );
}
