import { Button } from "../../../components/ui";

export function Pager({ data, page, setPage }) {
  return (
    <nav aria-label="작업 목록 페이지" className="mt-4 flex min-w-0 flex-wrap items-center justify-between gap-2 text-sm">
      <span className="text-fixops-muted" role="status">
        총 {data.totalElements ?? 0}건 · {page + 1} /{" "}
        {Math.max(1, data.totalPages ?? 1)} 페이지
      </span>
      <div className="flex flex-wrap gap-2">
        <Button
          variant="secondary"
          size="sm"
          disabled={page === 0}
          onClick={() => setPage(page - 1)}
        >
          이전
        </Button>
        <Button
          variant="secondary"
          size="sm"
          disabled={page + 1 >= (data.totalPages ?? 0)}
          onClick={() => setPage(page + 1)}
        >
          다음
        </Button>
      </div>
    </nav>
  );
}
