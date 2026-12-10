"""Best-effort minimization of recognizable sensitive text before external AI calls.

Do not use this as an ACL or a substitute for synthetic demo data.
"""
import re


_PATTERNS = (
    (re.compile(r"(?i)\bBearer[ \t]+[A-Za-z0-9._~+/\-=]{8,}"), "Bearer [REDACTED]"),
    (re.compile(r"\beyJ[A-Za-z0-9_-]+\.[A-Za-z0-9_-]+\.[A-Za-z0-9_-]+\b"), "[JWT]"),
    (re.compile(r"\bsk-[A-Za-z0-9_-]{16,}\b"), "[API_KEY]"),
    (re.compile(r"(?i)(?<![\w.+-])[a-z0-9._%+-]+@[a-z0-9.-]+\.[a-z]{2,}\b"), "[EMAIL]"),
    (re.compile(r"(?<![\w-])(?:\+82[ -]?10|010)[ -]?\d{4}[ -]?\d{4}(?![\w-])"), "[PHONE]"),
    # FixOps contracts: SMS/email OTPs are six digits; resident registration
    # codes are 128-bit values represented by 32 hexadecimal characters.
    # Require a credential label to avoid masking ordinary asset identifiers.
    (re.compile(
        r"(?i)(\bOTP\b|인증\s*번호|인증\s*코드|"
        r"\b(?:email[ _-]+|sms[ _-]+)?verification[ _-]+code\b)"
        r"([\"']?\s*[=:：]?\s*[\"']?)([0-9]{6})(?![\w-])"
    ), r"\1\2[OTP]"),
    (re.compile(
        r"(?i)(등록\s*코드|\b(?:resident[ _-]+)?registration[ _-]*code\b|"
        r"\bresidentRegistrationCode\b|\bregistrationCode\b)"
        r"([\"']?\s*[=:：]?\s*[\"']?)([0-9a-f]{32})(?![\w-])"
    ), r"\1\2[REGISTRATION_CODE]"),
)


def minimize_text(text: str) -> str:
    for pattern, replacement in _PATTERNS:
        text = pattern.sub(replacement, text)
    return text
