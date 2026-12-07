from openai import APIConnectionError, APITimeoutError, InternalServerError

from app.agent.orchestrator import run_agent
from app.core.exceptions import AIProviderUnavailableError
from app.schemas.auth import VerifiedUserContext
from app.schemas.chat import ChatTurn


async def run_chat(
    message: str,
    user: VerifiedUserContext,
    history: list[ChatTurn] | None = None,
    *,
    extra_tools: list | None = None,
    on_event=None,
) -> str:
    try:
        if extra_tools is None and on_event is None:
            return await run_agent(message, user, history)

        return await run_agent(
            message,
            user,
            history,
            extra_tools=extra_tools,
            **({"on_event": on_event} if on_event is not None else {}),
        )

    except (APIConnectionError, APITimeoutError, InternalServerError) as exc:
        raise AIProviderUnavailableError("LLM provider unavailable") from exc
