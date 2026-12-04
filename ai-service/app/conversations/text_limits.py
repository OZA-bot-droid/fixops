"""Bound excerpts without silently presenting a partial word as complete."""
import re


def bounded_excerpt(text: str, limit: int) -> str:
    if len(text) <= limit:
        return text
    if limit <= 1:
        return "…"[:max(0, limit)]
    prefix = text[:limit - 1]
    boundaries = list(re.finditer(r"[.!?。！？](?=\s|$)|\n", prefix))
    if boundaries and boundaries[-1].end() >= len(prefix) // 2:
        prefix = prefix[:boundaries[-1].end()]
    elif not text[limit - 1].isspace():
        boundary = prefix.rfind(" ")
        if boundary >= len(prefix) // 2:
            prefix = prefix[:boundary]
    return prefix.rstrip() + "…"
