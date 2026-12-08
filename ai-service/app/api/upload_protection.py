"""Multipart Parsing 이전에 파일 업로드 요청을 검증하고 서버 자원을 보호"""
import threading

import anyio

from app.api.exception_handlers import build_error_response
from app.rag.pdf_extractor import MAX_PDF_BYTES

# Multipart 요청의 부가 데이터를 고려한 최대 Request Body 크기
MAX_UPLOAD_BODY = MAX_PDF_BYTES + 64 * 1024

# 업로드 요청의 최대 수신 시간(초)
UPLOAD_RECEIVE_TIMEOUT = 30

# 동시에 처리할 수 있는 최대 업로드 요청 수
MAX_CONCURRENT_UPLOADS = 2


class UploadProtectionMiddleware:
    """파일 업로드의 요청 크기, 수신 시간 및 동시 처리 개수를 제한하는 ASGI Middleware"""
    def __init__(self, app):
        """ASGI Application을 전달받고 동시 업로드를 제한할 Semaphore를 생성"""
        self.app = app
        self.slots = threading.BoundedSemaphore(MAX_CONCURRENT_UPLOADS)

    async def __call__(self, scope, receive, send):
        """업로드 요청을 검증하고 검증된 Request Body를 하위 Application으로 전달"""

        # 문서 업로드 API가 아닌 요청은 별도의 검증 없이 전달
        if (scope["type"] != "http" or scope["method"] != "POST"
                or scope["path"].rstrip("/") != "/ai/documents/upload"):

            await self.app(scope, receive, send)
            return

        async def reject(status, code, message):
            """공통 Error Response를 생성하고 클라이언트에게 반환"""
            response = build_error_response(code, message, status)

            # 오류 응답이 Cache에 저장되는 것을 방지
            response.headers["Cache-Control"] = "no-store"

            # 동시 처리 한도를 초과한 경우 재시도 대기 시간을 전달
            if status == 429:
                response.headers["Retry-After"] = "5"

            await response(scope, receive, send)

        # Content-Length Header를 추출
        lengths = [value for key, value in scope["headers"]
                   if key.lower() == b"content-length"]

        if lengths:
            # 중복되거나 유효하지 않은 Content-Length를 거부
            if len(lengths) != 1 or not lengths[0].isdigit():
                await reject(400, "INVALID_INPUT", "잘못된 요청 크기입니다.")
                return

            # 허용된 최대 Request Body 크기를 초과하면 거부
            if len(lengths[0]) > 20 or int(lengths[0]) > MAX_UPLOAD_BODY:
                await reject(413, "PAYLOAD_TOO_LARGE", "허용된 파일 크기를 초과했습니다.")
                return

        # 대기하지 않고 Semaphore 획득을 시도
        # 동시 업로드 처리 한도를 초과하면 요청을 거부
        if not self.slots.acquire(blocking=False):
            await reject(429, "RATE_LIMITED", "문서 처리 중입니다. 잠시 후 다시 시도해 주세요.")
            return

        try:
            body = bytearray()

            try:
                # Request Body 수신에 Timeout을 적용
                with anyio.fail_after(UPLOAD_RECEIVE_TIMEOUT):
                    while True:
                        message = await receive()

                        # 클라이언트 연결이 종료되면 요청 처리를 중단
                        if message["type"] == "http.disconnect":
                            return

                        chunk = message.get("body", b"")

                        # 실제 수신된 데이터의 누적 크기를 검증
                        if len(body) + len(chunk) > MAX_UPLOAD_BODY:
                            await reject(413, "PAYLOAD_TOO_LARGE", "허용된 파일 크기를 초과했습니다.")
                            return

                        body.extend(chunk)

                        # 추가로 수신할 Request Body가 없으면 반복을 종료
                        if not message.get("more_body", False):
                            break

            except TimeoutError:
                await reject(408, "REQUEST_TIMEOUT", "파일 수신 시간이 초과되었습니다.")
                return

            payload = bytes(body)
            del body
            delivered = False

            async def replay():
                """검증 과정에서 수신한 Request Body를 하위 Application에 한 번 전달"""
                nonlocal delivered, payload

                if not delivered:
                    delivered = True
                    message = {"type": "http.request", "body": payload, "more_body": False}
                    payload = b""
                    return message

                # 검증된 Request Body를 사용하여 기존 요청 처리 과정을 진행
                return await receive()

            await self.app(scope, replay, send)

        finally:
            # 요청의 성공, 실패 및 취소 여부와 관계없이 Semaphore를 반환
            self.slots.release()
