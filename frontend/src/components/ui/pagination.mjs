// Array-based pagination: a full page does not prove another page exists.
export function pageState({page,size,count,maxPage,loading=false,error=false,busy=false}) {
  const valid=Number.isSafeInteger(page)&&page>=0&&Number.isSafeInteger(size)&&size>0&&Number.isSafeInteger(count)&&count>=0&&count<=size&&Number.isSafeInteger(maxPage)&&maxPage>=page;
  const blocked=!valid||loading||error||busy;
  return {canFirst:!blocked&&page>0,canPrev:!blocked&&page>0,canNext:!blocked&&count===size&&page<maxPage};
}
// Recover at most one page per successful response; caller caps automatic recovery.
export function recoverEmptyPage(page,items,remaining=1) {
  return Number.isSafeInteger(page)&&page>0&&Array.isArray(items)&&items.length===0&&remaining>0?page-1:null;
}

// Preserve pageState() for existing capped array callers.
export function pagerState({mode="array",page,size,count,maxPage,loading,error,busy,total,totalPages,hasNext}) {
  const valid=Number.isSafeInteger(page)&&page>=0;
  const blocked=!valid||!!loading||!!error||!!busy;
  const pages=mode==="offset" ? (Number.isSafeInteger(totalPages)&&totalPages>=0 ? Math.max(1,totalPages) : Number.isSafeInteger(total)&&total>=0&&Number.isSafeInteger(size)&&size>0 ? Math.max(1,Math.ceil(total/size)):null):null;
  const last=pages===null?null:pages-1;
  const inferred=typeof hasNext==="boolean"?hasNext:Number.isSafeInteger(size)&&size>0&&count===size;
  const next=mode==="offset"?last!==null&&page<last:inferred&&(maxPage==null||page<maxPage);
  return {pages,last,canFirst:!blocked&&page>0,canPrev:!blocked&&page>0,canNext:!blocked&&next,canLast:!blocked&&last!==null&&page<last,blocked};
}
export function pageNumbers(page,pages) {
  if(!Number.isSafeInteger(pages)||pages<1||!Number.isSafeInteger(page)||page<0)return [];
  const current=Math.min(page,pages-1);
  const start=Math.max(0,Math.min(current-2,pages-5));
  return Array.from({length:Math.min(5,pages)},(_,i)=>start+i);
}
