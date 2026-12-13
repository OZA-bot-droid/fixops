"""Stream the final answer only after the Agent has completed evidence lookup."""
from contextlib import aclosing

from fastapi import HTTPException
from langchain_core.messages import SystemMessage

from app.agent.privacy import minimize_message
from app.agent.token_budget import estimate_input_tokens
from app.observability.spans import operation_span


def validate_answer_completion(message) -> None:
    """모델의 답변 생성이 비정상적으로 종료되었는지 검증."""
    finish_reason = message.response_metadata.get(
        "finish_reason"
    )

    if finish_reason == "length":
        raise HTTPException(
            status_code=503,
            detail="AI 답변이 출력 한도에 도달했습니다.",
        )

    if finish_reason == "content_filter":
        raise HTTPException(
            status_code=503,
            detail="AI 답변 생성이 중단되었습니다.",
        )


def validate_answer_content(answer: str) -> None:
    """최종 답변에 유효한 문자열 내용이 존재하는지 검증."""
    if not isinstance(answer, str) or not answer.strip():
        raise HTTPException(
            status_code=503,
            detail="AI 최종 답변이 비어 있습니다.",
        )


async def stream_final_answer(
    *,
    model,
    messages,
    system_text: str,
    model_name: str,
    input_budget: int,
    on_event,
) -> str:
    # Keep tool-call / tool-result pairs, but discard the terminal planning
    # message. Never pass the planning-only system instruction to this call.
    if not messages or messages[-1].type != "ai" or messages[-1].tool_calls:
        raise HTTPException(503, "AI 업무 조회를 완료하지 못했습니다.")

    context = [
        minimize_message(message)
        for message in messages[:-1]
        if message.type != "system"
    ]
    system = SystemMessage(content=system_text + (
        " 업무 조회 단계가 종료되었습니다. 더 이상 Tool을 호출할 수 없습니다. "
        "이번 요청의 실제 조회 결과를 근거로 사용자에게 최종 답변을 작성하세요. "
        "조회 결과가 없거나 실패했으면 그 사실을 밝히고 업무 데이터를 추측하지 마세요."
    ))

    if estimate_input_tokens(context, [], system, model_name) > input_budget:
        raise HTTPException(503, "AI 입력 토큰 예산을 초과했습니다.")

    # Use the original, unbound model, not the Agent's tool-bound model.
    # No artificial delay or splitting: each provider chunk is sent immediately.
    parts: list[str] = []
    with operation_span("ai.model.invoke"):
        async with aclosing(model.astream([system, *context])) as stream:
            async for chunk in stream:

                # 모델의 비정상적인 답변 생성 종료 검증
                validate_answer_completion(chunk)

                if (
                    chunk.tool_calls
                    or chunk.invalid_tool_calls
                    or chunk.tool_call_chunks
                ):
                    raise HTTPException(
                        503,
                        "AI 최종 답변 생성에 실패했습니다.",
                    )

                if chunk.text:
                    parts.append(chunk.text)
                    await on_event("delta", {"text": chunk.text})

    # 전체 답변을 구성하고 최종 내용 검증
    answer = "".join(parts)
    validate_answer_content(answer)

    return answer
