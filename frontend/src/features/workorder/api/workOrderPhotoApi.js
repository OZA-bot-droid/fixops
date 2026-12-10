import api, { unwrap } from "../../../api/client";

const W = "/work-orders";

// 사진 업로드 및 원본 조회 제한 시간
const PHOTO_TIMEOUT = 60000;

// =====================================================
// Multipart FormData 생성
// 사진이 포함된 경우 JSON과 이미지 파일을 함께 전송해야 하므로 multipart/form-data를 사용
function createFormData(request, images = [], replaceImages = false) {
  const formData = new FormData();

  // 기존 신고 및 작업지시 DTO를 JSON으로 전송
  formData.append(
    "request",
    new Blob([JSON.stringify(request)], {
      type: "application/json",
    }),
  );

  // 첨부 사진 등록
  images.forEach((image) => {
    formData.append("images", image, image.name);
  });

  // 신고 수정 시 기존 사진 교체 여부
  if (replaceImages) {
    formData.append("replaceImages", "true");
  }

  return formData;
}

// =====================================================
// 사진 조회 경로 생성
function photoPath(kind, id, mine = false) {
  // 신고 사진 조회
  if (kind === "report") {
    return mine ? `${W}/report/my/${id}/photos` : `${W}/report/${id}/photos`;
  }

  // 작업지시 사진 조회
  if (kind === "workorder") {
    return `${W}/${id}/photos`;
  }

  throw new Error("지원하지 않는 사진 조회 유형입니다.");
}

// =====================================================
// 신고 및 작업지시 사진 API
export const workOrderPhotos = {
  // 1. 사진 포함 신고 등록
  createReport: (request, images = []) =>
    api
      .post(`${W}/report/create`, createFormData(request, images), {
        timeout: PHOTO_TIMEOUT,
      })
      .then(unwrap),

  // 2. 신고 수정 및 사진 교체
  updateReport: (id, request, images = [], replaceImages = false) =>
    api
      .patch(
        `${W}/report/${id}`,
        createFormData(request, images, replaceImages),
        {
          timeout: PHOTO_TIMEOUT,
        },
      )
      .then(unwrap),

  // 3. 사진 포함 작업지시 등록
  createWorkOrder: (request, images = []) =>
    api
      .post(W, createFormData(request, images), {
        timeout: PHOTO_TIMEOUT,
      })
      .then(unwrap),

  // 4. 신고 및 작업지시 사진 목록 조회
  list: (kind, id, mine = false, signal) =>
    api
      .get(photoPath(kind, id, mine), {
        signal,
      })
      .then(unwrap),

  // 5. 신고 및 작업지시 사진 원본 조회
  image: (kind, id, photoId, mine = false, signal) =>
    api
      .get(`${photoPath(kind, id, mine)}/${photoId}`, {
        responseType: "blob",
        signal,
        timeout: PHOTO_TIMEOUT,
      })
      .then((response) => response.data),
};
