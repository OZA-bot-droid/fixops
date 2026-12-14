import { Button, EmptyState } from "./index";

// Shared table. Defaults preserve the existing WorkOrder Table presentation.
export default function DataTable({columns,rows,onOpen,label="작업 목록",emptyTitle,getRowKey}) {
  return rows.length ? (
    <div className="fixops-table-scroll min-w-0 max-w-full overflow-x-auto" role="region" aria-label={label} tabIndex={0}>
      <table className="w-full whitespace-nowrap text-left text-[13px]">
        <thead className="bg-fixops-background text-fixops-muted">
          <tr>
            {columns.map(([heading],i)=><th scope="col" className="px-4 py-3 font-semibold" key={i}>{heading}</th>)}
            {onOpen&&<th scope="col" className="px-4 py-3 font-semibold">상세</th>}
          </tr>
        </thead>
        <tbody>
          {rows.map((r,i)=><tr key={getRowKey?.(r)??r.id??i} className="border-b border-fixops-border hover:bg-fixops-background/60">
            {columns.map(([,render],j)=><td key={j} className="px-4 py-4">{render(r)}</td>)}
            {onOpen&&<td className="px-4 py-3"><Button variant="ghost" onClick={()=>onOpen(r)}>보기 →</Button></td>}
          </tr>)}
        </tbody>
      </table>
    </div>
  ) : <EmptyState title={emptyTitle}/>;
}
