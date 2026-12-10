import Icon from "../../../components/ui/Icon.jsx";

// 실제 구현된 조회 Tool 범위 내의 질문 예시이며 접근 권한을 부여하지 않는다.
const questions = [
  {
    title: "설비 검색",
    icon: "settings",
    prompt: "등록된 급수 펌프를 찾아줘.",
  },
  {
    title: "부품 재고 조회",
    icon: "boxes",
    prompt: "등록된 부품과 현재 재고 수량을 알려줘.",
  },
  {
    title: "부족 재고 확인",
    icon: "clipboard-check",
    prompt: "안전재고 미만인 부품을 알려줘.",
  },
  {
    title: "시설 매뉴얼 검색",
    icon: "file-search",
    prompt: "급수 펌프의 점검 방법을 등록된 매뉴얼에서 찾아줘.",
  },
];

export default function SuggestedQuestions({ onSelect, disabled = false }) {
  return (
    <div className="mx-auto my-auto w-full max-w-2xl py-4 sm:py-6">
      <div className="mb-5 text-center">
        <Icon name="sparkles" size={28} className="mx-auto mb-3 text-fixops-primary" />
        <h3 className="text-lg font-bold text-fixops-text sm:text-xl">
          무엇을 도와드릴까요?
        </h3>
        <p className="mt-2 text-sm text-fixops-muted">
          업무에 필요한 질문을 선택하거나 직접 입력해 보세요.
        </p>
      </div>

      <div className="grid grid-cols-1 gap-2 sm:grid-cols-2 sm:gap-3">
        {questions.map(({ title, icon, prompt }) => (
          <button
            key={title}
            type="button"
            disabled={disabled}
            onClick={() => onSelect(prompt)}
            className="flex min-w-0 flex-col items-start gap-2 rounded-xl border border-fixops-border bg-white p-3 text-left transition-colors hover:border-fixops-primary hover:bg-fixops-background focus-visible:outline-2 focus-visible:outline-fixops-primary disabled:cursor-not-allowed disabled:opacity-60 sm:p-4"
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
        {disabled && " 작성 중인 질문을 지우면 추천 질문을 선택할 수 있습니다."}
      </p>
    </div>
  );
}
