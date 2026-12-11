import { useEffect, useRef, useState } from "react";
import { workOrderPhotos } from "../api/workOrderPhotoApi";

// 사진 확대 보기
function PhotoViewer({ photos, selectedIndex, onChange, onClose }) {
  const dialogRef = useRef(null);

  const photo = photos[selectedIndex];

  useEffect(() => {
    const dialog = dialogRef.current;

    if (dialog && !dialog.open) {
      dialog.showModal();
    }

    return () => {
      if (dialog?.open) {
        dialog.close();
      }
    };
  }, []);

  if (!photo) {
    return null;
  }

  return (
    <dialog
      ref={dialogRef}
      onCancel={(event) => {
        event.preventDefault();
        onClose();
      }}
      onClick={(event) => {
        if (event.target === event.currentTarget) {
          onClose();
        }
      }}
      className="
        m-auto w-[95vw] max-w-5xl
        overflow-hidden rounded-xl
        bg-black p-0 text-white
        backdrop:bg-black/70
      "
    >
      <div className="p-4">
        {/* 확대 화면 상단 */}
        <div className="mb-4 flex items-center justify-between">
          <span className="text-sm font-medium">
            첨부 사진 {selectedIndex + 1} / {photos.length}
          </span>
          <button
            type="button"
            onClick={onClose}
            aria-label="사진 확대 보기 닫기"
            className="rounded-md px-3 py-1 text-xl hover:bg-white/10"
          >
            ×
          </button>
        </div>

        {/* 실제 이미지 */}
        <img
          src={photo.url}
          alt={`첨부 사진 ${selectedIndex + 1}`}
          className="
            mx-auto max-h-[70vh] w-full
            object-contain
          "
        />

        {/* 이전 / 다음 사진 */}
        <div className="mt-4 flex items-center justify-between">
          <button
            type="button"
            disabled={selectedIndex === 0}
            onClick={() => onChange(selectedIndex - 1)}
            className="
              rounded-md border border-white/30
              px-4 py-2 text-sm
              disabled:cursor-not-allowed
              disabled:opacity-30
            "
          >
            이전
          </button>

          <span className="text-sm text-white/70">
            {selectedIndex + 1} / {photos.length}
          </span>

          <button
            type="button"
            disabled={selectedIndex === photos.length - 1}
            onClick={() => onChange(selectedIndex + 1)}
            className="
              rounded-md border border-white/30
              px-4 py-2 text-sm
              disabled:cursor-not-allowed
              disabled:opacity-30
            "
          >
            다음
          </button>
        </div>
      </div>
    </dialog>
  );
}

