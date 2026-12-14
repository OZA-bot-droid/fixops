import ListPager from "../../../components/ui/ListPager";
export function Pager({data,page,setPage}) {
  return <div className="mt-4"><ListPager mode="offset" label="작업 목록 페이지" page={page} total={data.totalElements ?? 0} totalPages={data.totalPages ?? 0} onPage={setPage}/></div>;
}
