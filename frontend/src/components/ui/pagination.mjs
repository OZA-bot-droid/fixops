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
