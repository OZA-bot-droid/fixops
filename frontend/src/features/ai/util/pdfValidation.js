// AI Service의 pdf_extractor.py 및 documents.py 업로드 제한과 동일하게 유지한다.
const MAX_PDF_BYTES = 10 * 1024 * 1024;

export async function validatePdfFile(file) {
  // 브라우저 MIME 정보는 비어 있거나 실제 파일과 다를 수 있으므로 확장자와 시그니처를 확인한다.
  if (file.name.length <= 4 || !file.name.toLowerCase().endsWith(".pdf") || /[\\/]/.test(file.name)) {
    return "유효한 PDF 파일(.pdf)을 선택해 주세요.";
  }

  if (file.size === 0) return "빈 PDF 파일은 등록할 수 없습니다.";

  if (file.size > MAX_PDF_BYTES) {
    return "PDF 파일은 최대 10 MiB까지 등록할 수 있습니다.";
  }

  // 원본 전체를 메모리에 읽지 않고 서버와 동일한 첫 5바이트(%PDF-)만 확인한다.
  const header = new Uint8Array(await file.slice(0, 5).arrayBuffer());
  if (header.length !== 5 || ![37, 80, 68, 70, 45].every((byte, index) => header[index] === byte)) {
    return "PDF 파일 형식이 올바르지 않습니다.";
  }

  // 페이지 수, 암호화 여부, 텍스트 및 중복 검사는 기존 서버 검증을 사용한다.
  return "";
}
