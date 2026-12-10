"""Extract PDFs in a killable subprocess, not in the API process."""
import json
import os
import subprocess
import sys
import threading

from app.rag.document_models import DocumentPage
from app.rag.pdf_extractor import ExtractedPDF, PDFValidationError, MAX_PDF_BYTES

PDF_EXTRACTION_TIMEOUT = 20
_slots = threading.BoundedSemaphore(2)


def _worker_environment() -> dict[str, str]:
    # Explicit allowlist: do not inherit API keys, DB URLs, service keys,
    # proxy credentials or Python import-path overrides.
    allowed = {"SYSTEMROOT", "WINDIR", "TEMP", "TMP", "TMPDIR",
               "LANG", "LC_ALL", "LC_CTYPE"}
    env = {key: value for key, value in os.environ.items()
           if key.upper() in allowed}
    env["PYTHONUTF8"] = "1"
    return env


class PDFProcessingBusy(Exception):
    pass


class PDFProcessingTimeout(Exception):
    pass


def extract_pdf_isolated(*, pdf_bytes: bytes, **metadata) -> ExtractedPDF:
    if len(pdf_bytes) > MAX_PDF_BYTES:
        raise PDFValidationError("PDF file is too large")
    if not _slots.acquire(blocking=False):
        raise PDFProcessingBusy("PDF extraction capacity exhausted")
    try:
        try:
            result = subprocess.run(
                [sys.executable, "-m", "app.rag.pdf_worker", json.dumps(metadata)],
                input=pdf_bytes, stdout=subprocess.PIPE, stderr=subprocess.DEVNULL,
                timeout=PDF_EXTRACTION_TIMEOUT, check=False,
                env=_worker_environment(),
            )
        except subprocess.TimeoutExpired as exc:
            # subprocess.run kills and waits for the child before raising.
            raise PDFProcessingTimeout("PDF extraction timed out") from exc
        if result.returncode != 0:
            raise PDFValidationError("PDF extraction failed or exceeded resource limits")
        try:
            payload = json.loads(result.stdout)
            if "error" in payload:
                raise PDFValidationError(payload["error"])
            return ExtractedPDF(
                pages=[DocumentPage.model_validate(page) for page in payload["pages"]],
                page_count=payload["page_count"],
            )
        except (KeyError, TypeError, ValueError) as exc:
            if isinstance(exc, PDFValidationError):
                raise
            raise PDFValidationError("Invalid PDF extraction result") from exc
    finally:
        _slots.release()
