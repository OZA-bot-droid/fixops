import { Button } from "../../../components/ui";

export function Pager({ data, page, setPage }) {
  return (
    <div className="mt-4 flex items-center justify-between gap-2 text-sm">
      <span>
        총 {data.totalElements ?? 0}건 · {page + 1} /{" "}
        {Math.max(1, data.totalPages ?? 1)} 페이지
      </span>
      <div className="flex gap-2">
        <Button
          variant="secondary"
          disabled={page === 0}
          onClick={() => setPage(page - 1)}
        >
          이전
        </Button>
        <Button
          variant="secondary"
          disabled={page + 1 >= (data.totalPages ?? 0)}
          onClick={() => setPage(page + 1)}
        >
          다음
        </Button>
      </div>
    </div>
  );
}