// 사진 목록 조회 컴포넌트
export default function RecordPhotos({
  kind,
  id,
  mine = false,
  title = "첨부 사진",
}) {
  const [photos, setPhotos] = useState([]);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState("");
  const [retryKey, setRetryKey] = useState(0);
  const [selectedIndex, setSelectedIndex] = useState(null);

  useEffect(() => {
    setPhotos([]);
    setError("");
    setSelectedIndex(null);

    if (!id) {
      setLoading(false);
      return;
    }

    const controller = new AbortController();

    // 생성한 이미지 URL 관리
    const objectUrls = [];

    let active = true;

    async function loadPhotos() {
      setLoading(true);

      try {
        // 1. 사진 목록 조회
        const result = await workOrderPhotos.list(
          kind,
          id,
          mine,
          controller.signal,
        );

        if (!active) {
          return;
        }

        if (!Array.isArray(result)) {
          throw new Error("사진 목록 응답 형식이 올바르지 않습니다.");
        }

        // 2. 사진 출처 및 표시 순서 정렬
        const sourceOrder = {
          REPORT: 0,
          WORK_ORDER: 1,
        };

        const sortedPhotos = [...result].sort((a, b) => {
          const sourceA = sourceOrder[a.source] ?? 99;
          const sourceB = sourceOrder[b.source] ?? 99;

          // 사진 출처 기준 정렬
          if (sourceA !== sourceB) {
            return sourceA - sourceB;
          }

          // 동일한 출처에서는 position 기준 정렬
          return a.position - b.position;
        });

        // 3. 개별 이미지 병렬 조회
        const loadedPhotos = await Promise.all(
          sortedPhotos.map(async (photo) => {
            const photoId = photo.id ?? photo.photoId;

            try {
              const blob = await workOrderPhotos.image(
                kind,
                id,
                photoId,
                mine,
                controller.signal,
              );

              if (!active) {
                return null;
              }

              if (!(blob instanceof Blob) || blob.size === 0) {
                throw new Error("이미지 데이터가 올바르지 않습니다.");
              }

              // 4. 이미지 표시용 임시 URL 생성
              const url = URL.createObjectURL(blob);

              objectUrls.push(url);

              return {
                ...photo,
                id: photoId,
                url,
                failed: false,
              };
            } catch {
              if (!active) {
                return null;
              }

              return {
                ...photo,
                id: photoId,
                url: null,
                failed: true,
              };
            }
          }),
        );

        // 5. 조회 결과 저장
        if (active) {
          setPhotos(loadedPhotos.filter(Boolean));
        }
      } catch {
        if (active) {
          setError("첨부 사진을 불러오지 못했습니다.");
        }
      } finally {
        if (active) {
          setLoading(false);
        }
      }
    }

    loadPhotos();

    // 6. 컴포넌트 종료 또는 조회 대상 변경
    return () => {
      active = false;

      // 진행 중인 API 요청 취소
      controller.abort();

      // 생성된 이미지 URL 메모리 해제
      objectUrls.forEach((url) => {
        URL.revokeObjectURL(url);
      });
    };
  }, [kind, id, mine, retryKey]);

  // 정상 조회된 사진만 확대 대상에 포함
  const availablePhotos = photos.filter((photo) => photo.url && !photo.failed);

  const hasFailedPhotos = photos.some((photo) => photo.failed);

  function openPhoto(photoId) {
    const index = availablePhotos.findIndex((photo) => photo.id === photoId);

    if (index >= 0) {
      setSelectedIndex(index);
    }
  }

  function markPhotoFailed(photoId) {
    setPhotos((previous) =>
      previous.map((photo) =>
        photo.id === photoId ? { ...photo, failed: true } : photo,
      ),
    );

    setSelectedIndex(null);
  }

  function retry() {
    setRetryKey((previous) => previous + 1);
  }

  return (
    <section className="mt-4 border-t border-fixops-border pt-4">
      {/* 사진 영역 제목 */}
      <div className="mb-3 flex items-center justify-between">
        <div className="flex items-center gap-2">
          <h3 className="text-sm font-semibold">{title}</h3>

          {!loading && !error && (
            <span className="text-xs text-fixops-muted">{photos.length}장</span>
          )}
        </div>

        {(error || hasFailedPhotos) && (
          <button
            type="button"
            onClick={retry}
            className="text-xs text-fixops-primary hover:underline"
          >
            다시 조회
          </button>
        )}
      </div>

      {/* 조회 중 */}
      {loading && (
        <div className="py-6 text-center text-sm text-fixops-muted">
          사진을 불러오는 중입니다.
        </div>
      )}

      {/* 목록 조회 실패 */}
      {!loading && error && (
        <div className="rounded-lg bg-red-50 p-3 text-sm text-red-600">
          {error}
        </div>
      )}

      {/* 사진이 없는 경우 */}
      {!loading && !error && photos.length === 0 && (
        <div
          className="
            rounded-lg border border-dashed
            border-fixops-border
            py-6 text-center
            text-sm text-fixops-muted
          "
        >
          첨부된 사진이 없습니다.
        </div>
      )}

      {/* 사진 목록 */}
      {!loading && !error && photos.length > 0 && (
        <div className="grid grid-cols-2 gap-3 sm:grid-cols-3">
          {photos.map((photo, index) => (
            <div key={photo.id}>
              {/* 사진 조회 실패 */}
              {photo.failed ? (
                <div
                  className="
              flex aspect-square items-center
              justify-center rounded-lg
              border border-fixops-border
              bg-fixops-background
              p-2 text-center text-xs
              text-fixops-muted
            "
                >
                  사진을 불러오지 못했습니다.
                </div>
              ) : (
                <button
                  type="button"
                  onClick={() => openPhoto(photo.id)}
                  className="
              block aspect-square w-full
              overflow-hidden rounded-lg
              border border-fixops-border
              bg-fixops-background
              hover:opacity-90
            "
                >
                  <img
                    src={photo.url}
                    alt={`첨부 사진 ${index + 1}`}
                    onError={() => markPhotoFailed(photo.id)}
                    className="h-full w-full object-cover"
                  />
                </button>
              )}

              {/* 사진 표시 번호 */}
              <p className="mt-1 text-center text-xs text-fixops-muted">
                사진 {index + 1}
              </p>
            </div>
          ))}
        </div>
      )}

      {/* 사진 확대 보기 */}
      {selectedIndex !== null && availablePhotos[selectedIndex] && (
        <PhotoViewer
          photos={availablePhotos}
          selectedIndex={selectedIndex}
          onChange={setSelectedIndex}
          onClose={() => setSelectedIndex(null)}
        />
      )}
    </section>
  );
}
