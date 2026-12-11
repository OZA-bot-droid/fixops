import { useEffect, useRef, useState } from "react";

import { fetchWorkOrderPartImage } from "../api/workOrderInventoryApi";

// 이미지 확장자
const EXT = {
  "image/jpeg": "jpg",
  "image/png": "png",
  "image/webp": "webp",
};

/**
 * 작업 상세페이지 전용 부품 이미지 컴포넌트.
 *
 * Inventory 전역 scope를 사용하지 않고
 * 현재 작업의 조직 및 단지 정보를 명시적으로 전달한다.
 */
export function WorkOrderPartImage({ part, scope }) {
  const { organizationId, complexId } = scope;
  const { id, hasImage } = part;

  // 조직·단지·부품 변경 시 컴포넌트 재생성
  const key = JSON.stringify([organizationId, complexId, id]);

  // 등록된 사진이 없는 경우 조회하지 않는다.
  if (!hasImage) {
    return null;
  }

  return (
    <ScopedPartImage
      key={key}
      part={part}
      organizationId={organizationId}
      complexId={complexId}
    />
  );
}

/**
 * 부품 사진 조회, 썸네일 표시, 확대 보기 및 다운로드
 */
function ScopedPartImage({ part, organizationId, complexId }) {
  const [image, setImage] = useState(null);
  const [failed, setFailed] = useState(false);
  const [open, setOpen] = useState(false);

  const dialogRef = useRef(null);

  const partId = part.id;

  // =====================================================
  // 1. 부품 사진 조회
  useEffect(() => {
    const controller = new AbortController();

    let url;

    fetchWorkOrderPartImage(
      {
        organizationId,
        complexId,
      },
      partId,
      controller.signal,
    )
      .then((blob) => {
        // 이미 요청이 취소된 경우 처리하지 않는다.
        if (controller.signal.aborted) {
          return;
        }

        // 이미지 데이터 검증
        if (!(blob instanceof Blob) || !blob.size) {
          throw new Error("부품 사진 데이터가 비어 있습니다.");
        }

        // Blob 데이터를 이미지 표시용 URL로 변환
        url = URL.createObjectURL(blob);

        setImage({
          url,
          type: blob.type,
        });
      })
      .catch(() => {
        if (!controller.signal.aborted) {
          setFailed(true);
        }
      });

    // 컴포넌트 종료 시 요청 취소 및 메모리 해제
    return () => {
      controller.abort();

      if (url) {
        URL.revokeObjectURL(url);
      }
    };
  }, [organizationId, complexId, partId]);

  // =====================================================
  // 2. 사진 확대 보기
  useEffect(() => {
    const dialog = dialogRef.current;

    if (open && dialog && !dialog.open) {
      dialog.showModal();
    }

    return () => {
      if (dialog?.open) {
        dialog.close();
      }
    };
  }, [open]);

  // =====================================================
  // 3. 사진 조회 실패
  if (failed) {
    return (
      <span
        className="
          grid h-full place-items-center
          text-[10px] text-fixops-muted
        "
      >
        사진 없음
      </span>
    );
  }

  // =====================================================
  // 4. 사진 조회 중
  if (!image) {
    return (
      <div
        className="
          h-full w-full animate-pulse
          bg-fixops-background
        "
      />
    );
  }

  // =====================================================
  // 5. 사진 표시
  return (
    <>
      {/* 부품 사진 썸네일 */}
      <button
        type="button"
        onClick={() => setOpen(true)}
        aria-label="부품 사진 크게 보기"
        className="h-full w-full"
      >
        <img
          src={image.url}
          alt={`${part.name} 사진`}
          onError={() => {
            setOpen(false);
            setFailed(true);
          }}
          className="h-full w-full object-cover"
        />
      </button>

      {/* 부품 사진 확대 보기 */}
      {open && (
        <dialog
          ref={dialogRef}
          aria-label="부품 사진"
          onCancel={(event) => {
            event.preventDefault();
            setOpen(false);
          }}
          onClick={(event) => {
            if (event.target === event.currentTarget) {
              setOpen(false);
            }
          }}
          className="
            m-auto w-[95vw] max-w-[640px]
            rounded-2xl bg-white p-5
            shadow-2xl backdrop:bg-slate-900/55
          "
        >
          {/* 확대 화면 상단 */}
          <div className="flex items-start justify-between gap-3">
            <div className="min-w-0">
              <h2 className="text-xl font-bold">부품 사진</h2>

              <p
                className="
                  mt-2 truncate text-sm
                  text-fixops-muted
                "
              >
                {part.sku} · {part.name}
              </p>
            </div>

            <div className="flex shrink-0 items-center gap-2">
              {/* 사진 다운로드 */}
              <a
                href={image.url}
                download={`${part.sku || "part"}.${EXT[image.type] || "jpg"}`}
                className="
                  rounded-lg border border-fixops-border
                  px-3 py-2 text-[13px] font-semibold
                "
              >
                다운로드
              </a>

              {/* 확대 화면 닫기 */}
              <button
                type="button"
                onClick={() => setOpen(false)}
                aria-label="닫기"
                className="text-2xl"
              >
                ×
              </button>
            </div>
          </div>

          {/* 확대 이미지 */}
          <img
            src={image.url}
            alt={`${part.name} 사진`}
            className="
              mt-5 max-h-[70vh] w-full
              rounded-lg object-contain
            "
          />
        </dialog>
      )}
    </>
  );
}
