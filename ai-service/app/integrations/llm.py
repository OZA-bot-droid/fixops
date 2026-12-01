from langchain_openai import ChatOpenAI

from app.core.config import get_settings

# 관심사의 분리(Separation of Concerns)
# config.py는 환경 설정을 담당
# llm.py는 해당 설정을 이용해 LLM 객체를 생성하는 역할 담당
# 각 파일이 자신의 책임을 분리해서 관리하기 때문에 유지보수가 쉬워짐

# 모델 호출에 사용할 객체를 생성해 반환하는 함수
def get_llm():
    """Agent가 사용할 LLM Client를 생성한다."""
    settings = get_settings()
    return ChatOpenAI(
        model=settings.openai_model,
        api_key=settings.openai_api_key,
        timeout=settings.llm_timeout_seconds,   # 개별 OpenAI API 요청의 제한 시간
        max_retries=settings.llm_max_retries,   # client가 재시도 가능한 실패를 만났을 때의 최대 재시도 횟수를 설정
    )
