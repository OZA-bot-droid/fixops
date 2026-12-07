import { useEffect, useRef, useState } from "react";
import { Button } from "../../../components/ui";
import { todayKST, monthDate } from "../utils/dateTime";

const WEEKDAYS = ["일", "월", "화", "수", "목", "금", "토"];

// 조회 가능한 연도 선택 범위
const YEARS = Array.from({ length: 201 }, (_, i) => 1900 + i);

export function CalendarDatePicker({ value, onChange }) {
  const [open, setOpen] = useState(false);

  // 미니 캘린더에서 조회 중인 월
  const [month, setMonth] = useState(value.slice(0, 7));

  const containerRef = useRef(null);
  const triggerRef = useRef(null);

  // 미니 캘린더 열기 / 닫기
  function toggle() {
    if (!open) {
      setMonth(value.slice(0, 7));
    }

    setOpen((v) => !v);
  }

  // 외부 클릭 및 ESC 입력 시 닫기
  useEffect(() => {
    if (!open) return;

    function handleOutside(e) {
      if (!containerRef.current?.contains(e.target)) {
        setOpen(false);
      }
    }

    function handleKeyDown(e) {
      if (e.key === "Escape") {
        setOpen(false);
        triggerRef.current?.focus();
      }
    }

    document.addEventListener("pointerdown", handleOutside);

    document.addEventListener("keydown", handleKeyDown);

    return () => {
      document.removeEventListener("pointerdown", handleOutside);

      document.removeEventListener("keydown", handleKeyDown);
    };
  }, [open]);

  // 현재 연도 및 월
  const year = Number(month.slice(0, 4));

  const monthNumber = Number(month.slice(5, 7));

  // 해당 월의 마지막 날짜
  const next = monthDate(month, 1);

  const days = new Date(
    Date.UTC(Number(next.slice(0, 4)), Number(next.slice(5, 7)) - 1, 0),
  ).getUTCDate();

  // 해당 월의 첫 번째 요일
  const offset = new Date(`${month}-01T00:00:00Z`).getUTCDay();

  // 오늘 날짜
  const today = todayKST();

  // 연도 변경
  function changeYear(nextYear) {
    setMonth(`${nextYear}-${String(monthNumber).padStart(2, "0")}`);
  }

  // 월 변경
  function changeMonth(nextMonth) {
    setMonth(`${year}-${String(nextMonth).padStart(2, "0")}`);
  }

  // 날짜 선택
  function selectDate(date) {
    onChange(date);

    setOpen(false);

    triggerRef.current?.focus();
  }

  return (
    <div ref={containerRef} className="relative">
      {/* 캘린더 열기 버튼 */}
      <button
        ref={triggerRef}
        type="button"
        onClick={toggle}
        aria-label="조회 날짜 선택"
        aria-expanded={open}
        title="조회 날짜 선택"
        className="inline-flex h-10 w-10 items-center justify-center rounded-lg border border-fixops-border bg-white text-fixops-text hover:bg-fixops-background"
      >
        <svg
          viewBox="0 0 24 24"
          className="h-5 w-5"
          fill="none"
          stroke="currentColor"
          strokeWidth="1.8"
          strokeLinecap="round"
          strokeLinejoin="round"
          aria-hidden="true"
        >
          <rect x="3" y="5" width="18" height="16" rx="2" />

          <path d="M16 3v4M8 3v4M3 10h18" />
        </svg>
      </button>

      {/* 미니 캘린더 */}
      {open && (
        <div
          role="group"
          aria-label="조회 날짜 선택"
          className="absolute right-0 top-full z-30 mt-2 w-[300px] max-w-[calc(100vw-32px)] rounded-xl border border-fixops-border bg-white p-4 shadow-lg"
        >
          {/* 연도 및 월 선택 */}
          <div className="mb-4 grid grid-cols-2 gap-2">
            <select
              aria-label="연도 선택"
              value={year}
              onChange={(e) => changeYear(Number(e.target.value))}
              className="h-9 rounded-lg border border-fixops-border bg-white px-2 text-sm"
            >
              {YEARS.map((y) => (
                <option key={y} value={y}>
                  {y}년
                </option>
              ))}
            </select>

            <select
              aria-label="월 선택"
              value={monthNumber}
              onChange={(e) => changeMonth(Number(e.target.value))}
              className="h-9 rounded-lg border border-fixops-border bg-white px-2 text-sm"
            >
              {Array.from({ length: 12 }, (_, i) => i + 1).map((m) => (
                <option key={m} value={m}>
                  {m}월
                </option>
              ))}
            </select>
          </div>

          {/* 요일 및 날짜 */}
          <div className="grid grid-cols-7 gap-1">
            {WEEKDAYS.map((day, i) => (
              <div
                key={day}
                className={`py-1 text-center text-xs font-semibold ${
                  i === 0
                    ? "text-fixops-danger"
                    : i === 6
                      ? "text-fixops-primary"
                      : "text-fixops-muted"
                }`}
              >
                {day}
              </div>
            ))}

            {/* 해당 월의 빈 날짜 영역 */}
            {Array.from({ length: offset }, (_, i) => (
              <div key={`empty-${i}`} />
            ))}

            {/* 실제 날짜 */}
            {Array.from({ length: days }, (_, i) => {
              const date = `${month}-${String(i + 1).padStart(2, "0")}`;

              const selected = date === value;

              const isToday = date === today;

              return (
                <button
                  key={date}
                  type="button"
                  aria-label={date}
                  aria-pressed={selected}
                  aria-current={isToday ? "date" : undefined}
                  onClick={() => selectDate(date)}
                  className={`flex h-9 items-center justify-center rounded-lg text-xs font-medium ${
                    selected
                      ? "bg-blue-600 text-white"
                      : isToday
                        ? "border border-blue-500 bg-blue-50 text-blue-700"
                        : "hover:bg-fixops-background"
                  }`}
                >
                  {i + 1}
                </button>
              );
            })}
          </div>

          {/* 하단 오늘 버튼 */}
          <div className="mt-3 border-t border-fixops-border pt-3">
            <Button
              type="button"
              variant="secondary"
              className="w-full"
              onClick={() => selectDate(todayKST())}
            >
              오늘
            </Button>
          </div>
        </div>
      )}
    </div>
  );
}
