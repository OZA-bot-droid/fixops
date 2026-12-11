import { useEffect, useRef, useState } from "react";

import { Alert, Button } from "../../../components/ui";

// 최대 사진 첨부 개수
const MAX_COUNT = 3;

// 사진 한 장당 최대 크기 (5MiB)
const MAX_SIZE = 5 * 1024 * 1024;

// 허용 이미지 MIME 타입
const ALLOWED_TYPES = ["image/jpeg", "image/png", "image/webp"];

// 파일 크기 표시
function formatFileSize(size) {
  if (size >= 1024 * 1024) {
    return `${(size / (1024 * 1024)).toFixed(1)} MB`;
  }

  if (size >= 1024) {
    return `${(size / 1024).toFixed(1)} KB`;
  }

  return `${size} B`;
}

// 사진 선택 컴포넌트
export function PhotoPicker({ files, onChange, disabled = false }) {
  // 숨겨진 파일 선택 필드 참조
  const inputRef = useRef(null);

  // 사진 검증 오류
  const [error, setError] = useState("");

  // 사진 미리보기
  const [previews, setPreviews] = useState([]);

  // 사진 미리보기 URL 생성 및 메모리 해제
  useEffect(() => {
    const next = files.map((file) => ({
      file,
      url: URL.createObjectURL(file),
    }));

    setPreviews(next);

    // 사진 변경 또는 컴포넌트 종료 시 메모리 해제
    return () => {
      next.forEach(({ url }) => {
        URL.revokeObjectURL(url);
      });
    };
  }, [files]);

  // 사진 선택
  function selectFiles(event) {
    const selected = Array.from(event.target.files ?? []);

    // 동일 파일을 제거한 후 다시 선택할 수 있도록 초기화
    event.target.value = "";

    if (disabled || selected.length === 0) {
      return;
    }

    setError("");

    const next = [...files];

    for (const file of selected) {
      // 1. 이미지 형식 검증
      if (!ALLOWED_TYPES.includes(file.type)) {
        setError("JPEG, PNG, WebP 형식의 사진만 등록할 수 있습니다.");

        return;
      }

      // 2. 빈 파일 검증
      if (file.size <= 0) {
        setError("내용이 없는 사진은 등록할 수 없습니다.");

        return;
      }

      // 3. 최대 파일 크기 검증
      if (file.size > MAX_SIZE) {
        setError(`"${file.name}" 사진의 크기가 5MB를 초과합니다.`);

        return;
      }

      // 4. 동일 파일 중복 선택 방지
      const duplicate = next.some(
        (old) =>
          old.name === file.name &&
          old.size === file.size &&
          old.lastModified === file.lastModified,
      );

      if (!duplicate) {
        next.push(file);
      }
    }

    // 5. 최대 첨부 개수 검증
    if (next.length > MAX_COUNT) {
      setError("사진은 최대 3장까지 첨부할 수 있습니다.");

      return;
    }

    // 6. 부모 컴포넌트의 파일 목록 갱신
    onChange(next);
  }

  // =====================================================
  // 개별 사진 제거
  // =====================================================

  function removeFile(index) {
    if (disabled) {
      return;
    }

    setError("");

    onChange(files.filter((_, i) => i !== index));
  }

  // =====================================================
  // 전체 사진 제거
  // =====================================================

  function removeAll() {
    if (disabled) {
      return;
    }

    setError("");

    onChange([]);
  }

  return (
    <section className="grid gap-3">
      {/* 사진 첨부 제목 및 현재 사진 개수 */}
      <div className="flex items-center justify-between">
        <p className="text-sm font-semibold">사진 첨부</p>

        <span className="text-xs text-fixops-muted">
          {files.length} / {MAX_COUNT}장
        </span>
      </div>

      {/* 숨겨진 파일 선택 필드 */}
      <input
        ref={inputRef}
        type="file"
        accept="image/jpeg,image/png,image/webp"
        multiple
        disabled={disabled}
        onChange={selectFiles}
        className="hidden"
      />

      {/* 사진 미리보기 영역 */}
      <div className="grid grid-cols-3 gap-2">
        {previews.map(({ file, url }, index) => (
          <div
            key={`${file.name}:` + `${file.lastModified}:${index}`}
            className="min-w-0 overflow-hidden rounded-xl border"
          >
            {/* 사진 및 제거 버튼 */}
            <div className="relative">
              <img
                src={url}
                alt={`첨부 사진 ${index + 1}`}
                className="aspect-square w-full object-cover"
              />

              <button
                type="button"
                disabled={disabled}
                onClick={() => removeFile(index)}
                aria-label={`사진 ${index + 1} 제거`}
                className={
                  "absolute right-1 top-1 " +
                  "rounded-full bg-black/60 " +
                  "px-2 py-1 text-xs text-white " +
                  "hover:bg-black/80 " +
                  "disabled:opacity-50"
                }
              >
                ✕
              </button>
            </div>

            {/* 파일 정보 */}
            <div className="grid gap-1 p-2">
              <p className="truncate text-xs font-medium" title={file.name}>
                {file.name}
              </p>

              <p className="text-xs text-fixops-muted">
                {formatFileSize(file.size)}
              </p>
            </div>
          </div>
        ))}

        {/* 사진 추가 버튼 */}
        {files.length < MAX_COUNT && (
          <button
            type="button"
            disabled={disabled}
            onClick={() => inputRef.current?.click()}
            className={
              "flex aspect-square flex-col " +
              "items-center justify-center gap-2 " +
              "rounded-xl border border-dashed " +
              "text-fixops-muted " +
              "hover:bg-fixops-background " +
              "disabled:cursor-not-allowed " +
              "disabled:opacity-50"
            }
          >
            <span className="text-2xl">＋</span>

            <span className="text-xs">사진 추가</span>
          </button>
        )}
      </div>

      {/* 첨부 정책 안내 및 전체 제거 */}
      <div className="flex flex-wrap items-center justify-between gap-2">
        <p className="text-xs text-fixops-muted">
          JPEG, PNG, WebP · 최대 3장 · 장당 5MB 이하
        </p>

        {files.length > 0 && (
          <Button
            type="button"
            variant="secondary"
            disabled={disabled}
            onClick={removeAll}
          >
            전체 제거
          </Button>
        )}
      </div>

      {/* 사진 검증 오류 */}
      {error && <Alert tone="error">{error}</Alert>}
    </section>
  );
}
