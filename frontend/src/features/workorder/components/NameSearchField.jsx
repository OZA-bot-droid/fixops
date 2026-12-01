import { useEffect, useRef, useState } from "react";
import { Field } from "../../../components/ui";

export function NameSearchField({
  label,
  placeholder,
  options,
  keyword,
  value,
  onKeywordChange,
  onChange,
  loading = false,
  error = "",
}) {
  // 자동완성 목록 표시 여부
  const [open, setOpen] = useState(false);

  // 컴포넌트 영역 참조
  const containerRef = useRef(null);

  // 검색어 정규화
  const normalize = (text) =>
    String(text ?? "")
      .replace(/\s+/g, "")
      .toLowerCase();

  const normalized = normalize(keyword);

  // 검색어와 일치하는 후보 목록
  const filtered = options.filter((item) =>
    normalize(item.label).includes(normalized),
  );

  // 컴포넌트 외부 클릭 시 자동완성 목록 닫기
  useEffect(() => {
    function handleOutsideClick(e) {
      if (containerRef.current && !containerRef.current.contains(e.target)) {
        setOpen(false);
      }
    }

    document.addEventListener("mousedown", handleOutsideClick);

    return () => {
      document.removeEventListener("mousedown", handleOutsideClick);
    };
  }, []);

  // 후보 선택
  function selectItem(item) {
    // 화면에는 이름 표시
    onKeywordChange(item.label);

    // 실제 검색 조건에는 ID 저장
    onChange(String(item.id));

    // 자동완성 목록 닫기
    setOpen(false);
  }

  return (
    <div
      ref={containerRef}
      className="relative min-w-0"
      onBlur={(e) => {
        if (!e.currentTarget.contains(e.relatedTarget)) {
          setOpen(false);
        }
      }}
      onKeyDown={(e) => {
        if (e.key === "Escape") {
          setOpen(false);
        }
      }}
    >
      {/* 이름 검색 입력란 */}
      <Field
        label={label}
        placeholder={loading ? "조회 중…" : error ? "조회 실패" : placeholder}
        value={keyword}
        disabled={loading || Boolean(error)}
        autoComplete="off"
        onFocus={() => setOpen(true)}
        onChange={(e) => {
          // 입력한 검색어 저장
          onKeywordChange(e.target.value);

          // 기존에 선택한 ID 초기화
          onChange("");

          // 자동완성 목록 표시
          setOpen(true);
        }}
      />

      {/* 자동완성 후보 목록 */}
      {open && normalized && !loading && !error && (
        <div
          className="
              absolute left-0 right-0 top-full z-30 mt-1
              max-h-60 overflow-y-auto
              rounded-lg border border-fixops-border
              bg-white shadow-lg
            "
        >
          {filtered.length > 0 ? (
            filtered.map((item) => (
              <button
                key={item.id}
                type="button"
                onClick={() => selectItem(item)}
                className={`
                    block w-full px-4 py-3
                    text-left text-[13px]
                    transition-colors
                    hover:bg-fixops-background
                    ${
                      String(value) === String(item.id)
                        ? "bg-blue-50 font-semibold text-fixops-primary"
                        : "text-fixops-text"
                    }
                  `}
              >
                {item.label}
              </button>
            ))
          ) : (
            <p className="px-4 py-3 text-xs text-fixops-muted">
              일치하는 검색 결과가 없습니다.
            </p>
          )}
        </div>
      )}
    </div>
  );
}
