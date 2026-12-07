import { useLayoutEffect, useRef } from "react";
import { Button } from "./index";
import { pageState } from "./pagination.mjs";
export default function ListPager({page,size,count,maxPage,loading,error,busy,onPage,label="목록 페이지"}) {
  const lock=useRef(false);
  useLayoutEffect(()=>{lock.current=false;},[page,loading,error,busy]);
  const state=pageState({page,size,count,maxPage,loading,error,busy});
  function move(next,allowed){if(!allowed||lock.current)return;lock.current=true;onPage(next);}
  return <nav aria-label={label} className="flex min-w-0 flex-wrap items-center justify-between gap-2">
    <span className="text-sm text-fixops-muted" role="status">{page+1} 페이지 · 현재 {count}건{loading?" · 조회 중":""}</span>
    <div className="flex flex-wrap gap-2">
      <Button variant="secondary" size="sm" disabled={!state.canFirst} onClick={()=>move(0,state.canFirst)}>처음</Button>
      <Button variant="secondary" size="sm" disabled={!state.canPrev} onClick={()=>move(page-1,state.canPrev)}>이전</Button>
      <Button variant="secondary" size="sm" disabled={!state.canNext} onClick={()=>move(page+1,state.canNext)}>다음</Button>
    </div>
  </nav>;
}
