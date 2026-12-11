"""One disposable PDF extraction process. No database or provider access."""
import json
import sys


def main():
    # Linux production workers have an OS-enforced address-space and CPU cap.
    if sys.platform.startswith("linux"):
        import resource
        memory = 512 * 1024 * 1024
        resource.setrlimit(resource.RLIMIT_AS, (memory, memory))
        resource.setrlimit(resource.RLIMIT_CPU, (15, 16))

    from app.rag.pdf_extractor import PDFValidationError, extract_pdf

    try:
        result = extract_pdf(pdf_bytes=sys.stdin.buffer.read(), **json.loads(sys.argv[1]))
    except PDFValidationError as exc:
        print(json.dumps({"error": str(exc)}))
        return
    print(json.dumps({"page_count": result.page_count,
                      "pages": [page.model_dump() for page in result.pages]}))


if __name__ == "__main__":
    main()
