import { useLayoutEffect, useRef } from "react";
import { Button } from "./index";
import { pageState, pagerState, pageNumbers } from "./pagination.mjs";
const arrows={first:"M18 6l-6 6 6 6M6 6v12",prev:"M15 6l-6 6 6 6",next:"M9 6l6 6-6 6",last:"M6 6l6 6-6 6M18 6v12"};
function Arrow({name}) {return <svg aria-hidden="true" width="16" height="16" viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="1.8" strokeLinecap="round" strokeLinejoin="round"><path d={arrows[name]}/></svg>;}
export default function ListPager({mode="array",page,size,count,maxPage,loading,error,busy,total,totalPages,hasNext,onPage,onFirst,onPrev,onNext,label="목록 페이지"}) {
  const lock=useRef(false);
  useLayoutEffect(()=>{lock.current=false;},[page,loading,error,busy,count,total,totalPages,hasNext]);
  const state=pagerState({mode,page,size,count,maxPage,loading,error,busy,total,totalPages,hasNext});
  if(mode==="array"&&maxPage!=null&&hasNext===undefined)Object.assign(state,pageState({page,size,count,maxPage,loading,error,busy}));
  function move(next,allowed,fn){if(!allowed||lock.current||(!fn&&!onPage))return;lock.current=true;if(fn)fn();else onPage(next);}
  const cls="!min-h-9 !h-9 !min-w-9 !px-2 !rounded-lg";
  const control=(name,title,next,allowed,fn)=><Button type="button" size="sm" variant="secondary" className={cls} aria-label={title} title={title} disabled={!allowed} onClick={()=>move(next,allowed,fn)}><Arrow name={name}/></Button>;
  const known=Number.isSafeInteger(total)&&total>=0;
  const range=known&&Number.isSafeInteger(size)&&size>0&&total>0&&page*size<total?` · ${page*size+1}–${Math.min((page+1)*size,total)}건`:"";
  return <nav aria-label={label} className="flex min-w-0 flex-wrap items-center justify-between gap-2 border-t border-fixops-border pt-3">
    <span className="text-[13px] text-fixops-muted" role="status">{known?`총 ${total}건${range} · `:""}{page+1}{state.pages!==null?` / ${state.pages}`:""} 페이지{!known&&Number.isSafeInteger(count)?` · 현재 ${count}건`:""}{loading?" · 조회 중":""}</span>
    <div className="flex flex-wrap items-center gap-1">
      {control("first","처음 페이지",0,state.canFirst,onFirst)}
      {control("prev","이전 페이지",page-1,state.canPrev,onPrev)}
      {state.pages!==null?pageNumbers(page,state.pages).map(n=><Button key={n} type="button" size="sm" variant={n===page?"primary":"secondary"} className={cls} aria-current={n===page?"page":undefined} disabled={state.blocked||n===page} onClick={()=>move(n,!state.blocked&&n!==page)}>{n+1}</Button>):<span aria-current="page" className="grid h-9 min-w-9 place-items-center rounded-lg bg-fixops-primary px-2 text-sm font-semibold text-white">{page+1}</span>}
      {control("next","다음 페이지",page+1,state.canNext,onNext)}
      {state.last!==null&&control("last","마지막 페이지",state.last,state.canLast)}
    </div>
  </nav>;
}
