import { Button, EmptyState } from "../../../components/ui";

export function Table({ columns, rows, onOpen }) {
  return rows.length ? (
    <div className="fixops-table-scroll min-w-0 max-w-full overflow-x-auto" role="region" aria-label="작업 목록" tabIndex={0}>
      <table className="w-full whitespace-nowrap text-left text-[13px]">
        <thead className="bg-fixops-background text-fixops-muted">
          <tr>
            {columns.map(([label], i) => (
              <th scope="col" className="px-4 py-3 font-semibold" key={i}>
                {label}
              </th>
            ))}
            {onOpen && <th scope="col" className="px-4 py-3 font-semibold">상세</th>}
          </tr>
        </thead>
        <tbody>
          {rows.map((r, i) => (
            <tr
              key={r.id ?? i}
              className="border-b border-fixops-border hover:bg-fixops-background/60"
            >
              {columns.map(([, render], j) => (
                <td key={j} className="px-4 py-4">
                  {render(r)}
                </td>
              ))}
              {onOpen && (
                <td className="px-4 py-3">
                  <Button variant="ghost" onClick={() => onOpen(r)}>
                    보기 →
                  </Button>
                </td>
              )}
            </tr>
          ))}
        </tbody>
      </table>
    </div>
  ) : (
    <EmptyState />
  );
}
