"""Sanitize copies of model inputs, not persisted history or tool execution state."""
from langchain.agents.middleware import AgentMiddleware

from app.integrations.privacy import minimize_text


def _minimize(value):
    if isinstance(value, str):
        return minimize_text(value)

    if isinstance(value, list):
        return [_minimize(item) for item in value]

    if isinstance(value, dict):
        return {key: _minimize(item) for key, item in value.items()}

    return value


def minimize_message(message):
    updates = {"content": _minimize(message.content)}

    # Provider-specific payloads and previous model-generated arguments may
    # contain sensitive text too. Preserve the tool call IDs and message roles.
    if message.additional_kwargs:
        updates["additional_kwargs"] = _minimize(message.additional_kwargs)

    for field in ("tool_calls", "invalid_tool_calls"):
        calls = getattr(message, field, None)

        if calls:
            updates[field] = [
                {
                    **call,
                    "args": _minimize(call["args"])
                }
                if "args" in call else call
                for call in calls
            ]

    return message.model_copy(update=updates)


class ModelPrivacyMiddleware(AgentMiddleware):
    async def awrap_model_call(self, request, handler):
        return await handler(request.override(
            messages=[
                minimize_message(message)
                for message in request.messages
            ],
        ))
