
"""Best-effort minimization of recognizable sensitive text before external AI calls.

Do not use this as an ACL or a substitute for synthetic demo data.
"""
import re

_PATTERNS = (
    (
        re.compile(
            r"(?ai)\bBearer[ \t]+[A-Za-z0-9._~+/\-=]{8,}"
        ),
        "Bearer [REDACTED]",
    ),
    (
        re.compile(
            r"(?<![A-Za-z0-9_-])"
            r"eyJ[A-Za-z0-9_-]+\.[A-Za-z0-9_-]+\.[A-Za-z0-9_-]+"
            r"(?![A-Za-z0-9_-])"
        ),
        "[JWT]",
    ),
    (
        re.compile(
            r"(?<![A-Za-z0-9_-])"
            r"sk-[A-Za-z0-9_-]{16,}"
            r"(?![A-Za-z0-9_-])"
        ),
        "[API_KEY]",
    ),
    (
        re.compile(
            r"(?ai)(?<![a-z0-9_.%+-])"
            r"[a-z0-9._%+-]+@[a-z0-9.-]+\.[a-z]{2,}"
            r"(?![a-z0-9_-])"
        ),
        "[EMAIL]",
    ),
    (
        re.compile(
            r"(?<![A-Za-z0-9_-])"
            r"(?:\+82[ -]?10|010)[ -]?[0-9]{4}[ -]?[0-9]{4}"
            r"(?![A-Za-z0-9_-])"
        ),
        "[PHONE]",
    ),

    # 인증번호는 6자리 숫자이며 인증 관련 Label이 있어야 한다.
    # 일반 업무 식별자가 마스킹되는 것을 방지한다.
    (
        re.compile(
            r"(?ai)(\bOTP\b|인증\s*번호|인증\s*코드|"
            r"\b(?:email[ _-]+|sms[ _-]+)?verification[ _-]+code\b)"
            r"([\"']?\s*[=:：]?\s*[\"']?)"
            r"([0-9]{6})(?![A-Za-z0-9_-])"
        ),
        r"\1\2[OTP]",
    ),

    # 입주민 등록 코드는 32자리 16진수이다.
    (
        re.compile(
            r"(?ai)(등록\s*코드|"
            r"\b(?:resident[ _-]+)?registration[ _-]*code\b|"
            r"\bresidentRegistrationCode\b|\bregistrationCode\b)"
            r"([\"']?\s*[=:：]?\s*[\"']?)"
            r"([0-9a-f]{32})(?![A-Za-z0-9_-])"
        ),
        r"\1\2[REGISTRATION_CODE]",
    ),
)


def minimize_text(text: str) -> str:
    for pattern, replacement in _PATTERNS:
        text = pattern.sub(replacement, text)
    return text
