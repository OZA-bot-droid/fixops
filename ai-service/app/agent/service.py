from openai import (
    APIConnectionError,
    APITimeoutError,
    InternalServerError,
    RateLimitError,
)

from app.agent.orchestrator import run_agent
from app.core.exceptions import AIProviderUnavailableError
from app.schemas.auth import VerifiedUserContext
from app.schemas.chat import ChatTurn


async def run_chat(
    message: str,
    user: VerifiedUserContext,
    history: list[ChatTurn] | None = None,
    *,
    tools: list | None = None,
    on_event=None,
    on_history_discarded=None,
) -> str:
    try:
        if tools is None and on_event is None and on_history_discarded is None:
            return await run_agent(message, user, history)

        return await run_agent(
            message,
            user,
            history,
            tools=tools,
            **({"on_event": on_event} if on_event is not None else {}),
            **({"on_history_discarded": on_history_discarded}
               if on_history_discarded is not None else {}),
        )

    except (
        APIConnectionError,
        APITimeoutError,
        InternalServerError,
        RateLimitError,
    ) as exc:
        raise AIProviderUnavailableError("LLM provider unavailable") from exc
